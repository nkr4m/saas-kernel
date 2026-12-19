package io.saaskernel.observability.telemetry;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class ThreadCpuTracker {

    private static final ThreadMXBean MX_BEAN = ManagementFactory.getThreadMXBean();
    private static final boolean CPU_SUPPORTED = MX_BEAN.isCurrentThreadCpuTimeSupported();
    private static final com.sun.management.ThreadMXBean SUN_MX_BEAN =
            (MX_BEAN instanceof com.sun.management.ThreadMXBean sun && sun.isThreadAllocatedMemorySupported())
                    ? sun
                    : null;

    private final long startCpuNanos;
    private final long startAllocBytes;
    private final boolean virtual;

    private ThreadCpuTracker() {
        this.virtual = Thread.currentThread().isVirtual();
        if (virtual) {
            this.startCpuNanos = -1;
            this.startAllocBytes = -1;
        } else {
            this.startCpuNanos = CPU_SUPPORTED ? MX_BEAN.getCurrentThreadCpuTime() : -1;
            this.startAllocBytes = SUN_MX_BEAN != null ? SUN_MX_BEAN.getCurrentThreadAllocatedBytes() : -1;
        }
    }

    public static ThreadCpuTracker start() {
        return new ThreadCpuTracker();
    }

    public Snapshot finish() {
        if (virtual) {
            return new Snapshot(-1, -1);
        }
        long cpuMs = (CPU_SUPPORTED && startCpuNanos >= 0)
                ? (MX_BEAN.getCurrentThreadCpuTime() - startCpuNanos) / 1_000_000L
                : -1;
        long allocKb = (SUN_MX_BEAN != null && startAllocBytes >= 0)
                ? (SUN_MX_BEAN.getCurrentThreadAllocatedBytes() - startAllocBytes) / 1_024L
                : -1;
        return new Snapshot(cpuMs, allocKb);
    }

    public record Snapshot(long cpuMs, long allocKb) {}
}