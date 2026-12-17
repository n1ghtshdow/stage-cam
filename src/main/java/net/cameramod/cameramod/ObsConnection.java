package net.cameramod.cameramod;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public final class ObsConnection {
    public enum Status { DISABLED, CONNECTING, CONNECTED, UNAVAILABLE, AUTHENTICATION, TARGET_ERROR }

    private record Config(boolean enabled, boolean videoEnabled, String host, int port, String password, boolean reconnect,
                          StageCamSettings.ObsMode mode, String scene, String source, String gameplay,
                          boolean returnPrevious) {
        static Config of(StageCamSettings settings) {
            return new Config(settings.obsEnabled || ObsAudio.Config.of(settings).managed(), settings.obsEnabled,
                settings.obsHost, settings.obsPort, settings.obsPassword,
                settings.obsReconnect, settings.obsMode, settings.obsScene, settings.obsSource,
                settings.obsGameplayScene, settings.obsReturnPrevious);
        }

        URI uri() throws Exception {
            String address = host.trim();
            String scheme = address.startsWith("wss://") ? "wss" : "ws";
            if (address.startsWith("ws://") || address.startsWith("wss://")) {
                address = address.substring(address.indexOf("://") + 3);
            }
            var uri = new URI(scheme, null, address, port, "/", null, null);
            if (uri.getHost() == null) throw new IllegalArgumentException("Invalid OBS host");
            return uri;
        }
    }

    private static final ObsConnection INSTANCE = new ObsConnection();
    private static final Gson JSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        var thread = new Thread(task, "StageCam OBS");
        thread.setDaemon(true);
        return thread;
    });

    private final ObsAudio audio = new ObsAudio(worker);
    private volatile ObsAudio.Feed audioFeed = new ObsAudio.Feed(null, false);
    private volatile Status audioStatus = Status.DISABLED;
    private ObsAudio.Config audioConfig;
    private boolean audioApplying;
    private java.util.concurrent.ScheduledFuture<?> audioRetry;
    private HttpClient httpClient;
    private volatile Status status = Status.DISABLED;
    private volatile boolean desiredLive;
    private Config config;
    private Session session;
    private Boolean synced;
    private String previousScene;
    private boolean applying;
    private boolean stopping;
    private boolean reconfiguring;
    private Config nextConfig;

    private ObsConnection() {}

    public static ObsConnection get() { return INSTANCE; }
    public Status status() { return status; }

    public Status audioStatus() { return audioStatus; }

    public void setAudioFeed(String url, boolean live) {
        var feed = new ObsAudio.Feed(url, live);
        if (feed.equals(audioFeed)) return;
        audioFeed = feed;
        worker.execute(this::synchronizeAudio);
    }

    public void configureAudio(StageCamSettings settings, boolean enabled) {
        settings.obsAudioManaged = enabled;
        settings.obsAudioEndpoint = ObsAudio.Config.endpoint(settings);
        settings.validate();
        StageCamSettings.save();
        configure(settings);
    }

    public CompletableFuture<List<String>> audioInputs(boolean game) {
        String kind = game ? "wasapi_process_output_capture" : "ffmpeg_source";
        return withSession(current -> current.request("GetInputList", data("inputKind", kind))
            .thenApply(body -> names(body, "inputs", "inputName")));
    }

    void configure(StageCamSettings settings) {
        var snapshot = Config.of(settings);
        var audioSnapshot = ObsAudio.Config.of(settings);
        worker.execute(() -> {
            audioConfig = audioSnapshot;
            reconfigure(snapshot);
            synchronizeAudio();
        });
    }

    private void reconfigure(Config next) {
        nextConfig = next;
        if (reconfiguring || next.equals(config) || stopping) return;
        reconfiguring = true;
        var old = session;
        if (old != null && old.ready.isDone() && !old.ready.isCompletedExceptionally()) {
            // Serialize any in-flight activation before clearing the old target.
            worker.schedule(() -> retire(old), (applying || audioApplying) ? 150 : 0, TimeUnit.MILLISECONDS);
        } else {
            finishConfiguration(old);
        }
    }

    private void retire(Session old) {
        if (session != old) {
            finishConfiguration(old);
            return;
        }
        if (applying || audioApplying) {
            worker.schedule(() -> retire(old), 100, TimeUnit.MILLISECONDS);
            return;
        }
        audio.retire(old::request, endpoint(old)).handle((result, failure) -> null)
            .thenComposeAsync(ignored -> Boolean.TRUE.equals(synced) ? setTarget(old, false)
                : CompletableFuture.completedFuture(null), worker)
            .whenCompleteAsync((result, failure) -> finishConfiguration(old), worker);
    }

    private void finishConfiguration(Session old) {
        session = null;
        if (old != null) old.close();
        config = nextConfig;
        synced = null;
        previousScene = null;
        applying = false;
        reconfiguring = false;
        status = Status.DISABLED;
        audioStatus = Status.DISABLED;
        audioApplying = false;
        if (!stopping && config.enabled) connect();
    }

    void setLive(boolean live) {
        if (desiredLive == live) return;
        desiredLive = live;
        worker.execute(this::synchronize);
    }

    private void connect() {
        if (stopping || reconfiguring || session != null || config == null || !config.enabled) return;
        status = Status.CONNECTING;
        if (audioConfig != null && audioConfig.managed()) audioStatus = Status.CONNECTING;
        var current = new Session(config);
        session = current;
        current.connect();
        current.ready.whenCompleteAsync((ignored, error) -> {
            if (session != current) return;
            if (error == null) {
                status = Status.CONNECTED;
                synced = null;
                synchronize();
                synchronizeAudio();
            } else {
                disconnected(current);
            }
        }, worker);
    }

    private void disconnected(Session lost) {
        if (session != lost) return;
        session = null;
        applying = false;
        audioApplying = false;
        synced = null;
        audioStatus = Status.UNAVAILABLE;
        if (stopping || reconfiguring) return;
        status = lost.authenticationFailed ? Status.AUTHENTICATION : Status.UNAVAILABLE;
        if (config.reconnect && !lost.authenticationFailed) worker.schedule(this::connect, 3, TimeUnit.SECONDS);
    }

    private void synchronize() {
        if (applying || stopping || reconfiguring || session == null || session.ready.isCompletedExceptionally()
            || !session.ready.isDone() || Boolean.valueOf(desiredLive).equals(synced)) return;
        var current = session;
        boolean live = desiredLive;
        applying = true;
        setTarget(current, live).whenCompleteAsync((ignored, error) -> {
            if (session != current) return;
            applying = false;
            if (error == null) {
                synced = live;
                status = Status.CONNECTED;
                synchronize();
            } else {
                status = Status.TARGET_ERROR;
                worker.schedule(this::synchronize, 3, TimeUnit.SECONDS);
            }
        }, worker);
    }

    private static String endpoint(Session current) {
        return current.config.host.trim() + ":" + current.config.port;
    }

    private void synchronizeAudio() {
        if (audioApplying || stopping || reconfiguring || audioConfig == null || session == null
            || !session.ready.isDone() || session.ready.isCompletedExceptionally()) return;
        if (audioRetry != null) audioRetry.cancel(false);
        var current = session;
        var wanted = audioConfig;
        var feed = audioFeed;
        audioApplying = true;
        if (wanted.managed() && audioStatus != Status.CONNECTED) audioStatus = Status.CONNECTING;
        audio.reconcile(current::request, endpoint(current), wanted, feed)
            .whenCompleteAsync((ignored, error) -> {
                if (session != current) return;
                audioApplying = false;
                audioStatus = error != null ? Status.TARGET_ERROR : wanted.managed() ? Status.CONNECTED : Status.DISABLED;
                if (!wanted.equals(audioConfig) || !feed.equals(audioFeed)) synchronizeAudio();
                else if (!stopping && !reconfiguring && (wanted.managed() || error != null)) {
                    audioRetry = worker.schedule(this::synchronizeAudio, 5, TimeUnit.SECONDS);
                }
            }, worker);
    }

    private CompletableFuture<JsonObject> setTarget(Session current, boolean live) {
        var target = current.config;
        if (!target.videoEnabled || target.scene.isBlank()) return CompletableFuture.completedFuture(new JsonObject());
        if (target.mode == StageCamSettings.ObsMode.VISIBILITY) {
            if (target.source.isBlank()) return CompletableFuture.completedFuture(new JsonObject());
            var lookup = data("sceneName", target.scene);
            lookup.addProperty("sourceName", target.source);
            return current.request("GetSceneItemId", lookup).thenComposeAsync(response -> {
                var args = data("sceneName", target.scene);
                args.addProperty("sceneItemId", response.get("sceneItemId").getAsInt());
                args.addProperty("sceneItemEnabled", live);
                return current.request("SetSceneItemEnabled", args);
            }, worker);
        }
        if (live && target.returnPrevious && previousScene == null) {
            return current.request("GetCurrentProgramScene", new JsonObject()).thenComposeAsync(body -> {
                String currentScene = body.get("currentProgramSceneName").getAsString();
                if (!currentScene.equals(target.scene)) previousScene = currentScene;
                return current.request("SetCurrentProgramScene", data("sceneName", target.scene));
            }, worker);
        }
        String scene = live ? target.scene : target.returnPrevious && previousScene != null ? previousScene : target.gameplay;
        if (scene.isBlank()) return CompletableFuture.completedFuture(new JsonObject());
        if (!live && synced == null && previousScene == null) {
            return current.request("GetCurrentProgramScene", new JsonObject()).thenComposeAsync(body ->
                target.scene.equals(body.get("currentProgramSceneName").getAsString())
                    ? current.request("SetCurrentProgramScene", data("sceneName", scene))
                    : CompletableFuture.completedFuture(body), worker);
        }
        return current.request("SetCurrentProgramScene", data("sceneName", scene)).thenApplyAsync(body -> {
            if (!live) previousScene = null;
            return body;
        }, worker);
    }

    public CompletableFuture<List<String>> scenes() {
        return withSession(current -> current.request("GetSceneList", new JsonObject())
            .thenApply(body -> names(body, "scenes", "sceneName")));
    }

    public CompletableFuture<List<String>> sources(String scene) {
        return withSession(current -> current.request("GetSceneItemList", data("sceneName", scene))
            .thenApply(body -> names(body, "sceneItems", "sourceName")));
    }

    public CompletableFuture<Void> test(StageCamSettings settings) {
        var snapshot = Config.of(settings);
        var result = new CompletableFuture<Void>();
        worker.execute(() -> {
            var probe = new Session(snapshot);
            probe.connect();
            probe.ready.thenComposeAsync(ignored -> probe.request("GetVersion", new JsonObject()), worker)
                .whenCompleteAsync((ignored, error) -> {
                    probe.close();
                    if (error == null) result.complete(null);
                    else result.completeExceptionally(new IllegalStateException(
                        probe.authenticationFailed ? "authentication" : "unavailable"));
                }, worker);
        });
        return result;
    }

    public CompletableFuture<JsonObject> manualVisibility(String scene, String source, boolean enabled) {
        return withSession(current -> {
            var args = data("sceneName", scene);
            args.addProperty("sourceName", source);
            return current.request("GetSceneItemId", args).thenComposeAsync(body -> {
                var change = data("sceneName", scene);
                change.addProperty("sceneItemId", body.get("sceneItemId").getAsInt());
                change.addProperty("sceneItemEnabled", enabled);
                return current.request("SetSceneItemEnabled", change);
            }, worker);
        });
    }

    private <T> CompletableFuture<T> withSession(Function<Session, CompletableFuture<T>> action) {
        return CompletableFuture.supplyAsync(() -> {
            if (session == null || !session.ready.isDone() || session.ready.isCompletedExceptionally()) {
                throw new IllegalStateException("OBS is disconnected");
            }
            return session;
        }, worker).thenComposeAsync(action, worker);
    }

    private static List<String> names(JsonObject body, String field, String key) {
        List<String> names = new ArrayList<>();
        body.getAsJsonArray(field).forEach(item -> names.add(item.getAsJsonObject().get(key).getAsString()));
        return names.stream().distinct().sorted().toList();
    }

    void shutdown() {
        var finished = new CompletableFuture<Void>();
        worker.execute(() -> {
            stopping = true;
            desiredLive = false;
            finishShutdown(finished);
        });
        try {
            // Give local OBS a chance to restore the selected input before the JVM exits.
            finished.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException exception) {
            CameraMod.LOGGER.debug("OBS cleanup did not finish before shutdown", exception);
        }
    }

    private void finishShutdown(CompletableFuture<Void> finished) {
        var current = session;
        if (current == null) {
            worker.shutdown();
            finished.complete(null);
        } else if (applying || audioApplying) {
            worker.schedule(() -> finishShutdown(finished), 50, TimeUnit.MILLISECONDS);
        } else {
            audio.retire(current::request, endpoint(current)).handle((ignored, failure) -> null)
                .thenComposeAsync(ignored -> setTarget(current, false), worker).whenCompleteAsync((ignored, failure) -> {
                session = null;
                current.close();
                worker.shutdown();
                finished.complete(null);
            }, worker);
        }
    }

    private static JsonObject data(String key, String value) {
        var data = new JsonObject();
        data.addProperty(key, value);
        return data;
    }

    private final class Session implements WebSocket.Listener {
        private final Config config;
        private final StringBuilder incoming = new StringBuilder();
        private final HashMap<String, CompletableFuture<JsonObject>> requests = new HashMap<>();
        private final CompletableFuture<Void> ready = new CompletableFuture<>();
        private WebSocket socket;
        private CompletableFuture<Void> sends = CompletableFuture.completedFuture(null);
        private int requestId;
        private boolean authenticationFailed;
        private boolean closed;

        Session(Config config) { this.config = config; }

        void connect() {
            ready.orTimeout(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            try {
                if (httpClient == null) httpClient = HttpClient.newHttpClient();
                httpClient.newWebSocketBuilder().connectTimeout(TIMEOUT)
                    .buildAsync(config.uri(), this)
                    .whenCompleteAsync((connected, error) -> {
                        if (error != null) fail();
                        else if (closed) connected.abort();
                    }, worker);
            } catch (Exception exception) {
                fail();
            }
            ready.exceptionallyAsync(error -> {
                close();
                return null;
            }, worker);
        }

        CompletableFuture<JsonObject> request(String type, JsonObject args) {
            if (closed || socket == null) return CompletableFuture.failedFuture(new IllegalStateException("OBS disconnected"));
            String id = Integer.toString(++requestId);
            var reply = new CompletableFuture<JsonObject>();
            requests.put(id, reply);
            var data = data("requestType", type);
            data.addProperty("requestId", id);
            data.add("requestData", args);
            send(6, data);
            reply.orTimeout(TIMEOUT.toSeconds(), TimeUnit.SECONDS)
                .whenCompleteAsync((ignored, error) -> requests.remove(id), worker);
            return reply;
        }

        private void send(int op, JsonObject data) {
            var packet = new JsonObject();
            packet.addProperty("op", op);
            packet.add("d", data);
            var payload = JSON.toJson(packet);
            sends = sends.thenComposeAsync(ignored -> socket.sendText(payload, true).thenAccept(sent -> {}), worker);
            sends.exceptionallyAsync(error -> {
                fail();
                return null;
            }, worker);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
            if (incoming.length() + text.length() > 1_048_576) {
                worker.execute(this::fail);
                return null;
            }
            incoming.append(text);
            if (last) {
                String packet = incoming.toString();
                incoming.setLength(0);
                worker.execute(() -> receive(ws, packet));
            }
            ws.request(1);
            return null;
        }

        private void receive(WebSocket ws, String text) {
            if (closed) {
                ws.abort();
                return;
            }
            socket = ws;
            try {
                var packet = JsonParser.parseString(text).getAsJsonObject();
                var body = packet.getAsJsonObject("d");
                switch (packet.get("op").getAsInt()) {
                    case 0 -> {
                        var identify = new JsonObject();
                        identify.addProperty("rpcVersion", 1);
                        identify.addProperty("eventSubscriptions", 0);
                        if (body.has("authentication")) {
                            var auth = body.getAsJsonObject("authentication");
                            String secret = hash(config.password + auth.get("salt").getAsString());
                            identify.addProperty("authentication", hash(secret + auth.get("challenge").getAsString()));
                        }
                        send(1, identify);
                    }
                    case 2 -> ready.complete(null);
                    case 7 -> {
                        var reply = requests.remove(body.get("requestId").getAsString());
                        if (reply != null) {
                            if (body.getAsJsonObject("requestStatus").get("result").getAsBoolean()) {
                                reply.complete(body.has("responseData") ? body.getAsJsonObject("responseData") : new JsonObject());
                            } else {
                                reply.completeExceptionally(new IllegalStateException("OBS request failed"));
                            }
                        }
                    }
                    default -> { }
                }
            } catch (RuntimeException exception) {
                fail();
            }
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            if (!worker.isShutdown()) {
                try {
                    worker.execute(() -> {
                        authenticationFailed = code == 4009;
                        fail();
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {
                    // A callback may race with normal client shutdown.
                }
            }
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            if (!worker.isShutdown()) worker.execute(this::fail);
        }

        private void fail() {
            close();
            disconnected(this);
        }

        void close() {
            if (closed) return;
            closed = true;
            var failure = new IllegalStateException("OBS disconnected");
            ready.completeExceptionally(failure);
            requests.values().forEach(request -> request.completeExceptionally(failure));
            requests.clear();
            if (socket != null) socket.abort();
        }
    }

    private static String hash(String text) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
