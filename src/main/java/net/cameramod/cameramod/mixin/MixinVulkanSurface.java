package net.cameramod.cameramod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vulkan.VulkanGpuSurface;
import java.nio.IntBuffer;
import net.cameramod.cameramod.SecondWindow;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanGpuSurface.class)
public class MixinVulkanSurface {
    @WrapOperation(method = "acquireNextTexture", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/vulkan/KHRSwapchain;vkAcquireNextImageKHR(Lorg/lwjgl/vulkan/VkDevice;JJJJLjava/nio/IntBuffer;)I"))
    private int stagecam$tryCapture(VkDevice device, long swapchain, long timeout, long semaphore, long fence,
                                   IntBuffer image, Operation<Integer> acquire) {
        boolean stageCam = SecondWindow.isAcquiringCameraSurface();
        int result = acquire.call(device, swapchain, stageCam ? 0L : timeout, semaphore, fence, image);
        if (stageCam && (result == VK10.VK_NOT_READY || result == VK10.VK_TIMEOUT)) {
            throw new SecondWindow.SurfaceBusy();
        }
        return result;
    }
}
