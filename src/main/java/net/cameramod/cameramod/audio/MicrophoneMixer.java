package net.cameramod.cameramod.audio;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

final class MicrophoneMixer implements AutoCloseable {
    static final int RATE = 48_000;
    static final int SAMPLES_PER_BLOCK = 960;
    static final int BYTES_PER_BLOCK = SAMPLES_PER_BLOCK * 4;
    private static final int MAX_CLIP_FRAMES = 240_000;
    private static final int MAX_VOICES = 24;
    private static final int MAX_CACHE_ENTRIES = 16;
    private static final long MAX_QUEUE_AGE = TimeUnit.MILLISECONDS.toNanos(250);
    private static final Clip UNSUPPORTED = new Clip(new short[0], 0);

    private final AtomicLong generation = new AtomicLong();
    private final LongAdder accepted = new LongAdder();
    private final LongAdder dropped = new LongAdder();
    private final ArrayBlockingQueue<Voice> ready = new ArrayBlockingQueue<>(MAX_VOICES);
    private final ThreadPoolExecutor decoder = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(MAX_VOICES), Thread.ofPlatform().daemon().name("StageCam audio decoder").factory());

    // Accessed only by the decoder thread.
    private final LinkedHashMap<Identifier, Clip> cache = new LinkedHashMap<>(MAX_CACHE_ENTRIES, 0.75f, true);
    private long cacheGeneration = -1;
    // Accessed only by the audio output thread.
    private final ArrayList<Voice> voices = new ArrayList<>();
    private final float[] left = new float[SAMPLES_PER_BLOCK];
    private final float[] right = new float[SAMPLES_PER_BLOCK];
    private long mixGeneration = -1;
    private volatile int voiceCount;
    private final SpeechMixer speech = new SpeechMixer();
    private final LongAdder speechDropped = new LongAdder();
    private volatile Levels levels = new Levels(1, 1, 1, false);
    private float limiter = 1;
    private float lastLeft, lastRight;

    record Levels(float master, float world, float speech, boolean mono) {}

    void setLevels(Levels levels) {
        this.levels = levels;
    }

    void submitSpeech(UUID speaker, short[] pcm, MicrophonePose.SpatialGain gain, BooleanSupplier allowed) {
        long version = generation.get();
        if (!speech.submit(speaker, pcm, gain, () -> generation.get() == version && allowed.getAsBoolean())) {
            speechDropped.increment();
        }
    }

    void submit(Identifier path, Resource resource, float pitch, float leftGain, float rightGain) {
        long version = generation.get();
        long start = System.nanoTime();
        try {
            decoder.execute(() -> {
                if (stale(version, start)) {
                    dropped.increment();
                    return;
                }
                if (cacheGeneration != version) {
                    cache.clear();
                    cacheGeneration = version;
                }
                Clip clip = cache.computeIfAbsent(path, ignored -> decode(resource));
                if (cache.size() > MAX_CACHE_ENTRIES) cache.pollFirstEntry();
                if (clip == UNSUPPORTED || stale(version, start)
                    || !ready.offer(new Voice(clip, pitch, leftGain, rightGain, version, start))) {
                    dropped.increment();
                } else {
                    accepted.increment();
                }
            });
        } catch (RejectedExecutionException overloaded) {
            dropped.increment();
        }
    }

    private boolean stale(long version, long start) {
        return version != generation.get() || System.nanoTime() - start > MAX_QUEUE_AGE;
    }

    private static Clip decode(Resource resource) {
        try (var input = resource.open(); var ogg = new JOrbisAudioStream(input)) {
            var format = ogg.getFormat();
            int channels = format.getChannels();
            if (channels < 1 || channels > 2 || format.getSampleRate() <= 0) return UNSUPPORTED;
            var samples = new FloatArrayList(4096);
            while (ogg.readChunk(samples::add)) {
                if (samples.size() > MAX_CLIP_FRAMES * channels || Thread.currentThread().isInterrupted()) {
                    return UNSUPPORTED;
                }
            }
            int frames = samples.size() / channels;
            if (frames < 2) return UNSUPPORTED;
            short[] pcm = new short[frames];
            for (int i = 0; i < frames; i++) {
                float sample = samples.getFloat(i * channels);
                if (channels == 2) sample = (sample + samples.getFloat(i * 2 + 1)) * 0.5f;
                pcm[i] = quantize(sample * 32768);
            }
            return new Clip(pcm, format.getSampleRate());
        } catch (IOException | RuntimeException invalidSound) {
            return UNSUPPORTED;
        }
    }

    void render(ByteBuffer block) {
        block.clear();
        long version = generation.get();
        boolean transitioning = version != mixGeneration;
        if (transitioning) {
            voices.clear();
            mixGeneration = version;
        }
        for (int pending = ready.size(); pending > 0; pending--) {
            Voice voice = ready.poll();
            if (voice == null) break;
            if (stale(voice.version, voice.start) || voices.size() >= MAX_VOICES) {
                dropped.increment();
            } else {
                voices.add(voice);
            }
        }

        Arrays.fill(left, 0);
        Arrays.fill(right, 0);
        var iterator = voices.iterator();
        while (iterator.hasNext()) {
            if (!iterator.next().mix(left, right)) iterator.remove();
        }
        voiceCount = voices.size();
        applyLevels(levels);
        boolean reset = mixGeneration != generation.get();
        float priorLeft = lastLeft, priorRight = lastRight;
        for (int i = 0; i < SAMPLES_PER_BLOCK; i++) {
            float blend = transitioning || reset ? Math.min((i + 1) / 240f, 1) : 1;
            lastLeft = ((reset ? 0 : left[i] * limiter) - priorLeft) * blend + priorLeft;
            lastRight = ((reset ? 0 : right[i] * limiter) - priorRight) * blend + priorRight;
            block.putShort(quantize(lastLeft)).putShort(quantize(lastRight));
        }
        block.flip();
    }

    private void applyLevels(Levels levels) {
        for (int i = 0; i < SAMPLES_PER_BLOCK; i++) {
            left[i] *= levels.world;
            right[i] *= levels.world;
        }
        speech.mix(left, right, levels.speech);
        float peak = 1;
        for (int i = 0; i < SAMPLES_PER_BLOCK; i++) {
            left[i] *= levels.master;
            right[i] *= levels.master;
            if (levels.mono) left[i] = right[i] = (left[i] + right[i]) * 0.70710677f;
            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
        }
        // Immediate attack for peaks, approximately 200 ms for most of the recovery.
        limiter = Math.min(limiter + (1 - limiter) * 0.2f, 32_760 / peak);
    }

    private static short quantize(float sample) {
        return (short) Math.clamp(Math.round(sample), Short.MIN_VALUE, Short.MAX_VALUE);
    }

    void reset() {
        generation.incrementAndGet();
        decoder.getQueue().clear();
        ready.clear();
        speech.clear();
    }

    String statistics() {
        return "voices=" + voiceCount + ", decoded/queued=" + accepted.sum() + ", dropped=" + dropped.sum()
            + ", speakers=" + speech.activeSpeakers() + ", speech overflow=" + speechDropped.sum();
    }

    @Override
    public void close() {
        reset();
        decoder.shutdownNow();
    }

    private record Clip(short[] samples, float rate) {}

    private static final class Voice {
        private final short[] samples;
        private final double step;
        private final float leftGain;
        private final float rightGain;
        private final long version;
        private final long start;
        private double position;

        Voice(Clip clip, float pitch, float leftGain, float rightGain, long version, long start) {
            this.samples = clip.samples();
            this.step = clip.rate() * pitch / RATE;
            this.leftGain = leftGain;
            this.rightGain = rightGain;
            this.version = version;
            this.start = start;
        }

        boolean mix(float[] left, float[] right) {
            for (int i = 0; i < SAMPLES_PER_BLOCK; i++) {
                int index = (int) position;
                if (index >= samples.length) return false;
                int next = Math.min(index + 1, samples.length - 1);
                float sample = samples[index] + (samples[next] - samples[index]) * (float) (position - index);
                left[i] += sample * leftGain;
                right[i] += sample * rightGain;
                position += step;
            }
            return true;
        }
    }
}
