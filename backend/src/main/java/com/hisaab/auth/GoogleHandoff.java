package com.hisaab.auth;

import com.hisaab.auth.AuthDtos.AuthResponse;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * After a full-page Google sign-in, Google sends the browser back to the server, not to the web app.
 * The server keeps the finished login here under a random one-time code and sends the browser to
 * "/#gdone-CODE"; the web app then swaps the code for the login. Codes work once and only for
 * two minutes. Kept in memory, which is enough for one small server.
 */
@Component
public class GoogleHandoff {

    static final Duration TTL = Duration.ofMinutes(2);

    private record Waiting(AuthResponse login, Instant expires) {
    }

    private final Map<String, Waiting> byCode = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    public GoogleHandoff(Clock clock) {
        this.clock = clock;
    }

    public String put(AuthResponse login) {
        Instant now = clock.instant();
        byCode.values().removeIf(w -> !now.isBefore(w.expires()));
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        byCode.put(code, new Waiting(login, now.plus(TTL)));
        return code;
    }

    /** The login for this code, or null if the code is unknown, used or too old. */
    public AuthResponse take(String code) {
        if (code == null) {
            return null;
        }
        Waiting w = byCode.remove(code);
        return w == null || !clock.instant().isBefore(w.expires()) ? null : w.login();
    }
}
