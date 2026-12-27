package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import java.util.List;

public final class MockStopTool implements McpTool {

    @Override
    public String name() {
        return "apiro_mock_stop";
    }

    @Override
    public String title() {
        return "Stop local mock server";
    }

    @Override
    public String description() {
        return "Stop the local HTTP mock server running for a project.";
    }

    @Override
    public Level level() {
        return Level.MOCK;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public boolean idempotent() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("stopped", Schemas.bool("True if a running mock server was stopped."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        context.openProject(projectName);
        boolean stopped = context.execution().mockServers().stop(projectName);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", projectName);
        root.addProperty("stopped", stopped);
        root.addProperty("running", false);
        String summary = stopped
                ? "Stopped mock server for project '" + projectName + "'."
                : "Mock server was not running for project '" + projectName + "'.";
        return ToolResult.ok(summary, root);
    }
}
