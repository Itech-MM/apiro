package io.github.itech_mm.apiro.mcp.audit;

import java.util.List;

public record AuditEntry(
        String timestamp,
        String tool,
        String project,
        String environment,
        List<String> itemIds,
        String decision,
        String code,
        long durationMillis,
        String outcome,
        String clientName,
        String clientVersion) {

    public AuditEntry {
        timestamp = timestamp == null ? "" : timestamp;
        tool = tool == null ? "" : tool;
        project = project == null ? "" : project;
        environment = environment == null ? "" : environment;
        itemIds = itemIds == null ? List.of() : List.copyOf(itemIds);
        decision = decision == null ? "" : decision;
        code = code == null ? "" : code;
        durationMillis = Math.max(0, durationMillis);
        outcome = outcome == null ? "" : outcome;
        clientName = clientName == null ? "" : clientName;
        clientVersion = clientVersion == null ? "" : clientVersion;
    }
}
