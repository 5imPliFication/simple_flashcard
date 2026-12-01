package com.simpleflashcard.security;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Cheap protection that runs before everything else:
 * per-IP rate limits (fixed one-minute windows) and a request body size cap for the API.
 * State is in memory, which is fine for a single instance.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiGuardFilter extends OncePerRequestFilter {

    static final long MAX_BODY_BYTES = 8L * 1024 * 1024;
    private static final long WINDOW_MS = 60_000;
    private static final Map<String, Integer> LIMITS = Map.of(
            "auth", 30,     // sign-in redirects and callbacks
            "write", 120,   // POST/PUT/PATCH/DELETE on /api
            "read", 600);   // GET on /api

    private record Window(long start, AtomicInteger count) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    /** Multiplies every limit. The test suite raises it: all its requests come from one address. */
    private final int scale;

    public ApiGuardFilter(@Value("${app.rate-limit-scale:1}") int scale) {
        this.scale = Math.max(1, scale);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        String bucket = bucket(path, req.getMethod());
        if (bucket != null) {
            if (!allow(bucket + "|" + req.getRemoteAddr(), LIMITS.get(bucket) * scale)) {
                res.setHeader("Retry-After", "60");
                problem(res, 429, "rate-limited", "Too many requests. Wait a minute and try again.");
                return;
            }
            if ("write".equals(bucket) && req.getContentLengthLong() > MAX_BODY_BYTES) {
                problem(res, 413, "too-large", "That request is too large.");
                return;
            }
        }
        chain.doFilter(req, res);
    }

    private static String bucket(String path, String method) {
        if (path.startsWith("/oauth2/") || path.startsWith("/login/")) {
            return "auth";
        }
        if (path.startsWith("/api/") || path.equals("/mcp")) {
            return "GET".equals(method) || "HEAD".equals(method) ? "read" : "write";
        }
        return null;
    }

    private boolean allow(String key, int limit) {
        long now = System.currentTimeMillis();
        Window w = windows.compute(key, (k, old) ->
                old == null || now - old.start() >= WINDOW_MS ? new Window(now, new AtomicInteger()) : old);
        return w.count().incrementAndGet() <= limit;
    }

    @Scheduled(fixedDelay = 120_000)
    void evictOldWindows() {
        long cutoff = System.currentTimeMillis() - WINDOW_MS;
        windows.entrySet().removeIf(e -> e.getValue().start() < cutoff);
    }

    private static void problem(HttpServletResponse res, int status, String code, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"status\":" + status + ",\"code\":\"" + code + "\",\"detail\":\"" + detail + "\"}");
    }
}
