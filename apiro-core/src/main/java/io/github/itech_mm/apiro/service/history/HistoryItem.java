package io.github.itech_mm.apiro.service.history;

public record HistoryItem(Kind kind, String targetId, String name, String method, String detail,
                          String environmentName, long sentAtMillis, int status, String state, String failure,
                          long durationMillis, long sizeBytes) {

    public enum Kind {
        REQUEST, SCENARIO
    }

    public boolean scenario() {
        return kind == Kind.SCENARIO;
    }
}
