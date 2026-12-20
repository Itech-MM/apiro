package io.github.itech_mm.apiro.mcp.policy;

import java.util.Locale;

public enum UsageBudget {
    LOW("low", "Low (Token saver)", 60, 1, 8192, 100, 20, true),
    NORMAL("normal", "Normal (Balanced)", 90, 2, 32768, 300, 40, false),
    HIGH("high", "High (Full detail)", 120, 2, 65536, 500, 60, false),
    CUSTOM("custom", "Custom", 120, 2, 65536, 500, 60, false);

    private final String id;
    private final String label;
    private final int timeoutSeconds;
    private final int maxConcurrentRuns;
    private final int outputBytes;
    private final int maxSendsPerSession;
    private final int rateLimitPerMinute;
    private final boolean suppressBodies;

    UsageBudget(
            String id,
            String label,
            int timeoutSeconds,
            int maxConcurrentRuns,
            int outputBytes,
            int maxSendsPerSession,
            int rateLimitPerMinute,
            boolean suppressBodies) {
        this.id = id;
        this.label = label;
        this.timeoutSeconds = timeoutSeconds;
        this.maxConcurrentRuns = maxConcurrentRuns;
        this.outputBytes = outputBytes;
        this.maxSendsPerSession = maxSendsPerSession;
        this.rateLimitPerMinute = rateLimitPerMinute;
        this.suppressBodies = suppressBodies;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public int maxConcurrentRuns() {
        return maxConcurrentRuns;
    }

    public int outputBytes() {
        return outputBytes;
    }

    public int maxSendsPerSession() {
        return maxSendsPerSession;
    }

    public int rateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public boolean suppressBodies() {
        return suppressBodies;
    }

    public boolean isPreset() {
        return this != CUSTOM;
    }

    public static int estimateTokens(int outputBytes) {
        return Math.max(0, (int) Math.ceil(outputBytes / 4.0));
    }

    public static UsageBudget parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "low", "economy", "saver", "minimal" -> LOW;
            case "normal", "balanced", "medium", "standard" -> NORMAL;
            case "high", "full", "detailed", "max" -> HIGH;
            case "custom" -> CUSTOM;
            default -> throw new IllegalArgumentException(
                    "Unknown budget '" + raw + "'. Use one of: low, normal, high.");
        };
    }

    public static UsageBudget match(
            int timeoutSeconds,
            int maxConcurrentRuns,
            int outputBytes,
            int maxSendsPerSession,
            int rateLimitPerMinute,
            boolean suppressBodies) {
        for (UsageBudget candidate : new UsageBudget[] {LOW, NORMAL, HIGH}) {
            if (candidate.timeoutSeconds == timeoutSeconds
                    && candidate.maxConcurrentRuns == maxConcurrentRuns
                    && candidate.outputBytes == outputBytes
                    && candidate.maxSendsPerSession == maxSendsPerSession
                    && candidate.rateLimitPerMinute == rateLimitPerMinute
                    && candidate.suppressBodies == suppressBodies) {
                return candidate;
            }
        }
        return CUSTOM;
    }
}
