package net.cameramod.cameramod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;

public final class StageCamSettings {
    public enum Resolution {
        LOW(854, 480), HD(1280, 720), FULL_HD(1920, 1080), QHD(2560, 1440), CUSTOM(0, 0);

        final int width;
        final int height;

        Resolution(int width, int height) {
            this.width = width;
            this.height = height;
        }
    }

    public enum Scaling { FIT, FILL, STRETCH }
    public enum WindowMode { WINDOWED, BORDERLESS, FULLSCREEN }
    public enum ObsMode { VISIBILITY, SCENE }

    public static final Integer[] FRAME_RATES = {15, 24, 30, 45, 60, 120, 0};
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static StageCamSettings current = new StageCamSettings();

    public boolean indicator = true;
    public boolean markers = true;
    public boolean dynamicTitle;
    public int fps = 30;
    public Resolution resolution = Resolution.FULL_HD;
    public int customWidth = 1920;
    public int customHeight = 1080;
    public int entityDistance;
    public boolean particles = true;
    public boolean clouds = true;
    public boolean entityShadows = true;
    public float handheldFov = -1;
    public float egoFov = -1;
    public Scaling scaling = Scaling.FIT;
    public WindowMode windowMode = WindowMode.WINDOWED;
    public boolean floating;
    public boolean rememberWindow = true;
    public int windowX = Integer.MIN_VALUE;
    public int windowY = Integer.MIN_VALUE;
    public int windowWidth = 854;
    public int windowHeight = 480;
    public boolean maximized;
    public boolean obsEnabled;
    public String obsHost = "localhost";
    public int obsPort = 4455;
    public String obsPassword = "";
    public boolean obsReconnect = true;
    public ObsMode obsMode = ObsMode.VISIBILITY;
    public String obsScene = "";
    public String obsSource = "";
    public String obsGameplayScene = "";
    public boolean obsReturnPrevious;
    public boolean obsAudioManaged;
    public boolean obsAudioAutomatic;
    public String obsAudioEndpoint = "";
    public String obsAudioScene = "";
    public String obsAudioInput = "StageCam Audio";
    public String obsGameAudio = "";
    public int obsAudioVolume = 100;
    public boolean obsAudioMuted;

    public static StageCamSettings get() {
        return current;
    }

    public int renderWidth() {
        return resolution == Resolution.CUSTOM ? customWidth : resolution.width;
    }

    public int renderHeight() {
        return resolution == Resolution.CUSTOM ? customHeight : resolution.height;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("cameramod").resolve("settings.json");
    }

    static void load() {
        Path file = file();
        if (!Files.exists(file)) return;
        try (var reader = Files.newBufferedReader(file)) {
            var settings = GSON.fromJson(reader, StageCamSettings.class);
            if (settings != null) {
                settings.validate();
                current = settings;
            }
        } catch (IOException | RuntimeException exception) {
            CameraMod.LOGGER.warn("Could not read StageCam settings");
        }
    }

    void validate() {
        if (!java.util.List.of(FRAME_RATES).contains(fps)) fps = 30;
        if (resolution == null) resolution = Resolution.FULL_HD;
        if (scaling == null) scaling = Scaling.FIT;
        if (windowMode == null) windowMode = WindowMode.WINDOWED;
        if (obsMode == null) obsMode = ObsMode.VISIBILITY;
        customWidth = Math.clamp(customWidth, 160, 4096);
        customHeight = Math.clamp(customHeight, 90, 2160);
        entityDistance = Math.clamp(entityDistance, 0, 512);
        windowWidth = Math.clamp(windowWidth, 160, 8192);
        windowHeight = Math.clamp(windowHeight, 90, 8192);
        if (obsHost == null || obsHost.isBlank()) obsHost = "localhost";
        if (obsPort < 1 || obsPort > 65535) obsPort = 4455;
        if (obsPassword == null) obsPassword = "";
        if (obsScene == null) obsScene = "";
        if (obsSource == null) obsSource = "";
        if (obsGameplayScene == null) obsGameplayScene = "";
        if (obsAudioEndpoint == null) obsAudioEndpoint = "";
        if (obsAudioScene == null) obsAudioScene = "";
        if (obsAudioInput == null || obsAudioInput.isBlank()) obsAudioInput = "StageCam Audio";
        if (obsGameAudio == null) obsGameAudio = "";
        obsAudioVolume = Math.clamp(obsAudioVolume, 0, 200);
    }

    static void reset() {
        current = new StageCamSettings();
        save();
    }

    static void save() {
        Path file = file();
        Path temporary = null;
        try {
            Files.createDirectories(file.getParent());
            temporary = Files.createTempFile(file.getParent(), "settings-", ".tmp");
            try (var writer = Files.newBufferedWriter(temporary)) {
                GSON.toJson(current, writer);
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            CameraMod.LOGGER.warn("Could not save StageCam settings");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    CameraMod.LOGGER.debug("Could not remove temporary StageCam settings");
                }
            }
        }
    }
}
