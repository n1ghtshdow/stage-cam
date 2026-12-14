package net.cameramod.cameramod;

import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class CameraMarkerRenderer {
    public static void render(Minecraft client) {
        if (client.player == null || !StageCamSettings.get().markers) return;

        CameraMod.getCamerasForSet(client.player.getUUID(), CameraModClient.activeSet).forEach((slot, camera) -> {
            int color = switch (slot % 3) {
                case 1 -> 0xFFFF3333;
                case 2 -> 0xFF33FF33;
                default -> 0xFF3333FF;
            };
            Vec3 pos = new Vec3(camera.x(), camera.y(), camera.z());
            double arm = 0.3;
            Gizmos.line(pos.add(-arm, 0, 0), pos.add(arm, 0, 0), color, 2).setAlwaysOnTop();
            Gizmos.line(pos.add(0, -arm, 0), pos.add(0, arm, 0), color, 2).setAlwaysOnTop();
            Gizmos.line(pos.add(0, 0, -arm), pos.add(0, 0, arm), color, 2).setAlwaysOnTop();
            Gizmos.cuboid(new AABB(pos, pos).inflate(arm / 2), GizmoStyle.stroke(color, 2)).setAlwaysOnTop();
        });
    }
}
