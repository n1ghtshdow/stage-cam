package net.cameramod.cameramod.audio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.cameramod.cameramod.CameraMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class MicrophoneLibrary {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Data data;

    enum Mode { INDEPENDENT, CAMERA, PLAYER }
    static final class Profile {
        UUID id;
        String name;
        String dimension;
        double x, y, z;
        float yaw, pitch;
        Mode mode = Mode.INDEPENDENT;
        int radius = 24, master = 100, environment = 100, speech = 100;
        boolean world = true, voice, mono;

        void move(Minecraft client) {
            var player = client.player;
            Vec3 position = player.getEyePosition();
            x = position.x;
            y = position.y;
            z = position.z;
            yaw = player.getYRot();
            pitch = player.getXRot();
            dimension = dimension(client);
        }

        boolean valid() {
            return id != null && name != null && dimension != null
                && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Float.isFinite(yaw) && Float.isFinite(pitch);
        }
    }

    private static final class Data {
        LinkedHashMap<UUID, Profile> microphones = new LinkedHashMap<>();
        LinkedHashMap<String, UUID> bindings = new LinkedHashMap<>();
        UUID selected;
        UUID quick;
        boolean auto;
        boolean stopWithCamera;
    }

    static String scope(Minecraft client) {
        var local = client.getSingleplayerServer();
        if (local != null) return "world:" + local.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var remote = client.getCurrentServer();
        return remote == null || remote.ip == null ? null : "server:" + remote.ip.trim().toLowerCase(Locale.ROOT);
    }

    static String dimension(Minecraft client) {
        return client.level.dimension().identifier().toString();
    }

    MicrophoneLibrary(String scope) {
        file = scope == null ? null : FabricLoader.getInstance().getConfigDir().resolve("cameramod/microphones")
            .resolve(UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8)) + ".json");
        Data loaded = null;
        if (file != null && Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                loaded = JSON.fromJson(reader, Data.class);
            } catch (IOException | RuntimeException exception) {
                CameraMod.LOGGER.warn("Could not load StageCam microphones", exception);
            }
        }
        data = loaded == null ? new Data() : loaded;
        if (data.microphones == null) data.microphones = new LinkedHashMap<>();
        if (data.bindings == null) data.bindings = new LinkedHashMap<>();
        data.microphones.entrySet().removeIf(entry -> entry.getValue() == null || !entry.getValue().valid()
            || !entry.getKey().equals(entry.getValue().id));
        for (var profile : data.microphones.values()) {
            if (profile.mode == null) profile.mode = Mode.INDEPENDENT;
            profile.radius = Math.clamp(profile.radius, 1, 128);
            profile.master = Math.clamp(profile.master, 0, 200);
            profile.environment = Math.clamp(profile.environment, 0, 200);
            profile.speech = Math.clamp(profile.speech, 0, 200);
        }
    }

    List<Profile> profiles() { return List.copyOf(data.microphones.values()); }
    Profile get(UUID id) { return data.microphones.get(id); }
    Profile selected() { return get(data.selected); }

    void select(UUID id) { data.selected = id; save(); }
    void remove(UUID id) {
        data.microphones.remove(id);
        data.bindings.values().removeIf(id::equals);
        if (id.equals(data.selected)) data.selected = null;
        if (id.equals(data.quick)) data.quick = null;
        save();
    }

    Profile create(Minecraft client, String name) {
        var profile = new Profile();
        profile.id = UUID.randomUUID();
        profile.name = name;
        profile.move(client);
        data.microphones.put(profile.id, profile);
        return profile;
    }

    Profile quick(Minecraft client) {
        var profile = get(data.quick);
        if (profile == null) {
            profile = create(client, "Quick microphone");
            data.quick = profile.id;
        }
        return profile;
    }

    private static String key(int set, int slot) { return set + "/" + slot; }
    UUID binding(int set, int slot) { return data.bindings.get(key(set, slot)); }
    void bind(int set, int slot, UUID id) {
        if (id == null) data.bindings.remove(key(set, slot));
        else data.bindings.put(key(set, slot), id);
        save();
    }

    boolean auto() { return data.auto; }
    void auto(boolean value) { data.auto = value; save(); }
    boolean stopWithCamera() { return data.stopWithCamera; }
    void stopWithCamera(boolean value) { data.stopWithCamera = value; save(); }

    void save() {
        if (file == null) return;
        Path temp = null;
        try {
            Files.createDirectories(file.getParent());
            temp = Files.createTempFile(file.getParent(), "microphones-", ".tmp");
            try (var writer = Files.newBufferedWriter(temp)) {
                JSON.toJson(data, writer);
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            CameraMod.LOGGER.warn("Could not save StageCam microphones", exception);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); }
                catch (IOException exception) { CameraMod.LOGGER.debug("Could not remove temporary microphone file", exception); }
            }
        }
    }
}
