package net.cameramod.cameramod.audio;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.cameramod.cameramod.CameraMod;
import net.cameramod.cameramod.CameraModClient;
import net.cameramod.cameramod.ObsConnection;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.cameramod.cameramod.audio.svc.SimpleVoiceChatInput;
import net.cameramod.cameramod.audio.svc.VoiceChatMixinPlugin;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static net.cameramod.cameramod.audio.VoiceDiagnostics.Drop;

public final class StageCamMicrophone {
    private static final int DEFAULT_PORT = 17745;
    private static final int DEFAULT_RADIUS = 24;
    private static ClientLevel world;
    private static MicrophonePose pose;
    private static MicrophoneLibrary library;
    private static String scope;
    private static MicrophoneLibrary.Profile active;
    private static long captureRevision;
    private static final Set<UUID> approved = new HashSet<>();
    private static final VoiceBlocklist BLOCKLIST = new VoiceBlocklist();
    private static volatile MicrophoneStream stream;
    private static boolean paused;

    private StageCamMicrophone() {}

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            client.getSoundManager().addListener(StageCamMicrophone::onSound);
            if (net.cameramod.cameramod.StageCamSettings.get().obsAudioManaged) ensureEndpoint();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            syncWorld(client);
            if (client.isPaused() && !paused) clearSounds();
            paused = client.isPaused();
            updatePose(client);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> leaveWorld());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            deactivate();
            if (stream != null) stream.close();
            stream = null;
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            dispatcher.register(ClientCommands.literal("setmic")
                .executes(ctx -> setPosition(ctx.getSource(), DEFAULT_RADIUS))
                .then(ClientCommands.argument("radius", IntegerArgumentType.integer(1, 128))
                    .executes(ctx -> setPosition(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius")))));
            dispatcher.register(ClientCommands.literal("mic")
                .executes(ctx -> start(ctx.getSource(), DEFAULT_PORT))
                .then(ClientCommands.argument("port", IntegerArgumentType.integer(1024, 65535))
                    .executes(ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "port")))));
            dispatcher.register(ClientCommands.literal("micuse").then(ClientCommands.argument("id", UuidArgument.uuid())
                .executes(ctx -> activate(ctx.getSource().getClient(), ctx.getArgument("id", UUID.class), DEFAULT_PORT)
                    ? 1 : failure(ctx.getSource()))));
            dispatcher.register(ClientCommands.literal("miclist").executes(ctx -> {
                var data = library(ctx.getSource().getClient());
                if (data == null) return failure(ctx.getSource());
                for (var item : data.profiles()) ctx.getSource().sendFeedback(Component.literal(item.name + " · " + item.id));
                return 1;
            }));
            dispatcher.register(ClientCommands.literal("micadd").then(ClientCommands.argument("name", StringArgumentType.greedyString())
                .executes(ctx -> {
                    var data = library(ctx.getSource().getClient());
                    if (data == null) return failure(ctx.getSource());
                    var item = data.create(ctx.getSource().getClient(), StringArgumentType.getString(ctx, "name"));
                    data.select(item.id);
                    ctx.getSource().sendFeedback(Component.literal(item.name + " · " + item.id));
                    return 1;
                })));
            dispatcher.register(ClientCommands.literal("micbind").then(ClientCommands.argument("set", IntegerArgumentType.integer(1))
                .then(ClientCommands.argument("slot", IntegerArgumentType.integer(1, 9))
                    .then(ClientCommands.argument("id", UuidArgument.uuid()).executes(ctx -> {
                        var client = ctx.getSource().getClient();
                        var data = library(client);
                        int set = IntegerArgumentType.getInteger(ctx, "set");
                        int slot = IntegerArgumentType.getInteger(ctx, "slot");
                        UUID id = ctx.getArgument("id", UUID.class);
                        if (data == null || data.get(id) == null
                            || !CameraMod.getCamerasForSet(client.player.getUUID(), set).containsKey(slot)) return failure(ctx.getSource());
                        data.bind(set, slot, id);
                        return 1;
                    })))));
            dispatcher.register(ClientCommands.literal("micauto").then(ClientCommands.argument("enabled", BoolArgumentType.bool())
                .executes(ctx -> {
                    var data = library(ctx.getSource().getClient());
                    if (data == null) return failure(ctx.getSource());
                    data.auto(BoolArgumentType.getBool(ctx, "enabled"));
                    return 1;
                })));
            dispatcher.register(ClientCommands.literal("micback").executes(ctx -> {
                deactivate();
                ctx.getSource().sendFeedback(Component.literal("StageCam microphone is off."));
                return 1;
            }));
            dispatcher.register(ClientCommands.literal("micstats").executes(ctx -> {
                String status = (stream != null ? stream.statistics() : "StageCam microphone endpoint is off.")
                    + " · " + (active == null ? "no active mic" : active.name + " · " + active.mode
                        + ", world=" + active.world + ", voiceCapture=" + active.voice
                        + ", master/world/voice=" + active.master + "/" + active.environment + "/" + active.speech + "%"
                        + ", " + (active.mono ? "mono" : "stereo")) + ", approved=" + approved.size();
                ctx.getSource().sendFeedback(Component.literal(status));
                String connection = !FabricLoader.getInstance().isModLoaded("voicechat") ? "not installed"
                    : VoiceChatMixinPlugin.supported() ? SimpleVoiceChatInput.connectionStatus() : "unsupported version";
                ctx.getSource().sendFeedback(Component.literal("SVC connection=" + connection + " · " + VoiceDiagnostics.counts()));
                ctx.getSource().sendFeedback(Component.literal(VoiceDiagnostics.drops()));
                return 1;
            }));
            dispatcher.register(ClientCommands.literal("micconfig")
                .then(toggle("world"))
                .then(toggle("voice"))
                .then(toggle("mono"))
                .then(number("master", 0, 200))
                .then(number("environment", 0, 200))
                .then(number("speech", 0, 200))
                .then(number("radius", 1, 128)));
            dispatcher.register(ClientCommands.literal("micvoice")
                .then(approval("allow", true))
                .then(approval("exclude", false))
                .then(ClientCommands.literal("list").executes(ctx -> {
                    ctx.getSource().sendFeedback(Component.literal("StageCam approved voices: " + approved));
                    return 1;
                }))
                .then(ClientCommands.literal("clear").executes(ctx -> {
                    approved.clear();
                    refreshVoice(ctx.getSource().getClient());
                    ctx.getSource().sendFeedback(Component.literal("StageCam voice approvals cleared."));
                    return 1;
                })));
        });
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> toggle(String key) {
        return ClientCommands.literal(key).then(ClientCommands.argument("enabled", BoolArgumentType.bool()).executes(ctx -> {
            boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
            var data = library(ctx.getSource().getClient());
            var profile = active != null ? active : data == null ? null : data.selected();
            if (profile == null) return failure(ctx.getSource());
            switch (key) {
                case "world" -> profile.world = enabled;
                case "voice" -> profile.voice = enabled;
                case "mono" -> profile.mono = enabled;
            }
            edited(ctx.getSource().getClient(), profile);
            ctx.getSource().sendFeedback(Component.literal("StageCam " + key + " = " + enabled));
            return 1;
        }));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> number(String key, int min, int max) {
        return ClientCommands.literal(key).then(ClientCommands.argument("value", IntegerArgumentType.integer(min, max)).executes(ctx -> {
            int value = IntegerArgumentType.getInteger(ctx, "value");
            var data = library(ctx.getSource().getClient());
            var profile = active != null ? active : data == null ? null : data.selected();
            if (profile == null) return failure(ctx.getSource());
            switch (key) {
                case "master" -> profile.master = value;
                case "environment" -> profile.environment = value;
                case "speech" -> profile.speech = value;
                case "radius" -> profile.radius = value;
            }
            edited(ctx.getSource().getClient(), profile);
            ctx.getSource().sendFeedback(Component.literal("StageCam " + key + " = " + value));
            return 1;
        }));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> approval(String key, boolean allow) {
        return ClientCommands.literal(key).then(ClientCommands.argument("player", UuidArgument.uuid()).executes(ctx -> {
            UUID player = ctx.getArgument("player", UUID.class);
            if (allow) {
                if (!approved.contains(player) && approved.size() >= 24) {
                    ctx.getSource().sendError(Component.literal("StageCam supports up to 24 approved speakers."));
                    return 0;
                }
                approved.add(player);
            } else {
                approved.remove(player);
            }
            refreshVoice(ctx.getSource().getClient());
            ctx.getSource().sendFeedback(Component.literal("StageCam voice " + key + ": " + player));
            return 1;
        }));
    }

    private static void refreshVoice(Minecraft client) {
        var input = VoiceCaptureInput.source();
        Drop inactive = active == null || !active.voice ? Drop.VOICE_OFF
            : stream == null || pose == null || client.level == null || client.level != world || client.player == null ? Drop.NO_MIC
            : client.isPaused() ? Drop.PAUSED : input == null ? Drop.NO_SOURCE : null;
        if (inactive != null) {
            VoiceCaptureInput.clear(inactive);
            return;
        }

        var social = client.getPlayerSocialManager();
        Set<UUID> candidates = new HashSet<>();
        Map<UUID, VoiceCaptureInput.Eligibility> participants = new HashMap<>();
        for (UUID id : approved) {
            var player = world.getPlayerByUUID(id);
            Drop denial = player == null || player == client.player || player.isSpectator() ? Drop.NO_PLAYER
                : social.isHidden(id) ? Drop.HIDDEN : input.denial(id);
            if (denial == null) candidates.add(id);
            else participants.put(id, new VoiceCaptureInput.Eligibility(denial));
        }

        var checked = BLOCKLIST.check(social, candidates);
        for (UUID id : candidates) {
            var status = checked.unblocked().contains(id) ? VoiceCaptureInput.Eligibility.ALLOWED
                : new VoiceCaptureInput.Eligibility(checked.checked().contains(id) ? Drop.BLOCKED : Drop.BLOCKLIST_PENDING);
            participants.put(id, status);
        }
        VoiceCaptureInput.update(input, stream, pose, captureRevision, Map.copyOf(participants));
    }

    private static void updateLevels() {
        if (stream == null || active == null) return;
        stream.mixer().setLevels(new MicrophoneMixer.Levels(active.master / 100f, active.environment / 100f,
            active.speech / 100f, active.mono));
    }

    public static String voiceIndicator() {
        if (active == null || !active.voice || stream == null) return null;
        return VoiceCaptureInput.active() ? "StageCam · VOICE LIVE" : "StageCam · Voice armed";
    }

    static MicrophoneLibrary library(Minecraft client) {
        syncWorld(client);
        return library;
    }

    private static void syncWorld(Minecraft client) {
        if (client.level == world) return;
        deactivate();
        approved.clear();
        BLOCKLIST.reset();
        world = client.level;
        String key = world == null ? null : MicrophoneLibrary.scope(client);
        if (!Objects.equals(key, scope) || library == null) {
            library = world == null ? null : new MicrophoneLibrary(key);
        }
        scope = key;
    }

    private static void leaveWorld() {
        deactivate();
        approved.clear();
        BLOCKLIST.reset();
        world = null;
        library = null;
        scope = null;
    }

    private static int setPosition(FabricClientCommandSource source, int radius) {
        var client = source.getClient();
        var data = library(client);
        if (data == null) return failure(source);
        var profile = data.quick(client);
        profile.mode = MicrophoneLibrary.Mode.INDEPENDENT;
        profile.move(client);
        profile.radius = radius;
        data.select(profile.id);
        if (profile == active) edited(client, profile);
        source.sendFeedback(Component.literal(String.format(Locale.ROOT,
            "StageCam microphone at %.2f, %.2f, %.2f, radius %d. Use /mic for the OBS input URL.",
            profile.x, profile.y, profile.z, radius)));
        return 1;
    }

    private static int failure(FabricClientCommandSource source) {
        source.sendError(Component.literal("StageCam needs a saved microphone in this dimension and a free local audio port."));
        return 0;
    }

    private static int start(FabricClientCommandSource source, int port) {
        var client = source.getClient();
        var data = library(client);
        var selected = data == null ? null : data.selected();
        if (selected == null || !activate(client, selected.id, port)) return failure(source);
        String url = stream.url();
        source.sendFeedback(Component.literal("StageCam audio URL: ").append(
            Component.literal(url).withStyle(style -> style
                .withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(url)))));
        return 1;
    }

    static boolean ensureEndpoint(int port) {
        if (stream != null) return true;
        try {
            stream = new MicrophoneStream(port);
            ObsConnection.get().setAudioFeed(stream.url(), false);
            return true;
        } catch (IOException exception) {
            CameraMod.LOGGER.warn("Could not start the StageCam microphone on port {}", port, exception);
            return false;
        }
    }

    static boolean activate(Minecraft client, UUID id, int port) {
        var data = library(client);
        var profile = data == null ? null : data.get(id);
        if (profile == null || !profile.dimension.equals(MicrophoneLibrary.dimension(client))
            || !ensureEndpoint(port)) return false;
        if (active == profile) return true;
        active = profile;
        data.select(id);
        clearSounds();
        updateLevels();
        updatePose(client);
        return true;
    }

    static boolean activate(Minecraft client, UUID id) { return activate(client, id, DEFAULT_PORT); }
    static boolean ensureEndpoint() { return ensureEndpoint(DEFAULT_PORT); }
    static boolean isActive(UUID id) { return active != null && active.id.equals(id); }
    static boolean receiving() { return stream != null && stream.isConnected(); }
    static boolean live() { return pose != null; }

    static void edited(Minecraft client, MicrophoneLibrary.Profile profile) {
        library.save();
        if (profile == active) {
            clearSounds();
            updateLevels();
            updatePose(client);
        }
    }

    static void delete(UUID id) {
        if (isActive(id)) deactivate();
        library.remove(id);
    }

    public static void cameraSelected(Minecraft client, int set, int slot) {
        var data = library(client);
        if (data == null || !data.auto()) return;
        UUID id = data.binding(set, slot);
        if (id != null) activate(client, id);
    }

    public static void cameraStopped() {
        if (library != null && library.stopWithCamera()) deactivate();
    }

    public static void cameraDeleted(Minecraft client, int set, int slot) {
        var data = library(client);
        if (data != null && data.binding(set, slot) != null) data.bind(set, slot, null);
    }

    static void deactivate() {
        if (active != null) {
            active = null;
            clearSounds();
        }
        pose = null;
        VoiceCaptureInput.clear(Drop.NO_MIC);
        if (stream != null) ObsConnection.get().setAudioFeed(stream.url(), false);
    }

    private static void updatePose(Minecraft client) {
        boolean hadPose = pose != null;
        if (active == null || client.player == null || world == null) {
            pose = null;
        } else {
            pose = switch (active.mode) {
                case INDEPENDENT -> new MicrophonePose(new Vec3(active.x, active.y, active.z),
                    Math.toRadians(active.yaw), active.radius);
                case PLAYER -> new MicrophonePose(client.player.getEyePosition(),
                    Math.toRadians(client.player.getYRot()), active.radius);
                case CAMERA -> {
                    var camera = CameraModClient.microphoneCamera();
                    yield camera == null ? null : new MicrophonePose(camera.position(), Math.toRadians(camera.yRot()), active.radius);
                }
            };
        }
        if (hadPose && pose == null) clearSounds();
        refreshVoice(client);
        if (stream != null) ObsConnection.get().setAudioFeed(stream.url(), pose != null && !client.isPaused() && stream.isConnected());
    }

    public static void clearSounds() {
        captureRevision++;
        VoiceCaptureInput.clear(Drop.NO_MIC);
        var current = stream;
        if (current != null) current.mixer().reset();
    }

    private static void onSound(SoundInstance instance, WeighedSoundEvents event, float range) {
        var current = stream;
        var listener = pose;
        if (active == null || !active.world || active.environment == 0 || current == null || !current.isConnected() || listener == null) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level != world || client.isPaused()
            || instance.isRelative() || instance.getAttenuation() != SoundInstance.Attenuation.LINEAR
            || instance.isLooping() || instance instanceof TickableSoundInstance) return;
        var sound = instance.getSound();
        if (sound.shouldStream()) return;

        var gain = listener.spatialize(instance.getX(), instance.getY(), instance.getZ(),
            range, Math.min(instance.getVolume(), 1.0f));
        if (gain == null || !Float.isFinite(instance.getPitch())) return;
        client.getResourceManager().getResource(sound.getPath()).ifPresent(resource ->
            current.mixer().submit(sound.getPath(), resource, Math.clamp(instance.getPitch(), 0.5f, 2.0f),
                gain.left(), gain.right()));
    }
}
