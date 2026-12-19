package io.github.itech_mm.apiro.model;

import java.util.UUID;

public record RequestHistoryEntry(String id, String requestId, String requestName, String method, String urlTemplate,
                                  String environmentName, long sentAtMillis, int status, long durationMillis,
                                  long sizeBytes, String failure, boolean mocked, String mockRuleName,
                                  String origin) {

    public static final String ORIGIN_MCP = "MCP";

    public RequestHistoryEntry {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        requestId = requestId == null ? "" : requestId;
        requestName = requestName == null ? "" : requestName;
        method = method == null ? "" : method;
        urlTemplate = urlTemplate == null ? "" : urlTemplate;
        environmentName = environmentName == null ? "" : environmentName;
        sentAtMillis = Math.max(0, sentAtMillis);
        status = Math.max(0, status);
        durationMillis = Math.max(0, durationMillis);
        sizeBytes = Math.max(0, sizeBytes);
        failure = failure == null ? "" : failure;
        mockRuleName = mockRuleName == null ? "" : mockRuleName;
        origin = origin == null ? "" : origin;
    }

    public RequestHistoryEntry(String id, String requestId, String requestName, String method, String urlTemplate,
                               String environmentName, long sentAtMillis, int status, long durationMillis,
                               long sizeBytes, String failure, boolean mocked, String mockRuleName) {
        this(id, requestId, requestName, method, urlTemplate, environmentName, sentAtMillis, status,
                durationMillis, sizeBytes, failure, mocked, mockRuleName, "");
    }

    public RequestHistoryEntry(String id, String requestId, String requestName, String method, String urlTemplate,
                               String environmentName, long sentAtMillis, int status, long durationMillis,
                               long sizeBytes, String failure) {
        this(id, requestId, requestName, method, urlTemplate, environmentName, sentAtMillis, status,
                durationMillis, sizeBytes, failure, false, "", "");
    }

    public boolean failed() {
        return !failure.isEmpty();
    }
}
