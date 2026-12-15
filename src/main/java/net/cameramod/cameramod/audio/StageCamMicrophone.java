package net.cameramod.cameramod.audio;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.cameramod.cameramod.CameraMod;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.Locale;

public final class StageCamMicrophone {
    private static final int DEFAULT_PORT = 17745;
    private static final int DEFAULT_RADIUS = 24;
    private static ClientLevel world;
    private static Pose pose;
    private static volatile MicrophoneStream stream;
    private static boolean paused;

    private StageCamMicrophone() {}

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> client.getSoundManager().addListener(StageCamMicrophone::onSound));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != world) {
                stop();
                pose = null;
                world = client.level;
            }
            if (client.isPaused() && !paused) clearSounds();
            paused = client.isPaused();
        });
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
                String status = stream != null ? stream.statistics() : "StageCam microphone is off.";
                ctx.getSource().sendFeedback(Component.literal(status));
                return 1;
            }));
        });
    }

    private static int setPosition(FabricClientCommandSource source, int radius) {
        var player = source.getPlayer();
        world = source.getClient().level;
        pose = new Pose(player.getEyePosition(), Math.toRadians(player.getYRot()), radius);
        clearSounds();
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
        String url = stream.url();
        source.sendFeedback(Component.literal("StageCam audio URL: ").append(
            Component.literal(url).withStyle(style -> style
                .withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(url)))));
        return 1;
    }

    private static void stop() {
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
        if (current == null || !current.isConnected() || listener == null) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level != world || client.isPaused()
            || instance.isRelative() || instance.getAttenuation() != SoundInstance.Attenuation.LINEAR
            || instance.isLooping() || instance instanceof TickableSoundInstance) return;
        var sound = instance.getSound();
        if (sound.shouldStream()) return;

        double x = instance.getX() - listener.position().x;
        double y = instance.getY() - listener.position().y;
        double z = instance.getZ() - listener.position().z;
        double distance = Math.sqrt(x * x + y * y + z * z);
        double limit = Math.min(range, listener.radius());
        double volume = Math.min(instance.getVolume(), 1.0) * (1.0 - distance / limit);
        if (!(distance < limit && volume > 0 && Double.isFinite(volume) && Float.isFinite(instance.getPitch()))) return;
        double horizontal = Math.hypot(x, z);
        double pan = horizontal == 0 ? 0
            : (-Math.cos(listener.yaw()) * x - Math.sin(listener.yaw()) * z) / horizontal;
        double angle = (Math.clamp(pan, -1, 1) + 1) * Math.PI / 4;
        client.getResourceManager().getResource(sound.getPath()).ifPresent(resource ->
            current.mixer().submit(sound.getPath(), resource, Math.clamp(instance.getPitch(), 0.5f, 2.0f),
                (float) (volume * Math.cos(angle)), (float) (volume * Math.sin(angle))));
    }

    private record Pose(Vec3 position, double yaw, int radius) {}
}
