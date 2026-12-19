package io.github.itech_mm.apiro.mcp;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

public final class ExecutionGuard {

    public static final long DEFAULT_TIMEOUT_MILLIS = 120_000L;
    public static final int DEFAULT_MAX_CONCURRENCY = 2;
    public static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 60;
    public static final int DEFAULT_SEND_BUDGET = 500;
    private static final long WINDOW_MILLIS = 60_000L;

    public final class Permit implements AutoCloseable {
        private boolean closed;

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                concurrency.release();
            }
        }
    }

    private final long timeoutMillis;
    private final int maxConcurrency;
    private final int rateLimitPerMinute;
    private final int sendBudget;
    private final LongSupplier clock;
    private final Semaphore concurrency;
    private final Deque<Long> callTimestamps = new ArrayDeque<>();
    private final AtomicInteger sendsUsed = new AtomicInteger();

    public ExecutionGuard() {
        this(DEFAULT_TIMEOUT_MILLIS, DEFAULT_MAX_CONCURRENCY, DEFAULT_RATE_LIMIT_PER_MINUTE,
                DEFAULT_SEND_BUDGET, System::currentTimeMillis);
    }

    public ExecutionGuard(long timeoutMillis, int maxConcurrency, int rateLimitPerMinute,
                          int sendBudget, LongSupplier clock) {
        this.timeoutMillis = Math.max(50L, timeoutMillis);
        this.maxConcurrency = Math.max(1, maxConcurrency);
        this.rateLimitPerMinute = Math.max(1, rateLimitPerMinute);
        this.sendBudget = Math.max(1, sendBudget);
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.concurrency = new Semaphore(this.maxConcurrency, true);
    }

    public long timeoutMillis() {
        return timeoutMillis;
    }

    public int maxConcurrency() {
        return maxConcurrency;
    }

    public int rateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public int sendBudget() {
        return sendBudget;
    }

    public int sendsUsed() {
        return sendsUsed.get();
    }

    public synchronized boolean tryAcquireRateSlot() {
        long now = clock.getAsLong();
        long cutoff = now - WINDOW_MILLIS;
        while (!callTimestamps.isEmpty() && callTimestamps.peekFirst() <= cutoff) {
            callTimestamps.removeFirst();
        }
        if (callTimestamps.size() >= rateLimitPerMinute) {
            return false;
        }
        callTimestamps.addLast(now);
        return true;
    }

    public void checkRateLimit() {
        if (!tryAcquireRateSlot()) {
            throw new McpException(McpError.rateLimited(
                    "Rate limit exceeded (" + rateLimitPerMinute + " execute calls per minute).",
                    "Wait briefly before retrying."));
        }
    }

    public Permit acquireConcurrency() {
        try {
            if (!concurrency.tryAcquire(timeoutMillis, TimeUnit.MILLISECONDS)) {
                throw new McpException(McpError.rateLimited(
                        "Concurrency limit reached (" + maxConcurrency + " active executions).",
                        "Wait for running requests or scenarios to complete."));
            }
            return new Permit();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new McpException(McpError.cancelled(
                    "Execution interrupted while waiting for concurrency slot.",
                    "Retry when ready."));
        }
    }

    public void consumeSendBudget(int count) {
        int delta = Math.max(1, count);
        while (true) {
            int current = sendsUsed.get();
            if (current + delta > sendBudget) {
                throw new McpException(McpError.rateLimited(
                        "Session send budget exhausted (" + current + "/" + sendBudget + " sends used).",
                        "Ask the user to restart the MCP session to reset the send budget."));
            }
            if (sendsUsed.compareAndSet(current, current + delta)) {
                return;
            }
        }
    }
}
