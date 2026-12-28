package com.hisaab.auth;

import com.hisaab.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Checks the ID token that Google's "Sign in with Google" button gives the web app:
 * signed by Google, not expired, made for our client id, and with a verified email.
 */
@Component
public class GoogleTokenVerifier {

    private static final String GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> GOOGLE_ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    /** nonce is the random value the web app gave Google before a full-page sign-in (may be null). */
    public record GoogleUser(String sub, String email, String name, String nonce) {
        public GoogleUser(String sub, String email, String name) {
            this(sub, email, name, null);
        }
    }

    private final String clientId;
    private volatile JwtDecoder decoder;

    public GoogleTokenVerifier(@Value("${hisaab.google.client-id:}") String clientId) {
        this.clientId = clientId == null || clientId.isBlank() ? null : clientId.trim();
    }

    /** Null when Google sign-in isn't set up on this server. */
    public String clientId() {
        return clientId;
    }

    public GoogleUser verify(String credential) {
        if (clientId == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_OFF",
                    "Google sign-in isn't set up yet. Use email and password.");
        }
        Jwt jwt;
        try {
            jwt = decoder().decode(credential);
        } catch (JwtException e) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "GOOGLE_INVALID",
                    "Google sign-in didn't work. Please try again.");
        }
        String email = jwt.getClaimAsString("email");
        if (email == null || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "GOOGLE_EMAIL",
                    "Your Google account needs a verified email to sign in.");
        }
        return new GoogleUser(jwt.getSubject(), email, jwt.getClaimAsString("name"), jwt.getClaimAsString("nonce"));
    }

    private JwtDecoder decoder() {
        if (decoder == null) {
            NimbusJwtDecoder d = NimbusJwtDecoder.withJwkSetUri(GOOGLE_KEYS).build();
            OAuth2TokenValidator<Jwt> issuer = jwt -> GOOGLE_ISSUERS.contains(jwt.getClaimAsString("iss"))
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "wrong issuer", null));
            OAuth2TokenValidator<Jwt> audience = jwt -> {
                List<String> aud = jwt.getAudience();
                return aud != null && aud.contains(clientId)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "wrong audience", null));
            };
            d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), issuer, audience));
            decoder = d;
        }
        return decoder;
    }
}
