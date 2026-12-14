package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraHud;
import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class MixinGameRenderer {
    @Unique private boolean stagecam$drawCameraHud;
    @Inject(method = "extractOptions", at = @At("TAIL"))
    private void stagecam$extractCameraOptions(CallbackInfo ci) {
        if (!CameraModClient.renderingCameraPass) return;
        var state = ((GameRenderer) (Object) this).gameRenderState().optionsRenderState;
        state.cameraType = CameraModClient.egoMode ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_FRONT;
        state.bobView = false;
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

        // Use the actual source target's GUI scale. The camera blit then scales
        // the composited world and HUD together, including full-screen glyphs.
        var state = ((GameRenderer) (Object) this).gameRenderState();
        state.levelRenderState.render3dCrosshair = false;
        stagecam$drawCameraHud = ((CameraHud) gui.hud).stagecam$extract(state.guiRenderState, time);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void stagecam$renderGuiOrCaptureCamera(GuiRenderer gui) {
        if (CameraModClient.renderingCameraPass) {
            if (stagecam$drawCameraHud) gui.render();
            var texture = ((GameRenderer) (Object) this).mainRenderTarget().getColorTextureView();
            if (texture != null) CameraModClient.captureCameraFrame(texture);
        } else {
            gui.render();
        }
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V"))
    private void stagecam$endMainGuiFrame(GuiRenderer gui) {
        if (!CameraModClient.renderingCameraPass) gui.endFrame();
    }
}
