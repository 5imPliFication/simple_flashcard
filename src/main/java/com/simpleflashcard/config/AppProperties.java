package com.simpleflashcard.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code app.*} in application.yml (mostly filled from environment variables). */
@ConfigurationProperties("app")
public record AppProperties(String baseUrl, Google google, Session session) {

    public record Google(String clientId, String clientSecret) {
        public boolean enabled() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
        }
    }

    public record Session(String cookieName, boolean secureCookie, Duration timeout) {
    }

    public String baseUrlWithoutSlash() {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
