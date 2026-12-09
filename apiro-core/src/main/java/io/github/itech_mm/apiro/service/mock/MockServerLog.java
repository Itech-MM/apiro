package io.github.itech_mm.apiro.service.mock;

public record MockServerLog(long timestampMillis, String method, String path, int status, long millis,
                            String ruleName, boolean matched, String failure) {
    public MockServerLog {
        timestampMillis = Math.max(0L, timestampMillis);
        method = method == null ? "" : method;
        path = path == null ? "" : path;
        millis = Math.max(0L, millis);
        ruleName = ruleName == null ? "" : ruleName;
        failure = failure == null ? "" : failure;
    }
}
