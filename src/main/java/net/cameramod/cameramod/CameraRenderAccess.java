package net.cameramod.cameramod;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;

public interface CameraRenderAccess {
    void stagecam$setTarget(RenderTarget target);
    void stagecam$drawHud();
    void stagecam$setCamera(Camera camera);
}
