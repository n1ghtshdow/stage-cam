package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SectionOcclusionGraph.class)
public class MixinSectionOcclusionGraph {
    @Inject(method = "consumeFrustumUpdate", at = @At("HEAD"), cancellable = true)
    private void stagecam$leaveUpdateForPlayer(CallbackInfoReturnable<Boolean> cir) {
        if (CameraModClient.renderingCameraPass) cir.setReturnValue(false);
    }
}
