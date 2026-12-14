package net.cameramod.cameramod;

public record CameraPoint(double x, double y, double z, float yaw, float pitch, String name, boolean follow, float fov) {

    public CameraPoint(double x, double y, double z, float yaw, float pitch, String name) {
        this(x, y, z, yaw, pitch, name, false, -1);
    }

    CameraPoint withName(String name) {
        return new CameraPoint(x, y, z, yaw, pitch, name, follow, fov);
    }

    CameraPoint withView(boolean follow, float fov) {
        return new CameraPoint(x, y, z, yaw, pitch, name, follow, fov);
    }

    // Constructor without name for backwards compatibility
    public CameraPoint(double x, double y, double z, float yaw, float pitch) {
        this(x, y, z, yaw, pitch, "");
    }

    // Returns display name - falls back to "Camera X" if no name set
    public String displayName(int slot) {
        return (name != null && !name.isEmpty()) ? name : "Camera " + slot;
    }
}