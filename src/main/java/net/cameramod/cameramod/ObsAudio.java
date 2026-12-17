package net.cameramod.cameramod;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

final class ObsAudio {
    static final String DEFAULT_INPUT = "StageCam Audio";
    private static final String KIND = "ffmpeg_source";

    record Config(boolean managed, boolean automatic, String scene, String input, String game, int volume, boolean mute) {
        static String endpoint(StageCamSettings settings) {
            return settings.obsHost.trim() + ":" + settings.obsPort;
        }

        static Config of(StageCamSettings settings) {
            return new Config(settings.obsAudioManaged && endpoint(settings).equals(settings.obsAudioEndpoint), settings.obsAudioAutomatic, settings.obsAudioScene,
                settings.obsAudioInput, settings.obsGameAudio, settings.obsAudioVolume, settings.obsAudioMuted);
        }
    }
    record Feed(String url, boolean live) {}
    private record GameMute(String endpoint, String input, boolean wasMuted) {}

    @FunctionalInterface
    interface Requests {
        CompletableFuture<JsonObject> send(String method, JsonObject args);
    }

    private final Executor worker;
    private GameMute savedMute;
    private String appliedInput;
    private String appliedEndpoint;

    ObsAudio(Executor worker) { this.worker = worker; }

    CompletableFuture<Void> reconcile(Requests requests, String endpoint, Config config, Feed feed) {
        boolean enable = config.managed && feed.url != null && !config.scene.isBlank();
        boolean live = enable && feed.live && !config.mute && config.volume > 0;
        String game = live && config.automatic && !config.game.equals(config.input) ? config.game : "";
        String input = enable ? config.input : "";
        var retirement = retireOtherInput(requests, endpoint, input);
        if (!enable) retirement = retirement.handle((ignored, failure) -> null);
        return retirement.thenComposeAsync(ignored -> restoreOtherGame(requests, endpoint, game, live || !enable), worker)
            .thenComposeAsync(ignored -> {
                if (!enable) return done();
                var ready = !live || !config.automatic ? done() : game.isBlank()
                    ? CompletableFuture.<Void>failedFuture(new IllegalArgumentException("Select a separate Minecraft input"))
                    : muteGame(requests, endpoint, game);
                return ready.thenComposeAsync(result -> ensureInput(requests, config, feed.url), worker)
                    .thenRunAsync(() -> {
                        appliedInput = config.input;
                        appliedEndpoint = endpoint;
                    }, worker)
                    .thenComposeAsync(result -> volume(requests, config.input, config.volume), worker)
                    .thenComposeAsync(result -> mute(requests, config.input, !live), worker)
                    .thenComposeAsync(result -> live ? done() : restoreOtherGame(requests, endpoint, game, true), worker)
                    .thenComposeAsync(result -> recoverMedia(requests, config.input), worker)
                    .exceptionallyComposeAsync(failure -> {
                        if (!config.automatic) return CompletableFuture.failedFuture(failure);
                        // Only restore a live game input after muting our verified source.
                        var silenced = config.input.equals(appliedInput) && endpoint.equals(appliedEndpoint)
                            ? mute(requests, config.input, true) : done();
                        return silenced.thenComposeAsync(result -> restoreOtherGame(requests, endpoint, "", true), worker)
                            .thenCompose(result -> CompletableFuture.failedFuture(failure));
                    }, worker);
            }, worker);
    }

    CompletableFuture<Void> retire(Requests requests, String endpoint) {
        return retireOtherInput(requests, endpoint, "").handle((ignored, failure) -> null)
            .thenComposeAsync(ignored -> restoreOtherGame(requests, endpoint, "", true), worker);
    }

    private CompletableFuture<Void> retireOtherInput(Requests requests, String endpoint, String keep) {
        if (appliedInput == null || !endpoint.equals(appliedEndpoint) || appliedInput.equals(keep)) return done();
        String old = appliedInput;
        return muteIfKind(requests, old, KIND, true).thenRunAsync(() -> appliedInput = null, worker);
    }

    private CompletableFuture<Void> restoreOtherGame(Requests requests, String endpoint, String game, boolean restore) {
        var saved = savedMute;
        if (!restore || saved == null || !endpoint.equals(saved.endpoint) || saved.input.equals(game)) return done();
        return muteIfKind(requests, saved.input, "wasapi_process_output_capture", saved.wasMuted)
            .thenRunAsync(() -> savedMute = null, worker);
    }

