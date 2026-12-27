package com.org.ai.web;

import com.org.ai.config.AssistantProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Establishes {@link RequestContext} for each request: resolves the acting user
 * from the {@code X-User-Id} header (falling back to the configured default) and
 * applies a per-user rate limit to the {@code /chat} endpoints. Always clears the
 * thread-local context in a finally block.
 */
@RequiredArgsConstructor
@Component("mcpRequestContextFilter")
public class RequestContextFilter extends OncePerRequestFilter {

    private final AssistantProperties properties;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // The message holds the X-User-Id header, so the mapper must escape it.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("timestamp", System.currentTimeMillis());
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        // Propagate or generate X-Request-ID
        String requestId = request.getHeader("X-Request-ID");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        MDC.put("requestId", requestId);
        response.setHeader("X-Request-ID", requestId);

        String headerUser = request.getHeader("X-User-Id");
        String user = StringUtils.hasText(headerUser) ? headerUser.trim() : properties.getDefaultUser();
        String path = request.getRequestURI();

        try {
            if (path.startsWith("/chat") && !rateLimiter.tryAcquire(user, properties.getRateLimitPerMinute())) {
                writeError(response, HttpStatus.TOO_MANY_REQUESTS,
                        "Rate limit exceeded (" + properties.getRateLimitPerMinute() + "/min) for user " + user);
                return;
            }
            RequestContext.set(user, "default", false);
            chain.doFilter(request, response);
        } finally {
            RequestContext.clear();
            MDC.clear();
        }
    }
}
