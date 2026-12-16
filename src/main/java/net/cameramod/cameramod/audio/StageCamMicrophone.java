package net.cameramod.cameramod.audio;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.cameramod.cameramod.CameraMod;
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

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static net.cameramod.cameramod.audio.VoiceDiagnostics.Drop;

public final class StageCamMicrophone {
    private static final int DEFAULT_PORT = 17745;
    private static final int DEFAULT_RADIUS = 24;
    private static ClientLevel world;
    private static MicrophonePose pose;
    private static boolean worldEnabled = true;
    private static boolean voiceEnabled;
    private static boolean mono;
    private static int masterGain = 100;
    private static int worldGain = 100;
    private static int voiceGain = 100;
    private static final Set<UUID> approved = new HashSet<>();
    private static final VoiceBlocklist BLOCKLIST = new VoiceBlocklist();
    private static volatile MicrophoneStream stream;
    private static boolean paused;

    private StageCamMicrophone() {}

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> client.getSoundManager().addListener(StageCamMicrophone::onSound));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != world) {
                leaveWorld();
                world = client.level;
            }
            if (client.isPaused() && !paused) clearSounds();
            paused = client.isPaused();
            refreshVoice(client);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> leaveWorld());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stop());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            dispatcher.register(ClientCommands.literal("setmic")
                .executes(ctx -> setPosition(ctx.getSource(), DEFAULT_RADIUS))
                .then(ClientCommands.argument("radius", IntegerArgumentType.integer(1, 128))
                    .executes(ctx -> setPosition(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius")))));
            dispatcher.register(ClientCommands.literal("mic")
                .executes(ctx -> start(ctx.getSource(), DEFAULT_PORT))
                .then(ClientCommands.argument("port", IntegerArgumentType.integer(1024, 65535))
                    .executes(ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "port")))));
            dispatcher.register(ClientCommands.literal("micback").executes(ctx -> {
                stop();
                ctx.getSource().sendFeedback(Component.literal("StageCam microphone is off."));
                return 1;
            }));
            dispatcher.register(ClientCommands.literal("micstats").executes(ctx -> {
                String status = (stream != null ? stream.statistics() : "StageCam microphone is off.")
                    + " World=" + worldEnabled + ", voiceCapture=" + voiceEnabled + ", approved=" + approved.size()
                    + ", master/world/voice=" + masterGain + "/" + worldGain + "/" + voiceGain + "%"
                    + ", " + (mono ? "mono" : "stereo");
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
            switch (key) {
                case "world" -> {
                    worldEnabled = enabled;
                    clearSounds();
                }
                case "voice" -> voiceEnabled = enabled;
                case "mono" -> mono = enabled;
            }
            updateLevels();
            refreshVoice(ctx.getSource().getClient());
            ctx.getSource().sendFeedback(Component.literal("StageCam " + key + " = " + enabled));
            return 1;
        }));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> number(String key, int min, int max) {
        return ClientCommands.literal(key).then(ClientCommands.argument("value", IntegerArgumentType.integer(min, max)).executes(ctx -> {
            int value = IntegerArgumentType.getInteger(ctx, "value");
            switch (key) {
                case "master" -> masterGain = value;
                case "environment" -> worldGain = value;
                case "speech" -> voiceGain = value;
                case "radius" -> {
                    if (pose == null) {
                        ctx.getSource().sendError(Component.literal("Set a microphone position with /setmic first."));
                        return 0;
                    }
                    pose = new MicrophonePose(pose.position(), pose.yaw(), value);
                    clearSounds();
                }
            }
            updateLevels();
            refreshVoice(ctx.getSource().getClient());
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
        Drop inactive = !voiceEnabled ? Drop.VOICE_OFF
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
        VoiceCaptureInput.update(input, stream, pose, Map.copyOf(participants));
    }

    private static void updateLevels() {
        if (stream != null) {
            stream.mixer().setLevels(new MicrophoneMixer.Levels(masterGain / 100f, worldGain / 100f, voiceGain / 100f, mono));
        }
    }

    public static String voiceIndicator() {
        if (!voiceEnabled || stream == null) return null;
        return VoiceCaptureInput.active() ? "StageCam · VOICE LIVE" : "StageCam · Voice armed";
    }

    private static void leaveWorld() {
        stop();
        approved.clear();
        BLOCKLIST.reset();
        pose = null;
        world = null;
        voiceEnabled = false;
    }

    private static int setPosition(FabricClientCommandSource source, int radius) {
        var player = source.getPlayer();
        if (world != source.getClient().level) {
            leaveWorld();
            world = source.getClient().level;
        }
        pose = new MicrophonePose(player.getEyePosition(), Math.toRadians(player.getYRot()), radius);
        clearSounds();
        refreshVoice(source.getClient());
        var position = pose.position();
        source.sendFeedback(Component.literal(String.format(Locale.ROOT,
            "StageCam microphone at %.2f, %.2f, %.2f, radius %d. Use /mic for the OBS input URL.",
            position.x, position.y, position.z, radius)));
        return 1;
    }

    private static int start(FabricClientCommandSource source, int port) {
        if (pose == null || source.getClient().level != world) {
            source.sendError(Component.literal("Set a microphone position with /setmic first."));
            return 0;
        }
        if (stream == null) {
            try {
                stream = new MicrophoneStream(port);
            } catch (IOException exception) {
                CameraMod.LOGGER.warn("Could not start the StageCam microphone on port {}", port, exception);
                source.sendError(Component.literal("Could not open the local StageCam audio port. Try /mic <port>."));
                return 0;
            }
        }
        updateLevels();
        refreshVoice(source.getClient());
        String url = stream.url();
        source.sendFeedback(Component.literal("StageCam audio URL: ").append(
            Component.literal(url).withStyle(style -> style
                .withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(url)))));
        return 1;
    }

    private static void stop() {
        VoiceCaptureInput.clear(Drop.NO_MIC);
        if (stream != null) {
            stream.close();
            stream = null;
        }
    }

    public static void clearSounds() {
        var current = stream;
        if (current != null) current.mixer().reset();
    }

    private static void onSound(SoundInstance instance, WeighedSoundEvents event, float range) {
        var current = stream;
        var listener = pose;
        if (!worldEnabled || worldGain == 0 || current == null || !current.isConnected() || listener == null) return;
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
