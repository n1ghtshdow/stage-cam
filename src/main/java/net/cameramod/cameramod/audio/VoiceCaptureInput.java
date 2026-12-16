package net.cameramod.cameramod.audio;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** A decoded spatial voice feed. Adapters enforce the source's routing and mute rules before submitting. */
public final class VoiceCaptureInput {
    private static volatile Source source;
    private static volatile Capture capture;

    private VoiceCaptureInput() {}

    public static synchronized Source connect(Predicate<UUID> canHear) {
        var connected = new Source(canHear);
        source = connected;
        return connected;
    }

    static Source source() {
        return source;
    }

    static boolean active() {
        var current = capture;
        return current != null && current.source == source && current.stream.isConnected() && !current.participants.isEmpty();
    }

    static void update(Source connected, MicrophoneStream stream, MicrophonePose pose, Set<UUID> participants) {
        var next = new Capture(connected, stream, pose, participants);
        if (!Objects.equals(capture, next)) capture = next;
    }

    static void clear() {
        capture = null;
    }

    public static final class Source implements AutoCloseable {
        private final Predicate<UUID> canHear;

        private Source(Predicate<UUID> canHear) {
            this.canHear = canHear;
        }

        // Read adapter settings on the main client thread.
        boolean canHear(UUID speaker) {
            return canHear.test(speaker);
        }

        public boolean accepting(UUID speaker) {
            var current = capture;
            return current != null && current.source == this && current.permits(speaker) && current.stream.isConnected();
        }

        public void submit(UUID speaker, Vec3 position, float range, float gain, short[] pcm) {
            var current = capture;
            if (current == null || current.source != this || !current.permits(speaker)
                || pcm.length != MicrophoneMixer.SAMPLES_PER_BLOCK || !current.stream.isConnected()) return;
            var spatial = current.pose.spatialize(position.x, position.y, position.z, range, gain);
            if (spatial != null) {
                current.stream.mixer().submitSpeech(speaker, pcm, spatial, () -> {
                    return capture == current && current.permits(speaker);
                });
            }
        }

        @Override
        public void close() {
            synchronized (VoiceCaptureInput.class) {
                if (source == this) source = null;
            }
        }
    }

    private record Capture(Source source, MicrophoneStream stream, MicrophonePose pose, Set<UUID> participants) {
        boolean permits(UUID speaker) {
            return VoiceCaptureInput.source == source && participants.contains(speaker);
        }
    }
}
