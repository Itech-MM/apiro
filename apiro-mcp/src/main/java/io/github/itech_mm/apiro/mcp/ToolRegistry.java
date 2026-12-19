package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.policy.Decision;
import io.github.itech_mm.apiro.mcp.policy.ToolCall;
import io.github.itech_mm.apiro.service.workspace.WorkspaceException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ToolRegistry {

    private final Map<String, McpTool> tools;
    private final Profile profile;

    public ToolRegistry(List<McpTool> candidates, Profile profile) {
        this.profile = profile == null ? Profile.TEST : profile;
        Map<String, McpTool> ordered = new LinkedHashMap<>();
        candidates.stream()
                .filter(tool -> this.profile.includes(tool.level()))
                .sorted(Comparator.comparing(McpTool::name))
                .forEach(tool -> ordered.put(tool.name(), tool));
        this.tools = Map.copyOf(ordered);
    }

    public Profile profile() {
        return profile;
    }

    public List<McpTool> list() {
        return tools.values().stream()
                .sorted(Comparator.comparing(McpTool::name))
                .toList();
    }

    public ToolResult call(String name, JsonObject args, ToolContext context) {
        McpTool tool = tools.get(name);
        if (tool == null) {
            return ToolResult.error(McpError.notFound(
                    "Unknown or unavailable tool '" + name + "'.",
                    "Call tools/list to see tools enabled for profile '" + profile.name().toLowerCase() + "'."));
        }
        JsonObject safeArgs = args == null ? new JsonObject() : args;
        String project = stringArg(safeArgs, "project");
        String environment = stringArg(safeArgs, "environment");
        Decision decision = context.policy().check(
                new ToolCall(tool.name(), tool.level(), project, environment, null, null, Map.of()),
                context.policyContext());
        if (!decision.allowed()) {
            return ToolResult.error(new McpError(decision.code(), decision.message(), decision.hint()));
        }
        try {
            return tool.execute(safeArgs, context);
        } catch (McpException error) {
            return ToolResult.error(error.error());
        } catch (WorkspaceException error) {
            return ToolResult.error(McpError.notFound(
                    error.getMessage(),
                    "Check the project and item ids using apiro_list_projects, apiro_list_requests, or apiro_list_scenarios."));
        } catch (IllegalArgumentException error) {
            return ToolResult.error(McpError.validation(
                    error.getMessage() == null ? "Invalid arguments." : error.getMessage(),
                    "Review the tool inputSchema and retry with valid arguments."));
        } catch (Exception error) {
            return ToolResult.error(McpError.internal(
                    "Unexpected server error.",
                    "Check stderr logs for details."));
        }
    }

    private static String stringArg(JsonObject args, String key) {
        if (!args.has(key) || args.get(key).isJsonNull() || !args.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = args.get(key).getAsString();
        return value.isBlank() ? null : value;
    }
}
