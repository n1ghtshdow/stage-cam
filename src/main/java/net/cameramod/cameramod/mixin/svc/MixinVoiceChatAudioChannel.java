package net.cameramod.cameramod.mixin.svc;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.client.speaker.Speaker;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.SoundPacket;
import net.cameramod.cameramod.audio.svc.SimpleVoiceChatInput;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AudioChannel.class, remap = false)
public class MixinVoiceChatAudioChannel {
    @WrapOperation(method = "writeToSpeaker", at = @At(value = "INVOKE",
        target = "Lde/maxhenkel/voicechat/voice/client/speaker/Speaker;play([SFLnet/minecraft/world/phys/Vec3;Ljava/lang/String;F)V",
        remap = false), require = 2)
    private void stagecam$onSpatialPlayback(Speaker speaker, short[] pcm, float gain, Vec3 position, String category,
                                            float range, Operation<Void> original, @Local(argsOnly = true) SoundPacket<?> packet) {
        original.call(speaker, pcm, gain, position, category, range);
        if (packet instanceof PlayerSoundPacket player) {
            SimpleVoiceChatInput.onPlayback(player, pcm, gain, position, range);
        }
    }
}
