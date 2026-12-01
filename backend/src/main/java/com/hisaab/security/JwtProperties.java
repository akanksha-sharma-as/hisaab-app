package com.hisaab.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "hisaab.jwt")
public record JwtProperties(String secret, Duration ttl) {
}
