package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraModClient;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCameraFollowMode {

    @Shadow public abstract Entity entity();
    @Shadow protected abstract void setPosition(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Unique
    private double smoothX = 0, smoothY = 0, smoothZ = 0;
    @Unique
    private boolean initialized = false;
    @Unique
    private float wackleTime = 0;
    @Unique private long stagecam$lastHandheldRevision = -1;

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void stagecam$adjustCamera(float tickDelta, CallbackInfo ci) {
        Entity focusedEntity = entity();
        if (!CameraModClient.renderingCameraPass) return;
        if (CameraModClient.activeCamPoint != null) return;
        if (focusedEntity == null) return;
        if (CameraModClient.egoMode) return;

        if (CameraModClient.handcamMode) {
            float yaw   = focusedEntity.getViewYRot(tickDelta);
            float pitch = focusedEntity.getViewXRot(tickDelta);
            double eyeY = focusedEntity.getEyeY();

            if (stagecam$lastHandheldRevision != CameraModClient.cameraRevision()) {
                initialized = false;
                wackleTime = 0;
                stagecam$lastHandheldRevision = CameraModClient.cameraRevision();
            }
            double seconds = CameraModClient.frameSeconds();
            wackleTime += (float) (seconds * 1.8);

            // Calculate the player's line of sight as a 3D vector (yaw + pitch)
            double yawRad   = Math.toRadians(yaw);
            double pitchRad = Math.toRadians(pitch);

            // Forward vector in the direction of view
            double forwardX = -Math.sin(yawRad) * Math.cos(pitchRad);
            double forwardY = -Math.sin(pitchRad);
            double forwardZ =  Math.cos(yawRad) * Math.cos(pitchRad);

            // Target position: 2 blocks in front of the player in the direction of view
            double targetX = focusedEntity.getX() + forwardX * 2.0;
            double targetY = eyeY + forwardY * 2.0;
            double targetZ = focusedEntity.getZ() + forwardZ * 2.0;

            if (!initialized) {
                smoothX = targetX;
                smoothY = targetY;
                smoothZ = targetZ;
                initialized = true;
            }

            // Smooth lerp
            double smoothFactor = 1 - Math.pow(0.85, 60 * seconds);
            smoothX += (targetX - smoothX) * smoothFactor;
            smoothY += (targetY - smoothY) * smoothFactor;
            smoothZ += (targetZ - smoothZ) * smoothFactor;

            // Very slight wobble
            float wackleYaw   = (float) Math.sin(wackleTime * 0.9f) * 0.15f;
            float wacklePitch = (float) Math.sin(wackleTime * 1.1f) * 0.1f;

            // The camera faces away from the player (opposite direction)
            setPosition(smoothX, smoothY, smoothZ);
            setRotation(yaw + 180f + wackleYaw, -pitch + wacklePitch);
        } else {
            initialized = false;
        }
    }
}
