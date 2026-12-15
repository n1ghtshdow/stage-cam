package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.audio.StageCamMicrophone;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundEngine.class)
public class MixinSoundEngine {
    @Inject(method = "stopAll", at = @At("HEAD"))
    private void stagecam$clearMicrophoneSounds(CallbackInfo ci) {
        StageCamMicrophone.clearSounds();
    }
}
