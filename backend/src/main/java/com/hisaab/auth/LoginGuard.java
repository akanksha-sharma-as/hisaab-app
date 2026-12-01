package com.hisaab.auth;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down password guessing: after too many wrong passwords for one email,
 * that email is locked for a while. Kept in memory, which is enough for one small server.
 */
@Component
public class LoginGuard {

    private record Attempts(int failures, Instant lockedUntil) {
    }

    private final Map<String, Attempts> byEmail = new ConcurrentHashMap<>();
    private final LoginProperties properties;
    private final Clock clock;

    public LoginGuard(LoginProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public boolean isLocked(String email) {
        Attempts a = byEmail.get(email);
        return a != null && a.lockedUntil() != null && clock.instant().isBefore(a.lockedUntil());
    }

    public void recordFailure(String email) {
        byEmail.compute(email, (key, old) -> {
            int failures = (old == null || isExpiredLock(old)) ? 1 : old.failures() + 1;
            Instant lockedUntil = failures >= properties.maxFailures()
                    ? clock.instant().plus(properties.lockDuration())
                    : null;
            return new Attempts(failures, lockedUntil);
        });
    }

    public void recordSuccess(String email) {
        byEmail.remove(email);
    }

    private boolean isExpiredLock(Attempts a) {
        return a.lockedUntil() != null && !clock.instant().isBefore(a.lockedUntil());
    }
}
