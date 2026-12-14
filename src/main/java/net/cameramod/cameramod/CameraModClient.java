package net.cameramod.cameramod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import org.joml.Vector4f;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class CameraModClient implements ClientModInitializer {

    private static final KeyMapping[] camKeys = new KeyMapping[10];

    public static CameraPoint activeCamPoint = null;
    public static int activeCamSlot = 0;
    public static String activeCamName = "";
    public static SecondWindow secondWindow = null;

    public static boolean renderingCameraPass = false;

    public static KeyMapping handcamKey;
    public static KeyMapping followKey;
    public static KeyMapping zoomInKey;
    public static KeyMapping zoomOutKey;
    public static KeyMapping setNextKey;
    public static KeyMapping setPrevKey;

    public static boolean handcamMode = false;
    public static boolean egoMode = false;
    public static boolean followMode = false;

    public static float cameraFov = -1f;
    private static final float FOV_MIN = 10f;
    private static final float FOV_MAX = 110f;
    private static final float FOV_STEP = 2f;

    public static int activeSet = 1;

    private static boolean irisWarningShown;
    private static boolean irisInstalled;
    private static boolean sodiumInstalled;
    private static ClientLevel windowLevel;
    private static ClientLevel lastRenderLevel;
    private static boolean windowFailed;
    private static final Vector4f BLACK = new Vector4f(0, 0, 0, 1);
    private static Component stageCamMessage;

    public static boolean isCameraActive() {
        return activeCamPoint != null || handcamMode || egoMode;
    }

    // Play a subtle click sound when switching cameras
    private static void playClickSound(Minecraft client) {
        if (client.player != null) {
            client.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.4f, 1.2f);
        }
    }

    // Update the second window title
    private static void updateWindowTitle(String label) {
        if (secondWindow != null) {
            secondWindow.updateTitle(label);
        }
    }

    public static void deactivateCamera(Minecraft client) {
        activeCamPoint = null;
        activeCamSlot = 0;
        activeCamName = "";
        handcamMode = false;
        egoMode = false;
        followMode = false;
        renderingCameraPass = false;
        cameraFov = -1f;
        updateWindowTitle("Camera View");
    }

    static boolean selectCamera(Minecraft client, int slot, int set) {
        if (client.player == null) return false;
        CameraPoint camera = CameraMod.getCamerasForSet(client.player.getUUID(), set).get(slot);
        if (camera == null) return false;

        activeSet = set;
        openWindow(client);
        activeCamPoint = camera;
        activeCamSlot = slot;
        activeCamName = camera.name() == null ? "" : camera.name();
        handcamMode = false;
        egoMode = false;
        followMode = false;
        cameraFov = -1f;
        updateWindowTitle("S" + set + " · " + camera.displayName(slot));
        playClickSound(client);
        return true;
    }

    @Override
    public void onInitializeClient() {
        CameraMod.registerCommands();
        CameraHudSettings.load();
        irisInstalled = FabricLoader.getInstance().isModLoaded("iris");
        sodiumInstalled = FabricLoader.getInstance().isModLoaded("sodium");
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> closeWindow());
        CameraIndicatorRenderer.register();

        KeyMapping.Category category = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("cameramod", "controls"));
        String[] keyNames = {"0","1","2","3","4","5","6","7","8","9"};
        int[] glfwKeys = {
            GLFW.GLFW_KEY_KP_0,
            GLFW.GLFW_KEY_KP_1, GLFW.GLFW_KEY_KP_2, GLFW.GLFW_KEY_KP_3,
            GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_5, GLFW.GLFW_KEY_KP_6,
            GLFW.GLFW_KEY_KP_7, GLFW.GLFW_KEY_KP_8, GLFW.GLFW_KEY_KP_9
        };
        for (int i = 0; i <= 9; i++) {
            camKeys[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.cameramod.cam" + keyNames[i],
                InputConstants.Type.KEYSYM, glfwKeys[i], category
            ));
        }

        handcamKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.handcam",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_DECIMAL, category
        ));

        followKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.follow",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_DIVIDE, category
        ));

        zoomInKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.zoomin",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_ADD, category
        ));
        zoomOutKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.zoomout",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_KP_SUBTRACT, category
        ));

        setNextKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.setnext",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_UP, category
        ));
        setPrevKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.setprev",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_DOWN, category
        ));

        KeyMapping hudSettingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.cameramod.hud_settings", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8, category
        ));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (hudSettingsKey.consumeClick() && client.gui.screen() == null) {
                client.gui.setScreen(new CameraHudScreen());
            }
        });

        // Iris warning
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            if (!irisWarningShown && irisInstalled) {
                client.player.sendSystemMessage(
                    Component.literal("§e[StageCam] §fTurn off Iris shader packs to use the StageCam camera feed.")
                );
                irisWarningShown = true;
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;

            // Numpad 0 = turn everything off
            if (camKeys[0].consumeClick()) {
                deactivateCamera(client);
                playClickSound(client);
            }

            // Numpad 1-9 = fixed camera
            for (int i = 1; i <= 9; i++) {
                if (camKeys[i].consumeClick()) {
                    if (!selectCamera(client, i, activeSet)) {
                        sendStageCamOverlayMessage(client,
                            Component.literal("§cNo camera in slot " + i + " (Set " + activeSet + ")")
                        );
                    }
                }
            }

            // Numpad , = Toggle Handheld -> Ego -> Off
            if (handcamKey.consumeClick()) {
                if (!handcamMode && !egoMode) {
                    openWindow(client);
                    handcamMode = true;
                    egoMode = false;
                    followMode = false;
                    activeCamPoint = null;
                    activeCamSlot = 0;
                    activeCamName = "";
                    cameraFov = -1f;
                    playClickSound(client);
                    updateWindowTitle("Handheld");
                } else if (handcamMode) {
                    handcamMode = false;
                    egoMode = true;
                    followMode = false;
                    activeCamPoint = null;
                    cameraFov = -1f;
                    playClickSound(client);
                    updateWindowTitle("Ego");
                } else {
                    deactivateCamera(client);
                    playClickSound(client);
                }
            }

            // Numpad / = Toggle Follow Mode
            if (followKey.consumeClick() && activeCamPoint != null) {
                followMode = !followMode;
                playClickSound(client);
                sendStageCamOverlayMessage(client,
                    Component.literal("§e[StageCam] §fFollow mode: " + (followMode ? "§aON" : "§cOFF"))
                );
            }

            // Numpad + / - = Zoom
            if (zoomInKey.consumeClick() && isCameraActive()) {
                float base = cameraFov < 0 ? client.options.fov().get() : cameraFov;
                cameraFov = Math.max(FOV_MIN, base - FOV_STEP);
            }
            if (zoomOutKey.consumeClick() && isCameraActive()) {
                float base = cameraFov < 0 ? client.options.fov().get() : cameraFov;
                cameraFov = Math.min(FOV_MAX, base + FOV_STEP);
            }

            // Page Up / Page Down = switch camera sets
            if (setNextKey.consumeClick()) {
                activeSet++;
                activeCamPoint = null;
                activeCamSlot = 0;
                activeCamName = "";
                followMode = false;
                cameraFov = -1f;
                playClickSound(client);
                updateWindowTitle("Set " + activeSet);
                sendStageCamOverlayMessage(client,
                    Component.literal("§e[StageCam] §fCamera Set: §a" + activeSet)
                );
            }
            if (setPrevKey.consumeClick()) {
                if (activeSet > 1) {
                    activeSet--;
                    activeCamPoint = null;
                    activeCamSlot = 0;
                    activeCamName = "";
                    followMode = false;
                    cameraFov = -1f;
                    playClickSound(client);
                    updateWindowTitle("Set " + activeSet);
                    sendStageCamOverlayMessage(client,
                        Component.literal("§e[StageCam] §fCamera Set: §a" + activeSet)
                    );
                }
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != windowLevel) {
                closeWindow();
                deactivateCamera(client);
                windowLevel = client.level;
                windowFailed = false;
                if (windowLevel != null) openWindow(client);
            }
            if (secondWindow != null && !secondWindow.isOpen()) {
                closeWindow();
                deactivateCamera(client);
            }
        });
    }

    private static void openWindow(Minecraft client) {
        if (secondWindow != null || client.level == null || windowFailed) return;
        try {
            secondWindow = SecondWindow.open(client);
            CameraMod.LOGGER.info("StageCam second window created");
        } catch (Exception exception) {
            windowFailed = true;
            CameraMod.LOGGER.error("Could not open the StageCam window", exception);
        }
    }

    private static void closeWindow() {
        if (secondWindow != null) {
            secondWindow.close();
            secondWindow = null;
        }
    }

    public static void renderCamera(Minecraft client, boolean advanceGameTime) {
        boolean existingLevel = client.level == lastRenderLevel;
        lastRenderLevel = client.level;
        if (client.level == null || client.player == null || secondWindow == null || !secondWindow.isOpen()
            || windowFailed) return;

        var renderer = client.gameRenderer;
        if (!existingLevel || !advanceGameTime || !isCameraActive() || client.gui.overlay() != null || irisShadersActive()) {
            // A paused feed must never retain an exposed world frame during a title transition.
            if (((CameraHud) client.gui.hud).stagecam$hasTitle()) {
                var target = renderer.mainRenderTarget();
                var texture = target.getColorTextureView();
                if (texture != null) {
                    RenderSystem.getDevice().createCommandEncoder().clearColorTexture(texture.texture(), BLACK);
                    captureCameraFrame(texture);
                }
            }
            return;
        }
        var deltaTracker = client.getDeltaTracker();
        CameraTerrain terrain = (CameraTerrain) client.levelRenderer;
        renderingCameraPass = true;
        try (var gizmos = client.levelRenderer.collectPerFrameRenderThreadGizmos()) {
            renderer.update(deltaTracker);
            // Sodium builds its own terrain list from the updated camera during extraction.
            if (!sodiumInstalled) terrain.stagecam$useCameraFrustum(renderer.mainCamera());
            renderer.extract(deltaTracker, true);
            renderer.render(deltaTracker, true);
        } finally {
            terrain.stagecam$restorePlayerFrustum();
            renderingCameraPass = false;
            renderer.update(deltaTracker);
        }
    }

    private static void sendStageCamOverlayMessage(Minecraft client, Component message) {
        stageCamMessage = message;
        client.player.sendOverlayMessage(message);
    }

    public static boolean isStageCamOverlayMessage(Component message) {
        return message == stageCamMessage;
    }

    public static void captureCameraFrame(GpuTextureView texture) {
        if (secondWindow == null) return;
        try {
            secondWindow.capture(texture);
        } catch (RuntimeException exception) {
            windowFailed = true;
            CameraMod.LOGGER.error("Could not present the StageCam camera frame", exception);
        }
    }

    public static void presentCameraFrame() {
        if (secondWindow != null) secondWindow.present();
    }

    private static boolean irisShadersActive() {
        if (!irisInstalled) return false;
        return IrisStatus.SHADERS_ACTIVE.getAsBoolean();
    }

    private static class IrisStatus {
        private static final java.util.function.BooleanSupplier SHADERS_ACTIVE = findShaderStatus();

        private static java.util.function.BooleanSupplier findShaderStatus() {
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                Object instance = api.getMethod("getInstance").invoke(null);
                var status = api.getMethod("isShaderPackInUse");
                return () -> {
                    try {
                        return (boolean) status.invoke(instance);
                    } catch (ReflectiveOperationException exception) {
                        return true;
                    }
                };
            } catch (ReflectiveOperationException | LinkageError exception) {
                CameraMod.LOGGER.warn("Could not check Iris shader status. StageCam will pause the camera feed.", exception);
                return () -> true;
            }
        }
    }
}
