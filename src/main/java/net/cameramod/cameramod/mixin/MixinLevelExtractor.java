package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public class MixinLevelExtractor {
    @Shadow private double prevCamRotX;
    @Shadow private double prevCamRotY;
    @Unique private double stagecam$playerPitch;
    @Unique private double stagecam$playerYaw;

    @Inject(method = "extract", at = @At("HEAD"))
    private void stagecam$savePlayerCullingAngles(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) {
            stagecam$playerPitch = prevCamRotX;
            stagecam$playerYaw = prevCamRotY;
        }
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void stagecam$restorePlayerCullingAngles(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) {
            prevCamRotX = stagecam$playerPitch;
            prevCamRotY = stagecam$playerYaw;
        }
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"), cancellable = true)
    private void stagecam$keepPlayerFrustum(Frustum frustum, CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }

    @Redirect(method = "extract", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;flipUpdateTrackingSets()V"))
    private void stagecam$keepChunkUpdatesForMainView(ClientChunkCache cache) {
        if (!CameraModClient.renderingCameraPass) cache.flipUpdateTrackingSets();
    }

    @Redirect(method = "extract", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/SectionUpdateTracker;repositionCamera(Lnet/minecraft/core/SectionPos;)V"))
    private void stagecam$trackSectionsAroundPlayer(SectionUpdateTracker tracker, SectionPos position) {
        if (!CameraModClient.renderingCameraPass) tracker.repositionCamera(position);
    }
}
