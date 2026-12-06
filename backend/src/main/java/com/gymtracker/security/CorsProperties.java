package com.gymtracker.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Explicit CORS allowed-origin configuration bound from {@code gym.security.cors.*}.
 * Defaults to local Vite development origin and is cleared in {@code private-prod}
 * where SPA and API share the same reverse-proxy HTTPS origin.
 */
@ConfigurationProperties(prefix = "gym.security.cors")
public class CorsProperties {

    private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins == null ? new ArrayList<>() : new ArrayList<>(allowedOrigins);
    }
}
