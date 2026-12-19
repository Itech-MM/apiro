package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.MockServerManager;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import java.io.IOException;
import java.util.List;

public final class MockStartTool implements McpTool {

    @Override
    public String name() {
        return "apiro_mock_start";
    }

    @Override
    public String title() {
        return "Start local mock server";
    }

    @Override
    public String description() {
        return "Start a loopback-only (127.0.0.1) HTTP mock server for a project using its mock rules.";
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
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("environment", Schemas.string("Optional environment name or id for resolving variables."));
        props.add("port", Schemas.integer("Optional loopback port (0 to choose a free port automatically)."));
        props.add("cors", Schemas.bool("Enable permissive CORS headers for local frontend development (default true)."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("running", Schemas.bool("Whether the mock server is running."));
        props.add("host", Schemas.string("Loopback bind host (always 127.0.0.1)."));
        props.add("port", Schemas.integer("Bound TCP port."));
        props.add("baseUrl", Schemas.string("Mock server base URL."));
        props.add("ruleCount", Schemas.integer("Enabled mock rule count."));
        props.add("rules", Schemas.array("Enabled mock rules."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String envRef = Schemas.str(args, "environment");
        String envId = "";
        if (envRef != null && !envRef.isBlank()) {
            Environment env = context.workspace().findEnvironment(project, envRef);
            envId = env.id();
        } else {
            envId = OutputSupport.defaultEnvId(project, opened.opened().state());
        }
        Integer requestedPort = Schemas.intArg(args, "port");
        int port = requestedPort == null ? 0 : requestedPort;
        if (port < 0 || port > 65535) {
            throw new McpException(McpError.validation(
                    "Invalid port " + port + ". Must be between 0 and 65535.",
                    "Pass port 0 to let the OS select an available loopback port."));
        }
        boolean cors = ExecuteSupport.boolArg(args, "cors", true);
        MockServerManager.Status status;
        try {
            status = context.execution().mockServers().start(opened.name(), project, envId, port, cors);
        } catch (IOException error) {
            throw new McpException(new McpError(
                    "INTERNAL",
                    "Failed to start mock server on 127.0.0.1:" + port + ": " + error.getMessage(),
                    "Retry with port 0 to select a free port automatically."));
        }

        JsonArray rules = new JsonArray();
        for (MockRule rule : project.mocks()) {
            if (!rule.enabled()) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", rule.id());
            item.addProperty("name", rule.name());
            item.addProperty("method", rule.match().method() == null ? "*" : rule.match().method().name());
            item.addProperty("path", rule.match().path());
            item.addProperty("priority", rule.priority());
            rules.add(item);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", opened.name());
        root.addProperty("running", status.running());
        root.addProperty("host", status.host());
        root.addProperty("port", status.port());
        root.addProperty("baseUrl", status.baseUrl());
        root.addProperty("ruleCount", status.ruleCount());
        root.add("rules", rules);
        String summary = "Mock server running at " + status.baseUrl()
                + " with " + status.ruleCount() + " enabled rule(s).";
        return ToolResult.ok(summary, root);
    }
}
