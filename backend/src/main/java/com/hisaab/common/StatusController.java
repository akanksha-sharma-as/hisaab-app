package com.hisaab.common;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** A plain JSON status check (also pinged to keep the free Render server awake). */
@RestController
public class StatusController {

    @GetMapping(value = "/api/status", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> status() {
        return Map.of("app", "Chill Bill API", "status", "UP");
    }
}
