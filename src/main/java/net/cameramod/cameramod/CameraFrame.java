package net.cameramod.cameramod;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.cameramod.cameramod.mixin.LevelOutlineAccessor;
import org.joml.Vector4f;

final class CameraFrame implements AutoCloseable {
    private static final Vector4f BLACK = new Vector4f(0, 0, 0, 1);
    private Camera camera;
    private TextureTarget world;
    private TextureTarget outline;
    private TextureTarget composite;
    private TextureTarget blank;
    private final CameraFramePacer pacer = new CameraFramePacer();
    private long lastFrameStart;
    private double frameSeconds = 1.0 / 60;
    private boolean worldReady;
    private boolean showingHud;
    private boolean showingWorld;
    private long sampleStart;
    private int count;
    private long prepNanos;
    private long renderNanos;
    private String statistics = "No camera frames sampled";

    static int width() {
        return Math.min(StageCamSettings.get().renderWidth(), RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
    }

    static int height() {
        return Math.min(StageCamSettings.get().renderHeight(), RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
    }

    void requestFrame() {
        pacer.invalidate();
    }

    double frameSeconds() { return frameSeconds; }

    void invalidate() {
        worldReady = false;
        lastFrameStart = 0;
        requestFrame();
    }

    String statistics() {
        return statistics;
    }

    void render(Minecraft client, SecondWindow window, boolean canRender, boolean sodium) {
        if (!window.canCapture()) return;
        var hud = (CameraHud) client.gui.hud;
        var renderer = client.gameRenderer;
        var delta = client.getDeltaTracker();
        long now = System.nanoTime();
        int fps = StageCamSettings.get().fps;
        int width = canRender ? width() : 0;
        int height = canRender ? height() : 0;
        boolean fresh = canRender && pacer.take(now, fps,
            !worldReady || world.width != width || world.height != height);
        if (fresh) renderWorld(client, width, height, sodium);

        boolean live = canRender && worldReady;
        if (!live) {
            if (blank == null) {
                blank = new TextureTarget("StageCam idle", 1, 1, false, GpuFormat.RGBA8_UNORM);
                RenderSystem.getDevice().createCommandEncoder().clearColorTexture(blank.getColorTexture(), BLACK);
            }
            if (showingWorld || window.needsFrame()) window.capture(blank.getColorTextureView(), false);
            showingWorld = false;
            showingHud = false;
            return;
        }

        var state = renderer.gameRenderState();
        boolean hadHud = showingHud;
        GpuTextureView output = world.getColorTextureView();
        // Draw separately so held camera frames still get the current vanilla HUD timing.
        CameraModClient.renderingCameraPass = true;
        try {
            showingHud = hud.stagecam$extract(state.guiRenderState, delta, width, height);
            if (showingHud) {
                composite = target(composite, "StageCam HUD", width, height, true);
                var encoder = RenderSystem.getDevice().createCommandEncoder();
                encoder.copyTextureToTexture(output.texture(), composite.getColorTexture(), 0, 0, 0, 0, 0, width, height);
                encoder.clearDepthTexture(composite.getDepthTexture(), 0.0);
                var access = (CameraRenderAccess) renderer;
                var original = renderer.mainRenderTarget();
                var viewport = state.windowRenderState;
                int oldWidth = viewport.width;
                int oldHeight = viewport.height;
                int oldScale = viewport.guiScale;
                try {
                    access.stagecam$setTarget(composite);
                    viewport.width = width;
                    viewport.height = height;
                    viewport.guiScale = 1;
                    access.stagecam$drawHud();
                } finally {
                    access.stagecam$setTarget(original);
                    viewport.width = oldWidth;
                    viewport.height = oldHeight;
                    viewport.guiScale = oldScale;
                }
                output = composite.getColorTextureView();
            }
        } finally {
            CameraModClient.renderingCameraPass = false;
        }

        if (fresh || showingHud || hadHud || !showingWorld || window.needsFrame()) {
            window.capture(output, true);
        }
        showingWorld = true;
    }

    Camera microphoneCamera() {
        return worldReady ? camera : null;
    }

    void tickCamera(Minecraft client) {
        if (!CameraModClient.isCameraActive() || client.level == null) return;
        if (camera == null) camera = new Camera();
        camera.setLevel(client.level);
        camera.setEntity(client.gameRenderer.mainCamera().entity());
        camera.tick();
    }

    private void renderWorld(Minecraft client, int width, int height, boolean sodium) {
        var renderer = client.gameRenderer;
        var access = (CameraRenderAccess) renderer;
        var outlineAccess = (LevelOutlineAccessor) client.levelRenderer;
        var main = renderer.mainRenderTarget();
        var playerCamera = renderer.mainCamera();
        if (camera == null) tickCamera(client);
        var mainOutline = outlineAccess.stagecam$getOutline();
        var delta = client.getDeltaTracker();
        CameraTerrain terrain = (CameraTerrain) client.levelRenderer;
        world = target(world, "StageCam world", width, height, true);
        outline = target(outline, "StageCam entity outline", width, height, true);
        long start = System.nanoTime();
        frameSeconds = lastFrameStart == 0 ? 1.0 / 60 : Math.min((start - lastFrameStart) / 1_000_000_000.0, 0.2);
        lastFrameStart = start;
        long prepared;
        CameraModClient.renderingCameraPass = true;
        try (var gizmos = client.levelRenderer.collectPerFrameRenderThreadGizmos()) {
            access.stagecam$setCamera(camera);
            access.stagecam$setTarget(world);
            outlineAccess.stagecam$setOutline(outline);
            renderer.update(delta);
            if (!sodium) terrain.stagecam$useCameraFrustum(renderer.mainCamera());
            renderer.extract(delta, true);
            prepared = System.nanoTime();
            renderer.render(delta, true);
            worldReady = true;
        } finally {
            access.stagecam$setCamera(playerCamera);
            access.stagecam$setTarget(main);
            outlineAccess.stagecam$setOutline(mainOutline);
            terrain.stagecam$restorePlayerFrustum();
            CameraModClient.renderingCameraPass = false;
        }
        long end = System.nanoTime();
        if (sampleStart == 0 || end - sampleStart > 3_000_000_000L) {
            sampleStart = start;
            count = 0;
            prepNanos = 0;
            renderNanos = 0;
        }
        count++;
        prepNanos += prepared - start;
        renderNanos += end - prepared;
        if (end - sampleStart >= 1_000_000_000L) {
            statistics = String.format(java.util.Locale.ROOT,
                "%.1f passes/s (%dx%d) · prepare %.2f ms · submit %.2f ms CPU",
                count * 1_000_000_000.0 / (end - sampleStart), width, height,
                prepNanos / (count * 1_000_000.0), renderNanos / (count * 1_000_000.0));
            sampleStart = end;
            count = 0;
            prepNanos = 0;
            renderNanos = 0;
        }
    }

    private static TextureTarget target(TextureTarget current, String name, int width, int height, boolean depth) {
        if (current == null) return new TextureTarget(name, width, height, depth, GpuFormat.RGBA8_UNORM);
        if (current.width != width || current.height != height) current.resize(width, height);
        return current;
    }

    @Override
    public void close() {
        if (world != null) world.destroyBuffers();
        if (outline != null) outline.destroyBuffers();
        if (composite != null) composite.destroyBuffers();
        if (blank != null) blank.destroyBuffers();
        world = outline = composite = blank = null;
        camera = null;
        worldReady = showingWorld = showingHud = false;
        requestFrame();
    }
}
