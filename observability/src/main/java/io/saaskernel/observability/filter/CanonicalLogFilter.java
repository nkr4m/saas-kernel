package io.saaskernel.observability.filter;

import io.saaskernel.observability.log.CanonicalLogLine;
import io.saaskernel.observability.log.LogMarkers;
import io.saaskernel.observability.telemetry.ThreadCpuTracker;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

import static net.logstash.logback.argument.StructuredArguments.entries;

public class CanonicalLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CanonicalLogFilter.class);
    private static final Set<String> IGNORED_PATHS = Set.of("/actuator/health", "/actuator/prometheus");

    private final long slowThresholdMs;

    public CanonicalLogFilter(long slowThresholdMs) {
        this.slowThresholdMs = slowThresholdMs;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return IGNORED_PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        CanonicalLogLine line = CanonicalLogLine.init();
        ThreadCpuTracker cpuTracker = ThreadCpuTracker.start();
        long startNanos = System.nanoTime();
        Throwable failure = null;

        try {
            filterChain.doFilter(request, response);
        } catch (Throwable ex) {
            failure = ex;
            throw ex;
        } finally {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            ThreadCpuTracker.Snapshot cpu = cpuTracker.finish();
            int status = failure != null ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();

            line.put("http_method", request.getMethod())
                .put("http_path", request.getRequestURI())
                .put("http_status", status)
                .put("duration_ms", durationMs)
                .put("cpu_ms", cpu.cpuMs())
                .put("alloc_kb", cpu.allocKb());

            if (failure != null) {
                line.put("error_type", failure.getClass().getSimpleName());
            }

            emit(line, status, durationMs, failure);
            CanonicalLogLine.clear();
        }
    }

    private void emit(CanonicalLogLine line, int status, long durationMs, Throwable failure) {
        if (failure != null || status >= 500) {
            log.error(LogMarkers.CANONICAL, "request_failed", entries(line.asMap()), failure);
        } else if (status == 429 || status == 402 || durationMs >= slowThresholdMs) {
            log.warn(LogMarkers.CANONICAL, "request_degraded", entries(line.asMap()));
        } else {
            log.info(LogMarkers.CANONICAL, "request_completed", entries(line.asMap()));
        }
    }
}