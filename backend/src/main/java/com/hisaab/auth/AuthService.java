package com.hisaab.auth;

import com.hisaab.auth.AuthDtos.AuthResponse;
import com.hisaab.auth.AuthDtos.LoginRequest;
import com.hisaab.auth.AuthDtos.RegisterRequest;
import com.hisaab.auth.AuthDtos.UserView;
import com.hisaab.common.ApiException;
import com.hisaab.group.GroupService;
import com.hisaab.security.JwtService;
import com.hisaab.user.User;
import com.hisaab.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginGuard loginGuard;
    private final GroupService groupService;
    private final Clock clock;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       LoginGuard loginGuard, GroupService groupService, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginGuard = loginGuard;
        this.groupService = groupService;
        this.clock = clock;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (users.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN",
                    "An account with this email already exists. Try logging in.");
        }
        User user = users.save(new User(request.name().trim(), email,
                passwordEncoder.encode(request.password()), clock.instant()));
        // Friends may have added this email to their groups before the account existed.
        groupService.linkWaitingSpots(user.getId(), email);
        return respond(user);
    }

    public AuthResponse login(LoginRequest request) {
        String email = normalize(request.email());
        if (loginGuard.isLocked(email)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED",
                    "Too many wrong passwords. Try again in 15 minutes.");
        }
        User user = users.findByEmail(email)
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElse(null);
        if (user == null) {
            loginGuard.recordFailure(email);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_LOGIN", "Wrong email or password.");
        }
        loginGuard.recordSuccess(email);
        return respond(user);
    }

    public UserView me(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "NO_USER", "Please log in again."));
        return view(user);
    }

    private AuthResponse respond(User user) {
        return new AuthResponse(jwtService.createToken(user.getId()), view(user));
    }

    private static UserView view(User user) {
        return new UserView(user.getId(), user.getName(), user.getEmail());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
