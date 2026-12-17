package net.cameramod.cameramod;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class CameraMod {

    public static final Logger LOGGER = LoggerFactory.getLogger("cameramod");

    // Key: UUID, Value: Map<setNumber, Map<slot, CameraPoint>>
    public static final Map<UUID, Map<Integer, Map<Integer, CameraPoint>>> playerCameraSets = new HashMap<>();

    // Helper: get cameras for a specific set
    public static Map<Integer, CameraPoint> getCamerasForSet(UUID uuid, int set) {
        return playerCameraSets
            .computeIfAbsent(uuid, k -> new HashMap<>())
            .computeIfAbsent(set, k -> CameraStorage.loadSet(uuid, set));
    }

    public static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
            dispatcher.register(ClientCommands.literal("stagecamstats").executes(context -> {
                context.getSource().sendFeedback(Component.literal(CameraModClient.statistics()));
                return 1;
            }));


            // /setcam <slot> [name] — saves to current set (set 1 default, client sends set number)
            dispatcher.register(ClientCommands.literal("setcam")
                .then(ClientCommands.argument("slot", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                    .executes(ctx -> setCamera(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"), 1, ""))
                .then(ClientCommands.argument("set", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                    .executes(ctx -> setCamera(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "set"), ""))
                    .then(ClientCommands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(ctx -> setCamera(ctx.getSource(),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "set"),
                            com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name")))))));


            // /cam <slot> [set] — activate camera
            dispatcher.register(ClientCommands.literal("cam")
                .then(ClientCommands.argument("slot", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                    .executes(ctx -> activateCamera(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"), 1))
                    .then(ClientCommands.argument("set", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                        .executes(ctx -> activateCamera(ctx.getSource(),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "set"))))));

            // /camback
            dispatcher.register(ClientCommands.literal("camback")
                .executes(ctx -> {
                    CameraModClient.deactivateCamera(ctx.getSource().getClient());
                    return 1;
                }));

            // /renamecam <slot> <name>
            dispatcher.register(ClientCommands.literal("renamecam")
                .then(ClientCommands.argument("slot", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                    .then(ClientCommands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(ctx -> renameCam(ctx.getSource(),
                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"), 1,
                            com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name"))))));

            // /delcam <slot>
            dispatcher.register(ClientCommands.literal("delcam")
                .then(ClientCommands.argument("slot", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 9))
                    .executes(ctx -> deleteCam(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "slot"), 1))));

            // /listcams
            dispatcher.register(ClientCommands.literal("listcams")
                .executes(ctx -> listCams(ctx.getSource(), 1)));

            // /listcams-s <set>
            dispatcher.register(ClientCommands.literal("listcams-s")
                .then(ClientCommands.argument("set", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                    .executes(ctx -> listCams(ctx.getSource(),
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "set")))));
        });

        LOGGER.info("StageCam initialized");
    }

    private static int setCamera(FabricClientCommandSource source, int slot, int set, String name) {
        LocalPlayer player = source.getPlayer();
        if (player == null) return 0;

        double x = player.getX();
        double y = player.getEyeY();
        double z = player.getZ();
        float yaw = player.getYRot();
        float pitch = player.getXRot();

        Map<Integer, CameraPoint> cams = getCamerasForSet(player.getUUID(), set);
        cams.put(slot, new CameraPoint(x, y, z, yaw, pitch, name));
        CameraStorage.saveSet(player.getUUID(), set, cams);

        String display = name.isEmpty() ? "Camera " + slot : name;
        source.sendFeedback(Component.literal("§aSaved §f" + display + " §ato slot §f" + slot + " §a(Set " + set + ")"));
        return 1;
    }

    private static int activateCamera(FabricClientCommandSource source, int slot, int set) {
        LocalPlayer player = source.getPlayer();
        if (player == null) return 0;

        if (!CameraModClient.selectCamera(source.getClient(), slot, set)) {
            source.sendError(Component.literal("No camera in slot " + slot + " (Set " + set + ")"));
            return 0;
        }
        return 1;
    }

    private static int renameCam(FabricClientCommandSource source, int slot, int set, String name) {
        LocalPlayer player = source.getPlayer();
        if (player == null) return 0;

        Map<Integer, CameraPoint> cams = getCamerasForSet(player.getUUID(), set);
        CameraPoint cam = cams.get(slot);
        if (cam == null) {
            source.sendFeedback(Component.literal("§cNo camera in slot " + slot));
            return 0;
        }
        cams.put(slot, cam.withName(name));
        CameraStorage.saveSet(player.getUUID(), set, cams);
        source.sendFeedback(Component.literal("§aRenamed slot " + slot + " to §f" + name));
        return 1;
    }

    private static int deleteCam(FabricClientCommandSource source, int slot, int set) {
        LocalPlayer player = source.getPlayer();
        if (player == null) return 0;

        Map<Integer, CameraPoint> cams = getCamerasForSet(player.getUUID(), set);
        cams.remove(slot);
        net.cameramod.cameramod.audio.StageCamMicrophone.cameraDeleted(source.getClient(), set, slot);
        CameraStorage.saveSet(player.getUUID(), set, cams);
        source.sendFeedback(Component.literal("§aDeleted slot " + slot + " (Set " + set + ")"));
        return 1;
    }

    private static int listCams(FabricClientCommandSource source, int set) {
        LocalPlayer player = source.getPlayer();
        if (player == null) return 0;

        Map<Integer, CameraPoint> cams = getCamerasForSet(player.getUUID(), set);
        if (cams.isEmpty()) {
            source.sendFeedback(Component.literal("§eNo cameras in Set " + set));
            return 1;
        }
        source.sendFeedback(Component.literal("§eCameras in Set " + set + ":"));
        cams.forEach((slot, cam) ->
            source.sendFeedback(Component.literal("  §f" + slot + ". §7" + cam.displayName(slot)
                + " §8(" + String.format("%.0f", cam.x()) + ", "
                + String.format("%.0f", cam.y()) + ", "
                + String.format("%.0f", cam.z()) + ")")));
        return 1;
    }
}
