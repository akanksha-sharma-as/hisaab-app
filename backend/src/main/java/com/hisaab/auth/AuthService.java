package com.hisaab.auth;

import com.hisaab.auth.AuthDtos.AuthConfig;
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
    private final GoogleTokenVerifier googleVerifier;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       LoginGuard loginGuard, GroupService groupService, Clock clock,
                       GoogleTokenVerifier googleVerifier) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginGuard = loginGuard;
        this.groupService = groupService;
        this.clock = clock;
        this.googleVerifier = googleVerifier;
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
        // Spots friends reserved for this email are NOT linked here: a password sign-up doesn't prove
        // the person owns the email. They are linked the first time this person signs in with Google.
        return respond(user);
    }

    public AuthResponse login(LoginRequest request) {
        String email = normalize(request.email());
        if (loginGuard.isLocked(email)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_LOCKED",
                    "Too many wrong passwords. Try again in 15 minutes.");
        }
        User user = users.findByEmail(email)
                .filter(u -> u.getPasswordHash() != null)
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElse(null);
        if (user == null) {
            loginGuard.recordFailure(email);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_LOGIN", "Wrong email or password.");
        }
        loginGuard.recordSuccess(email);
        return respond(user);
    }

    /**
     * Sign in with Google. The same person always gets the same account:
     * first by Google's id, then by their (Google-verified) email, otherwise a new account.
     */
    @Transactional
    public AuthResponse loginWithGoogle(String credential) {
        return loginWithGoogle(googleVerifier.verify(credential));
    }

    /** Same as above, for a Google user whose token was already checked. */
    @Transactional
    public AuthResponse loginWithGoogle(GoogleTokenVerifier.GoogleUser google) {
        String email = normalize(google.email());
        User user = users.findByGoogleSub(google.sub()).orElse(null);
        if (user == null) {
            user = users.findByEmail(email).orElse(null);
            if (user != null) {
                // Email sign-up doesn't prove someone owns the email, but Google does.
                // So the Google user takes over this account, and its old password stops working.
                user.linkGoogle(google.sub());
            } else {
                String name = google.name() == null || google.name().isBlank()
                        ? email.substring(0, email.indexOf('@')) : google.name().trim();
                if (name.length() > 60) {
                    name = name.substring(0, 60);
                }
                user = users.save(User.fromGoogle(name, email, google.sub(), clock.instant()));
            }
        }
        // Friends may have added this email to their groups before the account existed.
        groupService.linkWaitingSpots(user.getId(), user.getEmail());
        return respond(user);
    }

    public AuthConfig config() {
        return new AuthConfig(googleVerifier.clientId());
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
