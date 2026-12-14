package net.cameramod.cameramod.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.cameramod.cameramod.CameraHud;
import net.cameramod.cameramod.CameraHudSettings;
import net.cameramod.cameramod.CameraHudSettings.Layer;
import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Hud.class)
public abstract class MixinHud implements CameraHud {
    @Shadow private Component title;
    @Shadow private Component subtitle;
    @Shadow private int titleTime;
    @Shadow private Component overlayMessageString;
    @Shadow private int overlayMessageTime;
    @Shadow @Final private BossHealthOverlay bossOverlay;

    @Invoker("extractTitle")
    protected abstract void stagecam$extractTitle(GuiGraphicsExtractor graphics, DeltaTracker delta);

    @Invoker("extractOverlayMessage")
    protected abstract void stagecam$extractActionBar(GuiGraphicsExtractor graphics, DeltaTracker delta);

    @Override
    public boolean stagecam$hasTitle() {
        return title != null && titleTime > 0 && (CameraHudSettings.isEnabled(Layer.TITLE)
            || (subtitle != null && CameraHudSettings.isEnabled(Layer.SUBTITLE)));
    }

    @Override
    public boolean stagecam$extract(GuiRenderState state, DeltaTracker delta, int width, int height) {
        boolean drawBoss = CameraHudSettings.isEnabled(Layer.BOSS_BAR)
            && !((BossHealthOverlayAccessor) bossOverlay).stagecam$events().isEmpty();
        boolean drawAction = CameraHudSettings.isEnabled(Layer.ACTION_BAR)
            && overlayMessageTime > 0 && overlayMessageString != null
            && !CameraModClient.isStageCamOverlayMessage(overlayMessageString);
        boolean drawTitle = stagecam$hasTitle();

        if (!drawBoss && !drawAction && !drawTitle) return false;

        state.reset();
        var graphics = new GuiGraphicsExtractor(Minecraft.getInstance(), state, 0, 0);
        // Keep the full main GUI canvas, including oversized resource-pack glyphs.
        graphics.pose().scale((float) width / graphics.guiWidth(), (float) height / graphics.guiHeight());
        // Match vanilla HUD layering. Title and subtitle share the same vanilla timer.
        if (drawBoss) bossOverlay.extractRenderState(graphics);
        if (drawAction) stagecam$extractActionBar(graphics, delta);
        if (drawTitle) stagecam$extractTitle(graphics, delta);
        return true;
    }

    @WrapWithCondition(method = "extractTitle", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V"))
    private boolean stagecam$showTitle(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int width, int color) {
        return !CameraModClient.renderingCameraPass || CameraHudSettings.isEnabled(Layer.TITLE);
    }

    @WrapWithCondition(method = "extractTitle", at = @At(value = "INVOKE", ordinal = 1,
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;textWithBackdrop(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIII)V"))
    private boolean stagecam$showSubtitle(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int width, int color) {
        return !CameraModClient.renderingCameraPass || CameraHudSettings.isEnabled(Layer.SUBTITLE);
    }
}
