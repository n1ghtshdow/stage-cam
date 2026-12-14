package net.cameramod.cameramod;

final class CameraFramePacer {
    private long deadline;
    private int lastFps = -1;

    void invalidate() {
        lastFps = -1;
    }

    boolean take(long now, int fps, boolean request) {
        if (fps == 0) {
            lastFps = fps;
            return true;
        }
        boolean reset = request || fps != lastFps;
        long delay = now - deadline;
        if (!reset && delay < 0) return false;

        long period = 1_000_000_000L / fps;
        // Retain cadence across quantized main frames, but drop missed deadlines.
        deadline = reset || delay >= period ? now + period : deadline + period;
        lastFps = fps;
        return true;
    }
}
