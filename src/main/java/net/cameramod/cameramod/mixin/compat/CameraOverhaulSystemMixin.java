package net.cameramod.cameramod.mixin.compat;

import net.cameramod.cameramod.CameraModClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "mirsario.cameraoverhaul.CameraSystem", remap = false)
final class CameraOverhaulSystemMixin {
    @Inject(method = {"onCameraUpdate", "modifyCameraTransform"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void stagecam$keepEffectsOnPlayerCamera(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }
}
