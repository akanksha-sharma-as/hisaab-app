package com.hisaab.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "hisaab.login")
public record LoginProperties(int maxFailures, Duration lockDuration) {
}
