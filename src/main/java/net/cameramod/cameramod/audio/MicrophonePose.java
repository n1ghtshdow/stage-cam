package net.cameramod.cameramod.audio;

import net.minecraft.world.phys.Vec3;

record MicrophonePose(Vec3 position, double yaw, int radius) {
    SpatialGain spatialize(double x, double y, double z, float range, float gain) {
        x -= position.x;
        y -= position.y;
        z -= position.z;
        double distance = Math.sqrt(x * x + y * y + z * z);
        double limit = Math.min(range, radius);
        double volume = gain * (1.0 - distance / limit);
        if (!(distance < limit && volume > 0 && Double.isFinite(volume))) return null;
        double horizontal = Math.hypot(x, z);
        double pan = horizontal == 0 ? 0 : (-Math.cos(yaw) * x - Math.sin(yaw) * z) / horizontal;
        double angle = (Math.clamp(pan, -1, 1) + 1) * Math.PI / 4;
        return new SpatialGain((float) (volume * Math.cos(angle)), (float) (volume * Math.sin(angle)));
    }

    record SpatialGain(float left, float right) {}
}
