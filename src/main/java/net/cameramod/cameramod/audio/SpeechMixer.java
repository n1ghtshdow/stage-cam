package net.cameramod.cameramod.audio;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class SpeechMixer {
    private static final int MAX_SPEAKERS = 24;
    private static final int FRAMES_PER_SPEAKER = 3;
    private static final long MAX_FRAME_AGE = TimeUnit.MILLISECONDS.toNanos(120);

    private final HashMap<UUID, ArrayDeque<Frame>> pending = new HashMap<>();
    private final ArrayList<Frame> batch = new ArrayList<>(MAX_SPEAKERS);
    private volatile int activeSpeakers;

    synchronized boolean submit(UUID speaker, short[] pcm, MicrophonePose.SpatialGain gain, BooleanSupplier allowed) {
        var queue = pending.get(speaker);
        if (queue == null) {
            if (pending.size() >= MAX_SPEAKERS) {
                VoiceDiagnostics.Drop.QUEUE_OVERFLOW.record();
                return false;
            }
            queue = new ArrayDeque<>(FRAMES_PER_SPEAKER);
            pending.put(speaker, queue);
        }
        boolean hadRoom = queue.size() < FRAMES_PER_SPEAKER;
        if (!hadRoom) {
            queue.removeFirst();
            VoiceDiagnostics.Drop.QUEUE_OVERFLOW.record();
        }
        queue.addLast(new Frame(pcm.clone(), gain, allowed, System.nanoTime()));
        VoiceDiagnostics.queued();
        return hadRoom;
    }

    void mix(float[] left, float[] right, float gain) {
        collect();
        int mixed = 0;
        for (Frame frame : batch) {
            if (!frame.allowed.getAsBoolean()) {
                VoiceDiagnostics.Drop.POLICY_CHANGED.record();
                continue;
            }
            if (gain <= 0) {
                VoiceDiagnostics.Drop.BAD_GAIN.record();
                continue;
            }
            VoiceDiagnostics.mixed();
            float leftGain = gain * frame.gain.left();
            float rightGain = gain * frame.gain.right();
            for (int i = 0; i < left.length; i++) {
                left[i] += frame.pcm[i] * leftGain;
                right[i] += frame.pcm[i] * rightGain;
            }
            mixed++;
        }
        activeSpeakers = mixed;
        batch.clear();
    }

    private synchronized void collect() {
        long now = System.nanoTime();
        var queues = pending.values().iterator();
        while (queues.hasNext()) {
            var queue = queues.next();
            while (!queue.isEmpty() && now - queue.peekFirst().received > MAX_FRAME_AGE) {
                queue.removeFirst();
                VoiceDiagnostics.Drop.EXPIRED.record();
            }
            if (!queue.isEmpty()) batch.add(queue.removeFirst());
            if (queue.isEmpty()) queues.remove();
        }
    }

    synchronized void clear() {
        pending.clear();
        activeSpeakers = 0;
    }

    int activeSpeakers() {
        return activeSpeakers;
    }

    private record Frame(short[] pcm, MicrophonePose.SpatialGain gain, BooleanSupplier allowed, long received) {}
}
