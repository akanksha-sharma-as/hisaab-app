package com.hisaab.auth;

import com.hisaab.auth.AuthDtos.AuthConfig;
import com.hisaab.auth.AuthDtos.AuthResponse;
import com.hisaab.auth.AuthDtos.GoogleLoginRequest;
import com.hisaab.auth.AuthDtos.LoginRequest;
import com.hisaab.auth.AuthDtos.RegisterRequest;
import com.hisaab.auth.AuthDtos.UserView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/api/auth/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/api/auth/google")
    public AuthResponse google(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.loginWithGoogle(request.credential());
    }

    @GetMapping("/api/auth/config")
    public AuthConfig config() {
        return authService.config();
    }

    @GetMapping("/api/me")
    public UserView me(@AuthenticationPrincipal Long userId) {
        return authService.me(userId);
    }
}
