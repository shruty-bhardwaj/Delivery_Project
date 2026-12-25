package com.tomatolive.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private static final int MAX_REQUESTS_PER_SECOND = 200;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    private static class Window {
        long second;
        AtomicInteger count = new AtomicInteger(0);
        Window(long second) { this.second = second; }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getRemoteAddr();
        long nowSec = System.currentTimeMillis() / 1000;
        Window w = windows.compute(key, (k, existing) ->
                (existing == null || existing.second != nowSec) ? new Window(nowSec) : existing);

        if (w.count.incrementAndGet() > MAX_REQUESTS_PER_SECOND) {
            response.setStatus(429);
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"Too many requests\",\"status\":429}");
            return;
        }
        chain.doFilter(request, response);
    }
}
