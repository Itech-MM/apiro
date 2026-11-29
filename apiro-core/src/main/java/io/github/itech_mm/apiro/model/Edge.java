package io.github.itech_mm.apiro.model;

import java.util.UUID;

public record Edge(String id, String from, String to, EdgeCondition condition, String label,
                   int maxIterations, int delayMillis) {

    public static final int DEFAULT_LOOP_ITERATIONS = 10;

    public Edge {
        id = id == null ? "" : id;
        from = from == null ? "" : from;
        to = to == null ? "" : to;
        condition = condition == null ? EdgeCondition.ALWAYS : condition;
        label = label == null ? "" : label;
        maxIterations = Math.max(0, maxIterations);
        delayMillis = Math.max(0, delayMillis);
    }

    public Edge(String id, String from, String to, EdgeCondition condition, String label) {
        this(id, from, to, condition, label, 0, 0);
    }

    public Edge(String from, String to) {
        this("", from, to, EdgeCondition.ALWAYS, "", 0, 0);
    }

    public static Edge of(String from, String to) {
        return new Edge(UUID.randomUUID().toString(), from, to, EdgeCondition.ALWAYS, "", 0, 0);
    }

    public static Edge of(String from, String to, EdgeCondition condition, String label) {
        return new Edge(UUID.randomUUID().toString(), from, to, condition, label, 0, 0);
    }

    public static Edge loop(String from, String to, EdgeCondition condition, String label,
                            int maxIterations, int delayMillis) {
        int capped = maxIterations > 0 ? maxIterations : DEFAULT_LOOP_ITERATIONS;
        return new Edge(UUID.randomUUID().toString(), from, to, condition, label, capped, delayMillis);
    }

    public Edge withLoop(int nextMaxIterations, int nextDelayMillis) {
        return new Edge(id, from, to, condition, label, nextMaxIterations, nextDelayMillis);
    }

    public boolean isConditional() {
        return !condition.isUnconditional();
    }

    public boolean isLoopConfigured() {
        return maxIterations > 0;
    }

    public String displayLabel() {
        return label.isBlank() ? condition.describe() : label;
    }
}
