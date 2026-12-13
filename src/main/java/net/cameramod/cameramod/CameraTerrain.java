package net.cameramod.cameramod;

import net.minecraft.client.Camera;

public interface CameraTerrain {
    void stagecam$useCameraFrustum(Camera camera);
    void stagecam$restorePlayerFrustum();
}
