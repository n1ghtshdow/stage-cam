package net.cameramod.cameramod.mixin;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.cameramod.cameramod.CameraModClient;
import net.cameramod.cameramod.CameraTerrain;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class MixinWorldRenderer implements CameraTerrain {
    @Shadow private ViewArea viewArea;
    @Shadow @Final @Mutable private ObjectArrayList<RenderSection> visibleSections;
    @Unique private final ObjectArrayList<RenderSection> stagecam$visible = new ObjectArrayList<>();
    @Unique private ObjectArrayList<RenderSection> stagecam$playerVisible;

    @Override
    public void stagecam$useCameraFrustum(Camera camera) {
        if (viewArea == null) return;
        Frustum frustum = camera.getCullFrustum();
        for (RenderSection section : ((ViewAreaAccessor) viewArea).stagecam$sections()) {
            if (frustum.isVisible(section.getBoundingBox())) stagecam$visible.add(section);
        }
        stagecam$playerVisible = visibleSections;
        visibleSections = stagecam$visible;
    }

    @Override
    public void stagecam$restorePlayerFrustum() {
        if (stagecam$playerVisible != null) {
            visibleSections = stagecam$playerVisible;
            stagecam$playerVisible = null;
        }
        stagecam$visible.clear();
    }

    @Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
    private void stagecam$keepPlayerViewArea(CameraRenderState camera, CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }

    @Inject(method = "scheduleTranslucentSectionResort", at = @At("HEAD"), cancellable = true)
    private void stagecam$keepPlayerTransparencyOrder(Vec3 cameraPos, CallbackInfo ci) {
        if (CameraModClient.renderingCameraPass) ci.cancel();
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILnet/minecraft/client/renderer/state/level/ChunkLoadingRenderState;)V"))
    private void stagecam$updateMainOcclusionGraph(SectionOcclusionGraph graph, CameraRenderState camera, int fov, ChunkLoadingRenderState chunks) {
        if (!CameraModClient.renderingCameraPass) graph.update(camera, fov, chunks);
    }
}
