package net.cameramod.cameramod.audio;

import net.minecraft.client.gui.screens.social.PlayerSocialManager;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class VoiceBlocklist {
    private static final long REFRESH_INTERVAL = TimeUnit.SECONDS.toNanos(1);
    private static final long MAX_AGE = TimeUnit.SECONDS.toNanos(10);
    private Request pending;
    private long session;
    private long validatedSession = -1;
    private Result verified = Result.EMPTY;
    private long requestedAt;

    // isBlocked can wait for the account service. Keep that wait away from audio and client ticks.
    Result check(PlayerSocialManager social, Set<UUID> candidates) {
        long now = System.nanoTime();
        if (pending != null && pending.result.isDone()) {
            if (pending.session == session) {
                validatedSession = session;
                verified = pending.result.getNow(Result.EMPTY);
            }
            pending = null;
        }

        if (pending == null && !candidates.isEmpty() && (session != validatedSession
            || now - requestedAt >= REFRESH_INTERVAL)) {
            var participants = Set.copyOf(candidates);
            var result = new CompletableFuture<Result>();
            pending = new Request(session, result);
            requestedAt = now;
            Thread.ofVirtual().name("StageCam voice blocklist").start(() -> {
                try {
                    var passed = new HashSet<UUID>();
                    for (UUID id : participants) {
                        if (!social.isBlocked(id)) passed.add(id);
                    }
                    result.complete(new Result(participants, Set.copyOf(passed), System.nanoTime()));
                } catch (RuntimeException failure) {
                    result.complete(Result.EMPTY);
                }
            });
        }
        return verified != Result.EMPTY && validatedSession == session && now - verified.completed <= MAX_AGE ? verified : Result.EMPTY;
    }

    void reset() {
        session++;
        verified = Result.EMPTY;
    }

    record Result(Set<UUID> checked, Set<UUID> unblocked, long completed) {
        private static final Result EMPTY = new Result(Set.of(), Set.of(), Long.MIN_VALUE);
    }

    private record Request(long session, CompletableFuture<Result> result) {}
}
