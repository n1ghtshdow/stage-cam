package net.cameramod.cameramod.audio;

import net.minecraft.client.gui.screens.social.PlayerSocialManager;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class VoiceBlocklist {
    private static final long REFRESH_INTERVAL = TimeUnit.MILLISECONDS.toNanos(250);
    private static final long MAX_AGE = TimeUnit.MILLISECONDS.toNanos(500);
    private Request pending;
    private long session;
    private long validatedSession = -1;
    private Set<UUID> unblocked = Set.of();
    private long validatedAt;
    private long requestedAt;

    // isBlocked can wait for the account service. Keep that wait away from audio and client ticks.
    Set<UUID> allowed(PlayerSocialManager social, Set<UUID> candidates) {
        long now = System.nanoTime();
        if (pending != null && pending.result.isDone()) {
            if (pending.session == session && now - pending.started <= MAX_AGE) {
                validatedSession = session;
                unblocked = pending.result.getNow(Set.of());
                validatedAt = pending.started;
            }
            pending = null;
        }

        if (pending == null && !candidates.isEmpty() && (session != validatedSession
            || now - requestedAt >= REFRESH_INTERVAL)) {
            var participants = Set.copyOf(candidates);
            var result = new CompletableFuture<Set<UUID>>();
            pending = new Request(session, now, result);
            requestedAt = now;
            Thread.ofVirtual().name("StageCam voice blocklist").start(() -> {
                try {
                    var passed = new HashSet<UUID>();
                    for (UUID id : participants) {
                        if (!social.isBlocked(id)) passed.add(id);
                    }
                    result.complete(passed);
                } catch (RuntimeException failure) {
                    result.complete(Set.of());
                }
            });
        }
        return validatedSession == session && now - validatedAt <= MAX_AGE ? unblocked : Set.of();
    }

    void reset() {
        session++;
        unblocked = Set.of();
    }

    private record Request(long session, long started, CompletableFuture<Set<UUID>> result) {}
}
