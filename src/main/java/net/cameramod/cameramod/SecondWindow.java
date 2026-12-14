package net.cameramod.cameramod;

import com.mojang.blaze3d.GLFWErrorCapture;
import com.mojang.blaze3d.GLFWErrorScope;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.opengl.GlBackend;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.BackendCreationException;
import com.mojang.blaze3d.systems.GpuSurface;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.SurfaceException;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;

public final class SecondWindow implements AutoCloseable {
    private static final String TITLE = "StageCam";
    private static boolean acquiringCameraSurface;

    public static boolean isAcquiringCameraSurface() {
        return acquiringCameraSurface;
    }

    public static final class SurfaceBusy extends RuntimeException {
        public SurfaceBusy() { super(null, null, false, false); }
    }
    private static final RenderPipeline SCALE_PIPELINE = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath("cameramod", "pipeline/scale_camera"))
        .withVertexShader("core/screenquad")
        .withFragmentShader(Identifier.fromNamespaceAndPath("cameramod", "core/scale_camera"))
        .withBindGroupLayout(BindGroupLayout.builder().withSampler("InSampler")
            .withUniform("CameraScale", UniformType.UNIFORM_BUFFER).build())
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .build();

    private final long handle;
    private final GpuSurface surface;
    private final GpuSurface.PresentMode presentMode;
    private GLCapabilities capabilities;
    private int readFramebuffer;
    private boolean configureSurface = true;
    private TextureTarget surfaceTarget;
    private GpuBuffer scaleUniform;
    private StageCamSettings.WindowMode mode;
    private StageCamSettings.Scaling lastScaling;
    private int lastWidth;
    private int lastHeight;
    private String label = "Camera View";
    private boolean presentedWorld;
    private boolean pendingWorld;
    private float lastAspect;

    private record Extent(int width, int height) {}
    private record Bounds(int x, int y, int width, int height) {
        boolean contains(int px, int py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    private SecondWindow(long handle, GpuSurface surface) {
        this.handle = handle;
        this.surface = surface;
        this.presentMode = surface == null ? null
            : GpuSurface.PresentMode.getSupportedVsyncMode(surface.supportedPresentModes(), false);
    }

    static SecondWindow open(Minecraft client) throws BackendCreationException {
        Window main = client.getWindow();
        boolean restoreMainFocus = main.isFocused();
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, GLFW.GLFW_TRUE);
        try {
            var settings = StageCamSettings.get();
            int width = settings.rememberWindow ? settings.windowWidth : 854;
            int height = settings.rememberWindow ? settings.windowHeight : 480;
            if (main.backend() instanceof GlBackend) {
                main.backend().setWindowHints();
                GLFWErrorCapture errors = new GLFWErrorCapture();
                try (GLFWErrorScope errorScope = new GLFWErrorScope(errors)) {
                    long handle = GLFW.glfwCreateWindow(width, height, TITLE, 0, main.handle());
                    if (handle == 0) {
                        throw new IllegalStateException("Could not create StageCam OpenGL window: " + errors.firstError());
                    }
                    return show(new SecondWindow(handle, null));
                }
            }
            long handle = Window.createGlfwWindow(width, height, TITLE, 0, main.backend());
            try {
                GpuSurface surface = RenderSystem.getDevice().createSurface(handle);
                return show(new SecondWindow(handle, surface));
            } catch (RuntimeException exception) {
                GLFW.glfwDestroyWindow(handle);
                throw exception;
            }
        } finally {
            GLFW.glfwDefaultWindowHints();
            if (restoreMainFocus) GLFW.glfwFocusWindow(main.handle());
        }
    }

    private static SecondWindow show(SecondWindow window) {
        window.applySettings();
        GLFW.glfwShowWindow(window.handle);
        return window;
    }

    void updateTitle(String label) {
        this.label = label;
        GLFW.glfwSetWindowTitle(handle, StageCamSettings.get().dynamicTitle ? TITLE + " — " + label : TITLE);
    }

    void applySettings() {
        var settings = StageCamSettings.get();
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_FLOATING, settings.floating ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        updateTitle(label);
        if (mode == settings.windowMode) return;
        boolean starting = mode == null;
        if (!starting) rememberBounds();
        mode = settings.windowMode;
        GLFW.glfwRestoreWindow(handle);
        GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED,
            mode == StageCamSettings.WindowMode.WINDOWED ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        var monitor = monitorBounds(mode == StageCamSettings.WindowMode.FULLSCREEN);
        int w = Math.min(settings.rememberWindow ? settings.windowWidth : 854, monitor.width);
        int h = Math.min(settings.rememberWindow ? settings.windowHeight : 480, monitor.height);
        int x = settings.rememberWindow && settings.windowX != Integer.MIN_VALUE
            ? Math.clamp(settings.windowX, monitor.x, monitor.x + monitor.width - w) : monitor.x + (monitor.width - w) / 2;
        int y = settings.rememberWindow && settings.windowY != Integer.MIN_VALUE
            ? Math.clamp(settings.windowY, monitor.y, monitor.y + monitor.height - h) : monitor.y + (monitor.height - h) / 2;
        if (mode == StageCamSettings.WindowMode.FULLSCREEN) {
            w = monitor.width;
            h = monitor.height;
            x = monitor.x;
            y = monitor.y;
        }
        GLFW.glfwSetWindowPos(handle, x, y);
        GLFW.glfwSetWindowSize(handle, w, h);
        if (mode != StageCamSettings.WindowMode.FULLSCREEN && settings.rememberWindow && settings.maximized) {
            GLFW.glfwMaximizeWindow(handle);
        }
        lastWidth = 0;
    }

    private static Bounds monitorBounds(boolean fullscreen) {
        var settings = StageCamSettings.get();
        long monitor = GLFW.glfwGetPrimaryMonitor();
        var monitors = GLFW.glfwGetMonitors();
        if (settings.rememberWindow && monitors != null) {
            for (int i = 0; i < monitors.remaining(); i++) {
                long candidate = monitors.get(i);
                if (readMonitor(candidate, false).contains(settings.windowX, settings.windowY)) {
                    monitor = candidate;
                    break;
                }
            }
        }
        return monitor == 0 ? new Bounds(0, 0, 854, 480) : readMonitor(monitor, fullscreen);
    }

    private static Bounds readMonitor(long monitor, boolean fullscreen) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var x = stack.mallocInt(1);
            var y = stack.mallocInt(1);
            var w = stack.mallocInt(1);
            var h = stack.mallocInt(1);
            GLFW.glfwGetMonitorWorkarea(monitor, x, y, w, h);
            var video = fullscreen ? GLFW.glfwGetVideoMode(monitor) : null;
            if (video != null) GLFW.glfwGetMonitorPos(monitor, x, y);
            return new Bounds(x.get(0), y.get(0), video == null ? w.get(0) : video.width(),
                video == null ? h.get(0) : video.height());
        }
    }

    void rememberBounds() {
        var settings = StageCamSettings.get();
        if (!settings.rememberWindow || mode == StageCamSettings.WindowMode.FULLSCREEN
            || GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE) return;
        settings.maximized = GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_TRUE;
        if (settings.maximized) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var x = stack.mallocInt(1);
            var y = stack.mallocInt(1);
            var w = stack.mallocInt(1);
            var h = stack.mallocInt(1);
            GLFW.glfwGetWindowPos(handle, x, y);
            GLFW.glfwGetWindowSize(handle, w, h);
            settings.windowX = x.get(0);
            settings.windowY = y.get(0);
            settings.windowWidth = Math.max(160, w.get(0));
            settings.windowHeight = Math.max(90, h.get(0));
        }
    }

    public boolean isOpen() {
        return !GLFW.glfwWindowShouldClose(handle);
    }

    boolean canCapture() {
        return GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_ICONIFIED) != GLFW.GLFW_TRUE;
    }

    boolean needsFrame() {
        var size = extent();
        return lastWidth != size.width || lastHeight != size.height || lastScaling != StageCamSettings.get().scaling;
    }

    boolean hasPresented() {
        return presentedWorld;
    }

    void invalidatePresentation() {
        presentedWorld = false;
    }

    private Extent extent() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var width = stack.mallocInt(1);
            var height = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(handle, width, height);
            return new Extent(width.get(0), height.get(0));
        }
    }

    public void capture(GpuTextureView texture, boolean worldFrame) {
        var size = extent();
        int w = size.width;
        int h = size.height;
        if (w <= 0 || h <= 0) return;
        var scaling = StageCamSettings.get().scaling;
        if (surface != null) {
            if (!captureSurface(texture, w, h, scaling)) {
                lastWidth = 0;
                return;
            }
            pendingWorld = worldFrame;
        } else if (texture.texture() instanceof GlTexture color) {
            captureOpenGl(color, texture.getWidth(0), texture.getHeight(0), w, h, scaling);
            presentedWorld = worldFrame;
        }
        lastWidth = w;
        lastHeight = h;
        lastScaling = scaling;
    }

    private boolean captureSurface(GpuTextureView texture, int width, int height, StageCamSettings.Scaling scaling) {
        try {
            var current = surface.currentConfiguration().orElse(null);
            if (configureSurface || current == null || current.width() != width || current.height() != height
                || surface.isSuboptimal()) {
                surface.configure(new GpuSurface.Configuration(width, height, presentMode));
                configureSurface = false;
            }
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            if (texture.getWidth(0) != width || texture.getHeight(0) != height) {
                // Vulkan's surface blit only copies the common extent. Scale
                // into a swapchain-sized texture so no stale pixels are exposed.
                if (surfaceTarget == null) {
                    surfaceTarget = new TextureTarget("StageCam surface", width, height, false, GpuFormat.RGBA8_UNORM);
                } else if (surfaceTarget.width != width || surfaceTarget.height != height) {
                    surfaceTarget.resize(width, height);
                }
                var output = surfaceTarget.getColorTextureView();
                if (scaleUniform == null) {
                    scaleUniform = RenderSystem.getDevice().createBuffer(() -> "StageCam scale",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
                }
                float aspect = ((float) width * texture.getHeight(0)) / ((float) height * texture.getWidth(0));
                if (lastWidth != width || lastHeight != height || lastScaling != scaling || aspect != lastAspect) {
                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        var data = stack.malloc(16);
                        float sx = switch (scaling) {
                            case FIT -> Math.max(1, aspect);
                            case FILL -> Math.min(1, aspect);
                            case STRETCH -> 1;
                        };
                        float sy = switch (scaling) {
                            case FIT -> Math.max(1, 1 / aspect);
                            case FILL -> Math.min(1, 1 / aspect);
                            case STRETCH -> 1;
                        };
                        data.putFloat(sx).putFloat(sy).putFloat(0).putFloat(0).flip();
                        encoder.writeToBuffer(scaleUniform.slice(), data);
                    }
                    lastAspect = aspect;
                }
                try (var pass = encoder.createRenderPass(() -> "Scale StageCam frame", output, Optional.empty())) {
                    pass.setPipeline(SCALE_PIPELINE);
                    pass.setUniform("CameraScale", scaleUniform);
                    pass.bindTexture("InSampler", texture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                    pass.draw(3, 1, 0, 0);
                }
                texture = output;
            }
            acquiringCameraSurface = true;
            try {
                surface.acquireNextTexture();
            } finally {
                acquiringCameraSurface = false;
            }
            surface.blitFromTexture(encoder, texture);
            return true;
        } catch (SurfaceBusy exception) {
            return false;
        } catch (SurfaceException exception) {
            configureSurface = true;
            CameraMod.LOGGER.debug("StageCam surface is temporarily unavailable", exception);
            return false;
        }
    }

    public void present() {
        if (surface != null && surface.isAcquired()) {
            surface.present();
            presentedWorld = pendingWorld;
        }
    }

    private void captureOpenGl(GlTexture texture, int sourceWidth, int sourceHeight, int width, int height, StageCamSettings.Scaling scaling) {
        long producerFence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        GL32.glFlush();
        long mainContext = GLFW.glfwGetCurrentContext();
        GLCapabilities mainCapabilities = GL.getCapabilities();
        long consumerFence = 0;
        try {
            makeCurrent();
            GL32.glWaitSync(producerFence, 0, GL32.GL_TIMEOUT_IGNORED);
            if (readFramebuffer == 0) {
                readFramebuffer = GL32.glGenFramebuffers();
            }
            GL32.glBindFramebuffer(GL32.GL_READ_FRAMEBUFFER, readFramebuffer);
            GL32.glFramebufferTexture2D(GL32.GL_READ_FRAMEBUFFER, GL32.GL_COLOR_ATTACHMENT0,
                GL32.GL_TEXTURE_2D, texture.glId(), 0);
            if (GL32.glCheckFramebufferStatus(GL32.GL_READ_FRAMEBUFFER) != GL32.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("StageCam source framebuffer is incomplete");
            }

            double sx = (double) width / sourceWidth;
            double sy = (double) height / sourceHeight;
            double scale = scaling == StageCamSettings.Scaling.FILL ? Math.max(sx, sy) : Math.min(sx, sy);
            int w = scaling == StageCamSettings.Scaling.STRETCH ? width : Math.max(1, (int) (sourceWidth * scale));
            int h = scaling == StageCamSettings.Scaling.STRETCH ? height : Math.max(1, (int) (sourceHeight * scale));
            int x = (width - w) / 2;
            int y = (height - h) / 2;
            GL32.glClearColor(0, 0, 0, 1);
            GL32.glClear(GL32.GL_COLOR_BUFFER_BIT);
            GL32.glBlitFramebuffer(0, 0, sourceWidth, sourceHeight, x, y, x + w, y + h,
                GL32.GL_COLOR_BUFFER_BIT, GL32.GL_LINEAR);
            GL32.glFramebufferTexture2D(GL32.GL_READ_FRAMEBUFFER, GL32.GL_COLOR_ATTACHMENT0,
                GL32.GL_TEXTURE_2D, 0, 0);
            consumerFence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            GL32.glFlush();
            GLFW.glfwSwapBuffers(handle);
        } finally {
            GLFW.glfwMakeContextCurrent(mainContext);
            GL.setCapabilities(mainCapabilities);
            if (consumerFence != 0) {
                GL32.glWaitSync(consumerFence, 0, GL32.GL_TIMEOUT_IGNORED);
                GL32.glDeleteSync(consumerFence);
            }
            GL32.glDeleteSync(producerFence);
        }
    }

    private void makeCurrent() {
        GLFW.glfwMakeContextCurrent(handle);
        if (capabilities == null) {
            capabilities = GL.createCapabilities();
            GLFW.glfwSwapInterval(0);
        } else {
            GL.setCapabilities(capabilities);
        }
    }

    @Override
    public void close() {
        rememberBounds();
        StageCamSettings.save();
        if (surface != null) {
            surface.close();
            if (surfaceTarget != null) surfaceTarget.destroyBuffers();
            if (scaleUniform != null) scaleUniform.close();
        } else if (readFramebuffer != 0) {
            long mainContext = GLFW.glfwGetCurrentContext();
            GLCapabilities mainCapabilities = GL.getCapabilities();
            try {
                makeCurrent();
                GL32.glDeleteFramebuffers(readFramebuffer);
            } finally {
                GLFW.glfwMakeContextCurrent(mainContext);
                GL.setCapabilities(mainCapabilities);
            }
        }
        GLFW.glfwDestroyWindow(handle);
    }
}
