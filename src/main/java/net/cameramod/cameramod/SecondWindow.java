package net.cameramod.cameramod;

import com.mojang.blaze3d.GLFWErrorCapture;
import com.mojang.blaze3d.GLFWErrorScope;
import com.mojang.blaze3d.GpuFormat;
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
import net.minecraft.client.renderer.RenderPipelines;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;

public final class SecondWindow implements AutoCloseable {
    private static final int INITIAL_WIDTH = 854;
    private static final int INITIAL_HEIGHT = 480;

    private final long handle;
    private final GpuSurface surface;
    private final GpuSurface.PresentMode presentMode;
    private GLCapabilities capabilities;
    private int readFramebuffer;
    private boolean configureSurface = true;
    private TextureTarget surfaceTarget;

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
            String title = "StageCam — Camera View";
            if (main.backend() instanceof GlBackend) {
                main.backend().setWindowHints();
                GLFWErrorCapture errors = new GLFWErrorCapture();
                try (GLFWErrorScope errorScope = new GLFWErrorScope(errors)) {
                    long handle = GLFW.glfwCreateWindow(INITIAL_WIDTH, INITIAL_HEIGHT, title, 0, main.handle());
                    if (handle == 0) {
                        throw new IllegalStateException("Could not create StageCam OpenGL window: " + errors.firstError());
                    }
                    GLFW.glfwShowWindow(handle);
                    return new SecondWindow(handle, null);
                }
            }
            long handle = Window.createGlfwWindow(INITIAL_WIDTH, INITIAL_HEIGHT, title, 0, main.backend());
            try {
                GpuSurface surface = RenderSystem.getDevice().createSurface(handle);
                GLFW.glfwShowWindow(handle);
                return new SecondWindow(handle, surface);
            } catch (RuntimeException exception) {
                GLFW.glfwDestroyWindow(handle);
                throw exception;
            }
        } finally {
            GLFW.glfwDefaultWindowHints();
            if (restoreMainFocus) GLFW.glfwFocusWindow(main.handle());
        }
    }

    void updateTitle(String label) {
        GLFW.glfwSetWindowTitle(handle, "StageCam — " + label);
    }

    public boolean isOpen() {
        return !GLFW.glfwWindowShouldClose(handle);
    }

    public void capture(GpuTextureView texture) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var width = stack.mallocInt(1);
            var height = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(handle, width, height);
            int w = width.get(0);
            int h = height.get(0);
            if (w <= 0 || h <= 0) return;

            if (surface != null) {
                captureSurface(texture, w, h);
            } else if (texture.texture() instanceof GlTexture color) {
                captureOpenGl(color, texture.getWidth(0), texture.getHeight(0), w, h);
            }
        }
    }

    private void captureSurface(GpuTextureView texture, int width, int height) {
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
                try (var pass = encoder.createRenderPass(() -> "Scale StageCam frame", output, Optional.empty())) {
                    pass.setPipeline(RenderPipelines.TRACY_BLIT);
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.bindTexture("InSampler", texture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                    pass.draw(3, 1, 0, 0);
                }
                texture = output;
            }
            surface.acquireNextTexture();
            surface.blitFromTexture(encoder, texture);
        } catch (SurfaceException exception) {
            configureSurface = true;
            CameraMod.LOGGER.debug("StageCam surface is temporarily unavailable", exception);
        }
    }

    public void present() {
        if (surface != null && surface.isAcquired()) {
            surface.present();
        }
    }

    private void captureOpenGl(GlTexture texture, int sourceWidth, int sourceHeight, int width, int height) {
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

            double scale = Math.min((double) width / sourceWidth, (double) height / sourceHeight);
            int w = Math.max(1, (int) (sourceWidth * scale));
            int h = Math.max(1, (int) (sourceHeight * scale));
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
        if (surface != null) {
            surface.close();
            if (surfaceTarget != null) surfaceTarget.destroyBuffers();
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
