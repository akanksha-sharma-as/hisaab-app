package com.hisaab.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

/**
 * The web app is served by this same server, so there is no CORS setup.
 * Every /api call needs a login token except sign-up, login and the status check.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthFilter jwtAuthFilter) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // X-ContriBox marks answers that really came from this app. While the free server
                // sleeps, Render answers with its own "waking up" page instead, and the web app and
                // its offline worker use the missing mark to tell the two apart.
                .headers(h -> h.addHeaderWriter(new StaticHeadersWriter("X-ContriBox", "1"))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; img-src 'self' data: https://*.googleusercontent.com; "
                                + "script-src 'self' https://accounts.google.com/gsi/client; "
                                + "style-src 'self' https://fonts.googleapis.com https://accounts.google.com/gsi/style; "
                                + "frame-src https://accounts.google.com/gsi/; connect-src 'self' https://accounts.google.com/gsi/; "
                                + "font-src https://fonts.gstatic.com; frame-ancestors 'none'")))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/status", "/api/auth/register", "/api/auth/login",
                                "/api/auth/google", "/api/auth/google/redirect", "/api/auth/google/handoff", "/api/auth/config",
                                "/actuator/health").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        // Everything else is the web app's static files.
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