    private CompletableFuture<Void> muteGame(Requests requests, String endpoint, String game) {
        if (game.isBlank()) return done();
        if (savedMute != null && !endpoint.equals(savedMute.endpoint)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Previous OBS audio restoration pending"));
        }
        return requests.send("GetInputSettings", args("inputName", game)).thenComposeAsync(body -> {
            // The only supported game-audio target is a dedicated Windows application capture.
            if (!"wasapi_process_output_capture".equals(body.get("inputKind").getAsString())) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("Select a Minecraft application audio capture"));
            }
            if (savedMute != null && game.equals(savedMute.input)) return mute(requests, game, true);
            return requests.send("GetInputMute", args("inputName", game)).thenComposeAsync(state -> {
                savedMute = new GameMute(endpoint, game, state.get("inputMuted").getAsBoolean());
                return mute(requests, game, true);
            }, worker);
        }, worker);
    }

    private CompletableFuture<Void> ensureInput(Requests requests, Config config, String url) {
        var settings = mediaSettings(url);
        return requests.send("GetInputList", new JsonObject()).thenComposeAsync(list -> {
            for (var entry : list.getAsJsonArray("inputs")) {
                var item = entry.getAsJsonObject();
                if (!config.input.equals(item.get("inputName").getAsString())) continue;
                if (!KIND.equals(item.get("inputKind").getAsString())) {
                    return CompletableFuture.failedFuture(new IllegalArgumentException("Selected input is not a Media Source"));
                }
                return ensureSceneItem(requests, config).thenComposeAsync(ignored ->
                    requests.send("GetInputSettings", args("inputName", config.input)), worker)
                    .thenComposeAsync(current -> {
                        var existing = current.getAsJsonObject("inputSettings");
                        if (settings.entrySet().stream().allMatch(e -> e.getValue().equals(existing.get(e.getKey())))) return done();
                        var args = args("inputName", config.input);
                        args.add("inputSettings", settings);
                        args.addProperty("overlay", true);
                        return requests.send("SetInputSettings", args).thenComposeAsync(ignored -> restart(requests, config.input), worker);
                    }, worker);
            }
            if (!DEFAULT_INPUT.equals(config.input)) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("Selected Media Source does not exist"));
            }
            var args = args("sceneName", config.scene);
            args.addProperty("inputName", config.input);
            args.addProperty("inputKind", KIND);
            args.add("inputSettings", settings);
            args.addProperty("sceneItemEnabled", true);
            return requests.send("CreateInput", args).thenApply(ignored -> null);
        }, worker);
    }

    private CompletableFuture<Void> ensureSceneItem(Requests requests, Config config) {
        var args = args("sceneName", config.scene);
        return requests.send("GetSceneItemList", args).thenComposeAsync(body -> {
            for (var entry : body.getAsJsonArray("sceneItems")) {
                var item = entry.getAsJsonObject();
                if (!config.input.equals(item.get("sourceName").getAsString())) continue;
                if (item.get("sceneItemEnabled").getAsBoolean()) return done();
                var change = args("sceneName", config.scene);
                change.add("sceneItemId", item.get("sceneItemId"));
                change.addProperty("sceneItemEnabled", true);
                return requests.send("SetSceneItemEnabled", change).thenApply(ignored -> null);
            }
            args.addProperty("sourceName", config.input);
            args.addProperty("sceneItemEnabled", true);
            return requests.send("CreateSceneItem", args).thenApply(ignored -> null);
        }, worker);
    }

    private CompletableFuture<Void> recoverMedia(Requests requests, String input) {
        return requests.send("GetMediaInputStatus", args("inputName", input)).thenComposeAsync(body -> {
            String state = body.get("mediaState").getAsString();
            return List.of("OBS_MEDIA_STATE_ERROR", "OBS_MEDIA_STATE_STOPPED", "OBS_MEDIA_STATE_ENDED", "OBS_MEDIA_STATE_NONE")
                .contains(state) ? restart(requests, input) : done();
        }, worker);
    }

    private static JsonObject mediaSettings(String url) {
        var settings = args("input", url);
        settings.addProperty("input_format", "wav");
        settings.addProperty("ffmpeg_options", "probesize=4096 analyzeduration=100000");
        settings.addProperty("buffering_mb", 0);
        settings.addProperty("is_local_file", false);
        settings.addProperty("reconnect_delay_sec", 1);
        settings.addProperty("close_when_inactive", false);
        settings.addProperty("restart_on_activate", false);
        return settings;
    }

    private static CompletableFuture<Void> restart(Requests requests, String input) {
        var args = args("inputName", input);
        args.addProperty("mediaAction", "OBS_WEBSOCKET_MEDIA_INPUT_ACTION_RESTART");
        return requests.send("TriggerMediaInputAction", args).thenApply(ignored -> null);
    }

    private static CompletableFuture<Void> volume(Requests requests, String input, int value) {
        var args = args("inputName", input);
        args.addProperty("inputVolumeMul", value / 100d);
        return requests.send("SetInputVolume", args).thenApply(ignored -> null);
    }

    private CompletableFuture<Void> muteIfKind(Requests requests, String input, String kind, boolean value) {
        return requests.send("GetInputList", new JsonObject()).thenComposeAsync(list -> {
            for (var entry : list.getAsJsonArray("inputs")) {
                var item = entry.getAsJsonObject();
                if (input.equals(item.get("inputName").getAsString()) && kind.equals(item.get("inputKind").getAsString())) {
                    return mute(requests, input, value);
                }
            }
            return done();
        }, worker);
    }

    private static CompletableFuture<Void> mute(Requests requests, String input, boolean value) {
        var args = args("inputName", input);
        args.addProperty("inputMuted", value);
        return requests.send("SetInputMute", args).thenApply(ignored -> null);
    }

    private static CompletableFuture<Void> done() { return CompletableFuture.completedFuture(null); }

    private static JsonObject args(String key, String value) {
        var object = new JsonObject();
        object.addProperty(key, value);
        return object;
    }
}
