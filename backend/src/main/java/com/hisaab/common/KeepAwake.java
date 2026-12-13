package com.hisaab.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Render's free plan puts the server to sleep after 15 minutes with no visits.
 * While the server is up, it visits its own public status page every 10 minutes
 * so it never goes quiet. Render sets RENDER_EXTERNAL_URL; without it (local
 * runs, tests) this does nothing. The GitHub "Keep ContriBox awake" workflow
 * is the second line: it wakes the server if it ever does fall asleep.
 */
@Configuration
@EnableScheduling
public class KeepAwake {

    private static final Logger log = LoggerFactory.getLogger(KeepAwake.class);

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public KeepAwake(@Value("${RENDER_EXTERNAL_URL:}") String baseUrl) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT10M")
    void ping() {
        if (baseUrl.isEmpty()) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/status"))
                    .timeout(Duration.ofSeconds(60))
                    .GET()
                    .build();
            int code = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            log.info("Keep-awake ping: HTTP {}", code);
        } catch (Exception e) {
            log.warn("Keep-awake ping failed: {}", e.toString());
        }
    }
}
