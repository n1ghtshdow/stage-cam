package net.cameramod.cameramod.audio.svc;

import de.maxhenkel.voicechat.api.VoicechatClientApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.integration.freecam.FreecamUtil;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import net.cameramod.cameramod.audio.VoiceCaptureInput;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class SimpleVoiceChatInput implements VoicechatPlugin {
    private static volatile VoiceCaptureInput.Source source;

    @Override
    public String getPluginId() {
        return "stagecam";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        if (VoiceChatMixinPlugin.supported()) {
            registration.registerEvent(ClientVoicechatConnectionEvent.class, SimpleVoiceChatInput::connectionChanged);
        }
    }

    private static synchronized void connectionChanged(ClientVoicechatConnectionEvent event) {
        if (source != null) source.close();
        source = event.isConnected() ? VoiceCaptureInput.connect(id -> canHear(event.getVoicechat(), id)) : null;
    }

    private static boolean canHear(VoicechatClientApi api, UUID speaker) {
        return !api.isDisabled() && !api.isDisconnected()
            && !api.isDisabled(speaker) && !api.isDisconnected(speaker) && api.getVolumeConfig().getVolume(speaker) > 0;
    }

    public static void onPlayback(PlayerSoundPacket packet, short[] pcm, float gain, Vec3 position, float range) {
        var current = source;
        if (current == null || packet.isFromClientAudioChannel() || packet.getCategory() != null
            || !packet.getSender().equals(packet.getChannelId()) || !(gain > 0 && Float.isFinite(gain))
            || !(range > 0 && Float.isFinite(range)) || !current.accepting(packet.getSender())
            || !(FreecamUtil.getDistanceVolume(ClientManager.getCameraState(), range, position) > 0)) return;
        current.submit(packet.getSender(), position, range, gain, pcm);
    }
}
