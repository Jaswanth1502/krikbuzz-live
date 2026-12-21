package com.krikbuzz.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Lightweight service descriptor used by the frontend and smoke tests. */
@RestController
@RequestMapping("/api/v1/info")
public class InfoController {

    private final String version;

    public InfoController(@Value("${krikbuzz.version:0.1.0-SNAPSHOT}") String version) {
        this.version = version;
    }

    @GetMapping
    public Map<String, String> info() {
        return Map.of("service", "krikbuzz-backend", "version", version);
    }
}
