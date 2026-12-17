package net.cameramod.cameramod.audio;

import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

import static net.cameramod.cameramod.audio.VoiceDiagnostics.Drop;

/** A decoded spatial voice feed. Adapters enforce source routing before submitting. */
public final class VoiceCaptureInput {
    private static volatile Source source;
    private static volatile Capture capture;
    private static volatile Drop inactive = Drop.NO_MIC;

    private VoiceCaptureInput() {}

    public static synchronized Source connect(Function<UUID, Drop> denied) {
        var connected = new Source(denied);
        source = connected;
        return connected;
    }

    static Source source() { return source; }

    static boolean active() {
        var current = capture;
        return current != null && current.source == source && current.stream.isConnected()
            && current.participants.containsValue(Eligibility.ALLOWED);
    }

    static void update(Source connected, MicrophoneStream stream, MicrophonePose pose, long revision, Map<UUID, Eligibility> participants) {
        var next = new Capture(connected, stream, pose, revision, participants);
        if (!Objects.equals(capture, next)) capture = next;
    }

    static void clear(Drop reason) {
        inactive = reason;
        capture = null;
    }

    record Eligibility(Drop denial) {
        static final Eligibility ALLOWED = new Eligibility(null);
    }

    public static final class Source implements AutoCloseable {
        private final Function<UUID, Drop> denied;

        private Source(Function<UUID, Drop> denied) {
            this.denied = denied;
        }

        // Read adapter settings on the main client thread.
        Drop denial(UUID speaker) { return denied.apply(speaker); }

        public void submit(UUID speaker, Vec3 position, float range, float gain, short[] pcm) {
            var current = capture;
            if (current == null) {
                inactive.record();
                return;
            }
            if (current.source != this || source != this) {
                Drop.NO_SOURCE.record();
                return;
            }
            Drop rejection = current.denial(speaker);
            if (rejection != null) {
                rejection.record();
                return;
            }
            if (!current.stream.isConnected()) {
                Drop.NO_RECEIVER.record();
                return;
            }
            if (!(gain > 0 && Float.isFinite(gain))) {
                Drop.BAD_GAIN.record();
                return;
            }
            if (!(range > 0 && Float.isFinite(range))) {
                Drop.INVALID_RANGE.record();
                return;
            }
            var spatial = current.pose.spatialize(position.x, position.y, position.z, range, gain);
            if (spatial == null) {
                Drop.MIC_RANGE.record();
                return;
            }
            current.stream.mixer().submitSpeech(speaker, pcm, spatial,
                () -> {
                    var latest = capture;
                    return latest != null && latest.source == this && source == this && latest.stream == current.stream
                        && latest.revision == current.revision && latest.denial(speaker) == null;
                });
        }

        @Override
        public void close() {
            synchronized (VoiceCaptureInput.class) {
                if (source == this) source = null;
            }
        }
    }

    private record Capture(Source source, MicrophoneStream stream, MicrophonePose pose, long revision, Map<UUID, Eligibility> participants) {
        Drop denial(UUID speaker) {
            var status = participants.get(speaker);
            return status == null ? Drop.NO_CONSENT : status.denial;
        }
    }
}
