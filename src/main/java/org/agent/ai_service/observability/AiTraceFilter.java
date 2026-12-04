package org.agent.ai_service.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AiTraceFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(AiTraceFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.equals("/chat") && !path.equals("/ai/chat");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String id = UUID.randomUUID().toString(); // Never trust a client-provided internal trace ID.
        response.setHeader("X-Ai-Trace-Id", id);
        long start = System.nanoTime();
        try (MDC.MDCCloseable ignored = MDC.putCloseable(AiTraceContext.MDC_KEY, id)) {
            chain.doFilter(request, response);
        } finally {
            LOG.info("aiTraceId={} method={} path={} httpStatus={} latencyMs={}", id,
                    request.getMethod(), request.getRequestURI(), response.getStatus(),
                    (System.nanoTime() - start) / 1_000_000);
        }
    }
}
