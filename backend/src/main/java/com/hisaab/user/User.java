package com.hisaab.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    /** BCrypt hash, never the password itself. Empty for accounts that only use Google sign-in. */
    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    /** Google's stable id for this person ("sub"), set once they sign in with Google. */
    @Column(name = "google_sub", unique = true)
    private String googleSub;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected User() {
        // for JPA
    }

    public User(String name, String email, String passwordHash, Instant createdAt) {
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    public static User fromGoogle(String name, String email, String googleSub, Instant createdAt) {
        User user = new User(name, email, null, createdAt);
        user.googleSub = googleSub;
        return user;
    }

    public void linkGoogle(String googleSub) {
        this.googleSub = googleSub;
        this.passwordHash = null;
    }

    public String getGoogleSub() {
        return googleSub;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }
}
