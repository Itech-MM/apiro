package io.github.itech_mm.apiro.service.history;

public record HistoryItem(Kind kind, String targetId, String name, String method, String detail,
                          String environmentName, long sentAtMillis, int status, String state, String failure,
                          long durationMillis, long sizeBytes, boolean mocked, String mockRuleName,
                          String entryId) {

    public enum Kind {
        REQUEST, SCENARIO
    }

    public HistoryItem {
        mockRuleName = mockRuleName == null ? "" : mockRuleName;
        entryId = entryId == null ? "" : entryId;
    }

    public HistoryItem(Kind kind, String targetId, String name, String method, String detail,
                       String environmentName, long sentAtMillis, int status, String state, String failure,
                       long durationMillis, long sizeBytes, boolean mocked, String mockRuleName) {
        this(kind, targetId, name, method, detail, environmentName, sentAtMillis, status, state, failure,
                durationMillis, sizeBytes, mocked, mockRuleName, "");
    }

    public HistoryItem(Kind kind, String targetId, String name, String method, String detail,
                       String environmentName, long sentAtMillis, int status, String state, String failure,
                       long durationMillis, long sizeBytes) {
        this(kind, targetId, name, method, detail, environmentName, sentAtMillis, status, state, failure,
                durationMillis, sizeBytes, false, "", "");
    }

    public boolean scenario() {
        return kind == Kind.SCENARIO;
    }
}
