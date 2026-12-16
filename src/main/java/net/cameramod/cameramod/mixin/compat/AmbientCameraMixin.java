package net.cameramod.cameramod.mixin.compat;

import net.cameramod.cameramod.CameraModClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.ambientcamera.client.AmbientCameraClient", remap = false)
final class AmbientCameraMixin {
    @Inject(method = "calculateCameraPose", at = @At("HEAD"), cancellable = true, require = 0)
    private static void stagecam$keepAmbientPoseOnPlayerCamera(CallbackInfoReturnable<Object> cir) {
        if (CameraModClient.renderingCameraPass) cir.setReturnValue(null);
    }
}
