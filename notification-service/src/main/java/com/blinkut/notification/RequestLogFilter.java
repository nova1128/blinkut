package com.blinkut.notification;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RequestLogFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger("access");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String cid = req.getHeader("X-Correlation-Id");
        if (cid == null || cid.length() > 100) cid = UUID.randomUUID().toString();
        long start = System.nanoTime();
        MDC.put("correlation_id", cid);
        boolean failed = true;
        try {
            chain.doFilter(req, res);
            failed = false;
        } finally {
            if (!req.getRequestURI().startsWith("/actuator")) {
                log.info("method={} path={} status={} duration_ms={}", req.getMethod(),
                        req.getRequestURI(), failed ? 500 : res.getStatus(), (System.nanoTime() - start) / 1_000_000);
            }
            MDC.remove("correlation_id");
        }
    }
}
