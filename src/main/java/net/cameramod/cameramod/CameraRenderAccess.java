package net.cameramod.cameramod;

import com.mojang.blaze3d.pipeline.RenderTarget;

public interface CameraRenderAccess {
    void stagecam$setTarget(RenderTarget target);
    void stagecam$drawHud();
}
