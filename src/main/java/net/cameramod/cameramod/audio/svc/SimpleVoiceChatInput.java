package net.cameramod.cameramod.audio.svc;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.plugins.impl.VoicechatClientApiImpl;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.common.GroupSoundPacket;
import de.maxhenkel.voicechat.voice.common.LocationSoundPacket;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import net.cameramod.cameramod.CameraMod;
import net.cameramod.cameramod.audio.VoiceCaptureInput;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

import static net.cameramod.cameramod.audio.VoiceDiagnostics.Drop;

public final class SimpleVoiceChatInput implements VoicechatPlugin {
    private static volatile VoiceCaptureInput.Source source;
    private static volatile String status = "waiting for SVC";
    private static boolean adapterFailed;

    @Override
    public String getPluginId() {
        return "stagecam";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        if (!VoiceChatMixinPlugin.supported()) return;
        registration.registerEvent(ClientVoicechatConnectionEvent.class, event -> {
            if (!event.isConnected()) updateConnection(false, event.getVoicechat());
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            var voice = ClientManager.getClient();
            var connection = voice == null ? null : voice.getConnection();
            updateConnection(connection != null && connection.isConnected(), VoicechatClientApiImpl.instance());
        });
    }

    public static String connectionStatus() { return status; }

    private static synchronized void updateConnection(boolean connected, VoicechatClientApi api) {
        if (!connected) {
            if (source != null) source.close();
            source = null;
            adapterFailed = false;
            status = "disconnected";
            return;
        }
        if (adapterFailed) return;
        status = api.isDisabled() ? "connected (SVC disabled)" : "connected";
        if (source == null) source = VoiceCaptureInput.connect(id -> denial(api, id));
    }

    private static Drop denial(VoicechatClientApi api, UUID speaker) {
        if (api.isDisabled() || api.isDisabled(speaker)) return Drop.SVC_DISABLED;
        return api.getVolumeConfig().getVolume(speaker) > 0 ? null : Drop.MUTED;
    }

    public static void noPlayback(SoundPacket<?> packet) {
        Drop route = rejectedRoute(packet);
        (route != null ? route : Drop.NO_SVC_PLAYBACK).record();
    }

    private static Drop rejectedRoute(SoundPacket<?> packet) {
        if (packet instanceof GroupSoundPacket) return Drop.GROUP;
        if (packet instanceof LocationSoundPacket) return Drop.ANONYMOUS;
        if (!(packet instanceof PlayerSoundPacket player) || player.isFromClientAudioChannel()
            || player.getCategory() != null || !player.getSender().equals(player.getChannelId())) return Drop.UNSUPPORTED_ROUTE;
        return null;
    }

    public static void onPlayback(SoundPacket<?> packet, short[] pcm, float gain, Vec3 position, float range, float listenerGain) {
        try {
            Drop rejected = rejectedRoute(packet);
            if (rejected == null && (pcm == null || pcm.length != 960)) rejected = Drop.INVALID_PCM;
            if (rejected == null && !(listenerGain > 0 && Float.isFinite(listenerGain))) rejected = Drop.OPERATOR_RANGE;
            var current = source;
            if (rejected == null && current == null) rejected = Drop.NO_SOURCE;
            if (rejected != null) {
                rejected.record();
            } else {
                current.submit(packet.getSender(), position, range, gain, pcm);
            }
        } catch (RuntimeException | LinkageError failure) {
            stopAfterFailure(failure);
        }
    }

    private static synchronized void stopAfterFailure(Throwable failure) {
        Drop.ADAPTER_ERROR.record();
        if (adapterFailed) return;
        adapterFailed = true;
        if (source != null) source.close();
        source = null;
        status = "connected (StageCam adapter error)";
        CameraMod.LOGGER.warn("StageCam voice capture paused until SVC reconnects", failure);
    }
}
