package com.simpleflashcard.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code app.*} in application.yml (mostly filled from environment variables). */
@ConfigurationProperties("app")
public record AppProperties(String baseUrl, Google google, Session session, Search search) {

    public record Google(String clientId, String clientSecret) {
        public boolean enabled() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }
    }

    public record Session(String cookieName, boolean secureCookie, Duration timeout) {
    }

    /**
     * {@code atlas}: use the Atlas Search index for Explore (fuzzy, accent-insensitive, ranked).
     * Off, Explore falls back to plain MongoDB queries, which work everywhere but only match exact text.
     */
    public record Search(boolean atlas, String index) {
    }

    public String baseUrlWithoutSlash() {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
