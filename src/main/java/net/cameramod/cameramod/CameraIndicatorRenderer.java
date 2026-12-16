package net.cameramod.cameramod;

import net.cameramod.cameramod.audio.StageCamMicrophone;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

public class CameraIndicatorRenderer {

    public static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.SUBTITLES,
            Identifier.fromNamespaceAndPath("cameramod", "indicator"), CameraIndicatorRenderer::extract);
    }

    private static void extract(GuiGraphicsExtractor context, DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || CameraModClient.renderingCameraPass) return;
        String voice = StageCamMicrophone.voiceIndicator();
        if (voice != null) context.text(client.font, voice, 8, 8, 0xFFFFB866);
        if (!StageCamSettings.get().indicator) return;

        boolean active = CameraModClient.activeCamPoint != null
            || CameraModClient.handcamMode
            || CameraModClient.egoMode;

        if (!active) return;

        // Build display text and color
        String camText;
        int color;

        if (CameraModClient.activeCamPoint != null) {
            String name = CameraModClient.activeCamName != null && !CameraModClient.activeCamName.isEmpty()
                ? CameraModClient.activeCamName
                : "Camera " + CameraModClient.activeCamSlot;
            camText = "S" + CameraModClient.activeSet + " · " + name;
            color = 0x4A9EFF; // blue
        } else if (CameraModClient.handcamMode) {
            camText = "Handheld";
            color = 0x50C878; // green
        } else {
            camText = "Ego";
            color = 0xFF6B6B; // red
        }

        // Append follow mode indicator
        if (CameraModClient.followMode) {
            camText += " ⟳";
        }

        // Append zoom indicator if not default
        if (CameraModClient.cameraFov >= 0) {
            int fovInt = Math.round(CameraModClient.cameraFov);
            camText += " " + fovInt + "°";
        }

        int screenW = context.guiWidth();
        int textW = client.font.width(camText);

        // Background box
        context.fill(
            screenW - textW - 14, 5,
            screenW - 6, 23,
            0x88000000
        );

        // Text
        context.text(
            client.font,
            camText,
            screenW - textW - 10,
            8,
            color | 0xFF000000
        );
    }
}
