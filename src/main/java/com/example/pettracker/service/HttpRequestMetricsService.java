package com.example.pettracker.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Service
@Slf4j
public class HttpRequestMetricsService extends OncePerRequestFilter {

    private final AtomicLong totalRequests = new AtomicLong();
    private final AtomicLong inFlightRequests = new AtomicLong();
    private final AtomicLong successfulResponses = new AtomicLong();
    private final AtomicLong clientErrorResponses = new AtomicLong();
    private final AtomicLong serverErrorResponses = new AtomicLong();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        boolean list = "GET".equals(request.getMethod()) && ("/api/pets".equals(request.getRequestURI())
                || "/api/pets/locations".equals(request.getRequestURI())
                || "/api/geofences/dashboard".equals(request.getRequestURI())
                || "/api/pets/walk-distance/week".equals(request.getRequestURI()));
        long start = list ? System.nanoTime() : 0;
        totalRequests.incrementAndGet();
        inFlightRequests.incrementAndGet();
        long groupStart = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            inFlightRequests.decrementAndGet();
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            if (pattern instanceof String route && route.startsWith("/api/search-groups")) {
                long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - groupStart);
                var event = elapsed >= 1000 || response.getStatus() >= 500 ? log.atWarn() : log.atDebug();
                event.log("search_group method={} route={} status={} elapsedMs={}",
                        request.getMethod(), route, response.getStatus(), elapsed);
            }
            recordStatus(response.getStatus());
            if (list) {
                long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                var event = elapsed >= 1000 || response.getStatus() >= 500 ? log.atWarn() : log.atDebug();
                event.log("pet_list path={} compact={} status={} elapsedMs={}", request.getRequestURI(),
                        "compact".equals(request.getParameter("view")), response.getStatus(), elapsed);
            }
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(
                totalRequests.get(),
                inFlightRequests.get(),
                successfulResponses.get(),
                clientErrorResponses.get(),
                serverErrorResponses.get()
        );
    }

    private void recordStatus(int status) {
        if (status >= 500) {
            serverErrorResponses.incrementAndGet();
        } else if (status >= 400) {
            clientErrorResponses.incrementAndGet();
        } else if (status >= 200 && status < 400) {
            successfulResponses.incrementAndGet();
        }
    }

    public record Snapshot(
            long totalRequests,
            long inFlightRequests,
            long successfulResponses,
            long clientErrorResponses,
            long serverErrorResponses
    ) {}
}
