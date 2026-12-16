package net.cameramod.cameramod.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.cameramod.cameramod.CameraRenderAccess;
import net.cameramod.cameramod.StageCamSettings;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class MixinGameRenderer implements CameraRenderAccess {
    @Shadow @Final @Mutable private RenderTarget mainRenderTarget;
    @Shadow @Final private GuiRenderer guiRenderer;
    @Shadow @Final @Mutable private Camera mainCamera;

    @Override
    public void stagecam$setCamera(Camera camera) {
        mainCamera = camera;
    }

    @Override
    public void stagecam$setTarget(RenderTarget target) {
        mainRenderTarget = target;
    }

    @Override
    public void stagecam$drawHud() {
        guiRenderer.render();
    }

    @Inject(method = "extractWindow", at = @At("TAIL"))
    private void stagecam$cameraViewport(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) {
            var viewport = ((GameRenderer) (Object) this).gameRenderState().windowRenderState;
            viewport.width = mainRenderTarget.width;
            viewport.height = mainRenderTarget.height;
        }
    }

    @Inject(method = "extractOptions", at = @At("TAIL"))
    private void stagecam$extractCameraOptions(CallbackInfo ci) {
        if (!CameraModClient.renderingCameraPass) return;
        var state = ((GameRenderer) (Object) this).gameRenderState().optionsRenderState;
        state.cameraType = CameraModClient.egoMode ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_FRONT;
        state.bobView = false;
        if (!StageCamSettings.get().clouds) state.cloudStatus = CloudStatus.OFF;
    }

    @Inject(method = "shouldRenderBlockOutline", at = @At("HEAD"), cancellable = true)
    private void stagecam$hideBlockOutline(CallbackInfoReturnable<Boolean> cir) {
        if (CameraModClient.renderingCameraPass) cir.setReturnValue(false);
    }

    @Inject(method = "tryTakeScreenshotIfNeeded", at = @At("HEAD"), cancellable = true)
    private void stagecam$skipWorldIcon(CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }

    @Redirect(method = "extract", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/Gui;extractRenderState(Lnet/minecraft/client/DeltaTracker;ZZ)V"))
    private void stagecam$extractMainGui(Gui gui, DeltaTracker time, boolean renderLevel, boolean resourcesLoaded) {
        if (!CameraModClient.renderingCameraPass) {
            gui.extractRenderState(time, renderLevel, resourcesLoaded);
            return;
        }

        var state = ((GameRenderer) (Object) this).gameRenderState();
        state.guiRenderState.reset();
        state.levelRenderState.render3dCrosshair = false;
        var settings = StageCamSettings.get();
        var entities = state.levelRenderState.entityRenderStates;
        if (settings.entityDistance > 0) {
            double distanceSq = (double) settings.entityDistance * settings.entityDistance;
            entities.removeIf(entity -> entity.distanceToCameraSq > distanceSq);
        }
        if (!settings.entityShadows) {
            entities.forEach(entity -> entity.shadowPieces.clear());
        }
        if (!settings.particles) state.levelRenderState.particlesRenderState.reset();
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void stagecam$renderGuiOrCaptureCamera(GuiRenderer gui) {
        if (!CameraModClient.renderingCameraPass) gui.render();
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V"))
    private void stagecam$endMainGuiFrame(GuiRenderer gui) {
        if (!CameraModClient.renderingCameraPass) gui.endFrame();
    }
}
