package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonObject;

public interface McpTool {

    String name();

    String title();

    String description();

    Level level();

    boolean readOnly();

    JsonObject inputSchema();

    JsonObject outputSchema();

    ToolResult execute(JsonObject args, ToolContext context);
}
