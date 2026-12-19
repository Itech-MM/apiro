package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.MockServerManager;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import java.util.List;

public final class MockStatusTool implements McpTool {

    @Override
    public String name() {
        return "apiro_mock_status";
    }

    @Override
    public String title() {
        return "Mock server status";
    }

    @Override
    public String description() {
        return "Inspect running state, port, rule count, and recent hits for a project's local mock server.";
    }

    @Override
    public Level level() {
        return Level.MOCK;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("limit", Schemas.integer("Maximum recent hits to return (default 20)."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("running", Schemas.bool("Whether the mock server is currently running."));
        props.add("host", Schemas.string("Bind host."));
        props.add("port", Schemas.integer("Bound port."));
        props.add("baseUrl", Schemas.string("Base URL when running."));
        props.add("ruleCount", Schemas.integer("Enabled mock rule count."));
        props.add("hitCount", Schemas.integer("Total requests received."));
        props.add("recentHits", Schemas.array("Recent mock hits."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        context.openProject(projectName);
        Integer rawLimit = Schemas.intArg(args, "limit");
        int limit = rawLimit == null ? 20 : rawLimit;
        MockServerManager.Status status = context.execution().mockServers().status(projectName, limit);

        JsonArray hits = new JsonArray();
        for (MockServerLog log : status.recentLogs()) {
            JsonObject h = new JsonObject();
            h.addProperty("timestampMillis", log.timestampMillis());
            h.addProperty("method", log.method());
            h.addProperty("path", log.path());
            h.addProperty("status", log.status());
            h.addProperty("durationMillis", log.millis());
            h.addProperty("ruleName", log.ruleName());
            h.addProperty("matched", log.matched());
            if (!log.failure().isBlank()) {
                h.addProperty("failure", log.failure());
            }
            hits.add(h);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", projectName);
        root.addProperty("running", status.running());
        root.addProperty("host", status.host());
        root.addProperty("port", status.port());
        root.addProperty("baseUrl", status.baseUrl());
        root.addProperty("ruleCount", status.ruleCount());
        root.addProperty("hitCount", status.hitCount());
        root.add("recentHits", hits);

        String summary = status.running()
                ? "Mock server running at " + status.baseUrl() + " (" + status.ruleCount()
                        + " rule(s), " + status.hitCount() + " hit(s))."
                : "Mock server is not running for project '" + projectName + "'.";
        return ToolResult.ok(summary, root);
    }
}
