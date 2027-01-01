package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.license.Feature;

public interface McpTool {

    String name();

    String title();

    String description();

    Level level();

    boolean readOnly();

    default boolean idempotent() {
        return readOnly();
    }

    default boolean openWorld() {
        return false;
    }

    default Feature requiredFeature() {
        return switch (level()) {
            case AUTHOR -> Feature.MCP_PROPOSALS;
            case MOCK -> Feature.MCP_MOCK;
            case EXECUTE -> readOnly() ? Feature.MCP_SERVER : Feature.MCP_EXECUTE;
            default -> Feature.MCP_SERVER;
        };
    }

    JsonObject inputSchema();

    JsonObject outputSchema();

    ToolResult execute(JsonObject args, ToolContext context);
}
