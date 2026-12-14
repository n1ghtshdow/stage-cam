package net.cameramod.cameramod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

public final class CameraHudSettings {
    public enum Layer {
        TITLE("title", true),
        SUBTITLE("subtitle", true),
        ACTION_BAR("action_bar", false),
        BOSS_BAR("boss_bar", false);

        final String key;
        final boolean enabledByDefault;

        Layer(String key, boolean enabledByDefault) {
            this.key = key;
            this.enabledByDefault = enabledByDefault;
        }
    }

    private static final Properties VALUES = new Properties();

    private CameraHudSettings() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("cameramod").resolve("hud.properties");
    }

    static void load() {
        Path path = file();
        if (!Files.exists(path)) return;
        try (var reader = Files.newBufferedReader(path)) {
            VALUES.load(reader);
        } catch (IOException | IllegalArgumentException exception) {
            CameraMod.LOGGER.warn("Could not read StageCam HUD settings", exception);
        }
    }

    public static boolean isEnabled(Layer layer) {
        return switch (VALUES.getProperty(layer.key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> layer.enabledByDefault;
        };
    }

    static void setEnabled(Layer layer, boolean enabled) {
        VALUES.setProperty(layer.key, Boolean.toString(enabled));
        save();
    }

    static void reset() {
        VALUES.clear();
        save();
    }

    private static void save() {
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            try (var writer = Files.newBufferedWriter(path)) {
                VALUES.store(writer, "StageCam camera HUD");
            }
        } catch (IOException exception) {
            CameraMod.LOGGER.warn("Could not save StageCam HUD settings", exception);
        }
    }
}
