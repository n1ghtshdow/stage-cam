package net.cameramod.cameramod.audio;

import java.util.StringJoiner;
import java.util.concurrent.atomic.LongAdder;

public final class VoiceDiagnostics {
    public enum Drop {
        GROUP, ANONYMOUS, UNSUPPORTED_ROUTE, NO_SVC_PLAYBACK, OPERATOR_RANGE, INVALID_PCM,
        BAD_GAIN, INVALID_RANGE, NO_SOURCE, VOICE_OFF, NO_MIC, PAUSED, NO_RECEIVER, NO_CONSENT, NO_PLAYER,
        HIDDEN, BLOCKED, BLOCKLIST_PENDING, SVC_DISABLED, MUTED, MIC_RANGE, ADAPTER_ERROR,
        QUEUE_OVERFLOW, EXPIRED, POLICY_CHANGED;

        private final LongAdder count = new LongAdder();

        public void record() {
            count.increment();
        }
    }

    private static final LongAdder RECEIVED = new LongAdder();
    private static final LongAdder QUEUED = new LongAdder();
    private static final LongAdder MIXED = new LongAdder();

    private VoiceDiagnostics() {}

    public static void received() { RECEIVED.increment(); }
    static void queued() { QUEUED.increment(); }
    static void mixed() { MIXED.increment(); }

    static String counts() {
        return "Voice frames received=" + RECEIVED.sum() + ", queued=" + QUEUED.sum() + ", mixed=" + MIXED.sum();
    }

    static String drops() {
        var result = new StringJoiner(", ", "Voice drops: ", "").setEmptyValue("Voice drops: none");
        for (var drop : Drop.values()) {
            long count = drop.count.sum();
            if (count > 0) result.add(drop.name() + "=" + count);
        }
        return result.toString();
    }
}
