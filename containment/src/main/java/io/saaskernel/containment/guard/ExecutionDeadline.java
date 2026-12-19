package io.saaskernel.containment.guard;

import java.time.Duration;
import java.util.concurrent.CancellationException;

public final class ExecutionDeadline {

    private final long deadlineNanos;
    private final long maxIterations;
    private long iterations = 0;

    private ExecutionDeadline(Duration timeout, long maxIterations) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.deadlineNanos = System.nanoTime() + timeout.toNanos();
        this.maxIterations = maxIterations;
    }

    public static ExecutionDeadline start(Duration timeout, long maxIterations) {
        return new ExecutionDeadline(timeout, maxIterations);
    }

    public static ExecutionDeadline start(Duration timeout) {
        return new ExecutionDeadline(timeout, -1);
    }

    /**
     * Call periodically inside heavy loops or row-processing streams.
     */
    public void checkpoint() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Execution interrupted");
        }
        if (System.nanoTime() - deadlineNanos >= 0) {
            throw new CancellationException("Execution deadline exceeded");
        }
        if (maxIterations >= 0 && ++iterations > maxIterations) {
            throw new CancellationException("Execution exceeded max iterations: " + maxIterations);
        }
    }
}