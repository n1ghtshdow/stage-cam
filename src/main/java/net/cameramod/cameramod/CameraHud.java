package net.cameramod.cameramod;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

public interface CameraHud {
    boolean stagecam$hasTitle();
    boolean stagecam$extract(GuiRenderState state, DeltaTracker delta, int width, int height);
}
