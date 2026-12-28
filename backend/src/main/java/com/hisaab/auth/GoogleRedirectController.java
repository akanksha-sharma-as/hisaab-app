package com.hisaab.auth;

import com.hisaab.auth.AuthDtos.AuthResponse;
import com.hisaab.auth.AuthDtos.GoogleHandoffRequest;
import com.hisaab.common.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/**
 * Sign in with Google as a full-page redirect, for the iPhone home-screen app.
 *
 * There Google's usual pop-up opens in a separate browser app with no way back to ContriBox,
 * and Google shows "400. That's an error". In redirect mode Google instead posts the signed-in
 * person's ID token to {@code /api/auth/google/redirect} on this server.
 *
 * To be sure the sign-in was started from ContriBox's own page (and not by another site),
 * one of these must hold:
 * <ul>
 *   <li>the token's nonce equals the {@code cb_gnonce} cookie the web app set just before, or</li>
 *   <li>Google's own {@code g_csrf_token} cookie equals the {@code g_csrf_token} field it posted.</li>
 * </ul>
 */
@RestController
public class GoogleRedirectController {

    private static final Logger log = LoggerFactory.getLogger(GoogleRedirectController.class);
    static final String NONCE_COOKIE = "cb_gnonce";

    private final GoogleTokenVerifier verifier;
    private final AuthService authService;
    private final GoogleHandoff handoff;

    public GoogleRedirectController(GoogleTokenVerifier verifier, AuthService authService, GoogleHandoff handoff) {
        this.verifier = verifier;
        this.authService = authService;
        this.handoff = handoff;
    }

    @PostMapping("/api/auth/google/redirect")
    public void redirect(@RequestParam(name = "credential", required = false) String credential,
                         @RequestParam(name = "g_csrf_token", required = false) String csrfField,
                         HttpServletRequest request, HttpServletResponse response) {
        String target = "/#gfail";
        try {
            if (credential != null && !credential.isBlank() && credential.length() <= 4096) {
                GoogleTokenVerifier.GoogleUser google = verifier.verify(credential);
                if (startedHere(google, cookie(request, NONCE_COOKIE), cookie(request, "g_csrf_token"), csrfField)) {
                    target = "/#gdone-" + handoff.put(authService.loginWithGoogle(google));
                } else {
                    log.warn("Google redirect sign-in refused: no matching nonce or CSRF cookie");
                }
            }
        } catch (ApiException e) {
            log.warn("Google redirect sign-in failed: {}", e.getCode());
        }
        // The nonce is used up either way.
        Cookie gone = new Cookie(NONCE_COOKIE, "");
        gone.setPath("/api/auth/google");
        gone.setMaxAge(0);
        gone.setSecure(true);
        response.addCookie(gone);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setStatus(HttpStatus.SEE_OTHER.value());
        response.setHeader(HttpHeaders.LOCATION, target);
    }

    /** The web app swaps the one-time code from "/#gdone-CODE" for the login. */
    @PostMapping("/api/auth/google/handoff")
    public AuthResponse handoff(@Valid @RequestBody GoogleHandoffRequest request) {
        AuthResponse login = handoff.take(request.code());
        if (login == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "GOOGLE_EXPIRED",
                    "Google sign-in took too long. Please try again.");
        }
        return login;
    }

    static boolean startedHere(GoogleTokenVerifier.GoogleUser google, String nonceCookie,
                               String csrfCookie, String csrfField) {
        return same(google.nonce(), nonceCookie) || same(csrfCookie, csrfField);
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && !a.isBlank()
                && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String cookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }
}
