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
        return level() == Level.AUTHOR ? Feature.MCP_PROPOSALS : Feature.MCP_SERVER;
    }

    JsonObject inputSchema();

    JsonObject outputSchema();

    ToolResult execute(JsonObject args, ToolContext context);
}
