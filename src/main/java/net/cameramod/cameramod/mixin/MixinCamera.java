package net.cameramod.cameramod.mixin;

import net.cameramod.cameramod.CameraModClient;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {

    @Shadow public abstract Entity entity();
    @Shadow protected abstract void setPosition(double x, double y, double z);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Shadow private boolean detached;

    @Unique
    private float followYaw = 0f;
    @Unique
    private float followPitch = 0f;
    @Unique
    private boolean followInitialized = false;
    @Unique private long stagecam$lastCameraRevision = -1;

    @Unique
    private static final float LERP_FACTOR = 0.08f;

    @Redirect(method = "alignWithEntity", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Options;getCameraType()Lnet/minecraft/client/CameraType;"))
    private CameraType stagecam$alignFromPlayerEyes(Options options) {
        return CameraModClient.renderingCameraPass ? CameraType.FIRST_PERSON : options.getCameraType();
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void stagecam$adjustCamera(float tickDelta, CallbackInfo ci) {
        Entity focusedEntity = entity();

        if (!CameraModClient.renderingCameraPass) return;
        if (stagecam$lastCameraRevision != CameraModClient.cameraRevision()) {
            followInitialized = false;
            stagecam$lastCameraRevision = CameraModClient.cameraRevision();
        }
        detached = !CameraModClient.egoMode;
        if (CameraModClient.activeCamPoint == null) return;

        var cam = CameraModClient.activeCamPoint;

        if (CameraModClient.followMode && focusedEntity != null) {
            double camX = cam.x();
            double camY = cam.y();
            double camZ = cam.z();

            double px = focusedEntity.getX();
            double py = focusedEntity.getEyeY();
            double pz = focusedEntity.getZ();

            double dx = px - camX;
            double dy = py - camY;
            double dz = pz - camZ;

            double horizontalDist = Math.sqrt(dx * dx + dz * dz);
            float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float targetPitch = (float) Math.toDegrees(-Math.atan2(dy, horizontalDist));

            if (!followInitialized) {
                followYaw = targetYaw;
                followPitch = targetPitch;
                followInitialized = true;
            }

            // Wrap yaw difference to [-180, 180] to avoid spinning the long way around
            float yawDiff = targetYaw - followYaw;
            while (yawDiff > 180f) yawDiff -= 360f;
            while (yawDiff < -180f) yawDiff += 360f;

            float blend = (float) (1 - Math.pow(1 - LERP_FACTOR, 60 * CameraModClient.frameSeconds()));
            followYaw += yawDiff * blend;
            followPitch += (targetPitch - followPitch) * blend;

            setPosition(camX, camY, camZ);
            setRotation(followYaw, followPitch);

        } else {
            followInitialized = false;
            setPosition(cam.x(), cam.y(), cam.z());
            setRotation(cam.yaw(), cam.pitch());
        }
    }
    @Redirect(method = {"update", "createProjectionMatrixForCulling"}, at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/platform/Window;getWidth()I"))
    private int stagecam$viewportWidth(Window window) {
        return CameraModClient.renderingCameraPass ? CameraModClient.renderWidth() : window.getWidth();
    }

    @Redirect(method = {"update", "createProjectionMatrixForCulling"}, at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/platform/Window;getHeight()I"))
    private int stagecam$viewportHeight(Window window) {
        return CameraModClient.renderingCameraPass ? CameraModClient.renderHeight() : window.getHeight();
    }

    @Inject(method = "calculateFov", at = @At("HEAD"), cancellable = true)
    private void stagecam$fixedFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        if (CameraModClient.renderingCameraPass) {
            float fov = CameraModClient.cameraFov;
            cir.setReturnValue(fov >= 0 ? fov : Minecraft.getInstance().options.fov().get().floatValue());
        }
    }
}
