package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraMarkerRenderer;
import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinMinecraft {
    @Inject(method = "renderFrame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;extract(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private void stagecam$renderCamera(boolean advanceGameTime, CallbackInfo ci) {
        CameraModClient.renderCamera((Minecraft) (Object) this, advanceGameTime);
    }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
    private void stagecam$submitMarkers(boolean advanceGameTime, CallbackInfo ci) {
        if (advanceGameTime) CameraMarkerRenderer.render((Minecraft) (Object) this);
    }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/CommandEncoder;submit()V", shift = At.Shift.AFTER))
    private void stagecam$presentCamera(boolean advanceGameTime, CallbackInfo ci) {
        CameraModClient.presentCameraFrame();
    }
}
