package com.hisaab.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String password) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    /** The ID token ("credential") that Google's sign-in button gives the web app. */
    public record GoogleLoginRequest(@NotBlank @Size(max = 4096) String credential) {
    }

    /** Tells the web app whether to show the Google button. */
    public record AuthConfig(String googleClientId) {
    }

    public record UserView(Long id, String name, String email) {
    }

    public record AuthResponse(String accessToken, UserView user) {
    }
}
