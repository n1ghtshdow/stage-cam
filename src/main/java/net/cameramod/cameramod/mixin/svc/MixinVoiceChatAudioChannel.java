package net.cameramod.cameramod.mixin.svc;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.client.speaker.Speaker;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import net.cameramod.cameramod.audio.VoiceDiagnostics;
import net.cameramod.cameramod.audio.svc.SimpleVoiceChatInput;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AudioChannel.class, remap = false)
public class MixinVoiceChatAudioChannel {
    @Inject(method = "writeToSpeaker", at = @At("HEAD"))
    private void stagecam$countDecoded(SoundPacket<?> packet, short[] pcm, CallbackInfo ci) {
        VoiceDiagnostics.received();
    }

    @WrapOperation(method = "writeToSpeaker", at = @At(value = "INVOKE",
        target = "Lde/maxhenkel/voicechat/voice/client/speaker/Speaker;play([SFLnet/minecraft/world/phys/Vec3;Ljava/lang/String;F)V",
        ordinal = 0, remap = false))
    private void stagecam$onSpatialPlayback(Speaker speaker, short[] pcm, float gain, Vec3 position, String category,
                                            float range, Operation<Void> original, @Local(argsOnly = true) SoundPacket<?> packet,
                                            @Local(index = 13) float distanceGain, @Share("playback") LocalBooleanRef playback) {
        original.call(speaker, pcm, gain, position, category, range);
        playback.set(true);
        SimpleVoiceChatInput.onPlayback(packet, pcm, gain, position, range, distanceGain);
    }

    // SVC's player-relative freecam branch has the same authenticated player and position.
    // Its original speaker gain includes distance; undo that attenuation for the separate mix.
    @WrapOperation(method = "writeToSpeaker", at = @At(value = "INVOKE",
        target = "Lde/maxhenkel/voicechat/voice/client/speaker/Speaker;play([SFLjava/lang/String;)V",
        ordinal = 2, remap = false))
    private void stagecam$onFreecamPlayback(Speaker speaker, short[] pcm, float gain, String category,
                                            Operation<Void> original, @Local(index = 7) PlayerSoundPacket packet,
                                            @Local(index = 11) Vec3 position, @Local(index = 13) float distanceGain,
                                            @Share("playback") LocalBooleanRef playback) {
        original.call(speaker, pcm, gain, category);
        playback.set(true);
        SimpleVoiceChatInput.onPlayback(packet, pcm, distanceGain > 0 ? gain / distanceGain : gain,
            position, packet.getDistance(), distanceGain);
    }

    @Inject(method = "writeToSpeaker", at = @At("RETURN"))
    private void stagecam$countRejectedRoute(SoundPacket<?> packet, short[] pcm, CallbackInfo ci,
                                             @Share("playback") LocalBooleanRef playback) {
        if (!playback.get()) SimpleVoiceChatInput.noPlayback(packet);
    }
}
