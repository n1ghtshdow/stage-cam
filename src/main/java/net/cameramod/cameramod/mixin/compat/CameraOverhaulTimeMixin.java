package net.cameramod.cameramod.mixin.compat;

import net.cameramod.cameramod.CameraModClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "mirsario.cameraoverhaul.TimeSystem", remap = false)
final class CameraOverhaulTimeMixin {
    @Inject(method = "update", at = @At("HEAD"), cancellable = true, require = 0)
    private static void stagecam$keepTimeOnPlayerPass(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }
}
