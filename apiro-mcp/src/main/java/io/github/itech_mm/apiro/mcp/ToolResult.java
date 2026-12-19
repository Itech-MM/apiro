package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonObject;

public record ToolResult(String text, JsonObject structuredContent, boolean isError, McpError error) {

    public static ToolResult ok(String text, JsonObject structuredContent) {
        return new ToolResult(text, structuredContent, false, null);
    }

    public static ToolResult error(McpError error) {
        JsonObject body = new JsonObject();
        body.addProperty("code", error.code());
        body.addProperty("message", error.message());
        body.addProperty("hint", error.hint());
        String summary = error.code() + ": " + error.message()
                + (error.hint() == null || error.hint().isBlank() ? "" : " Hint: " + error.hint());
        return new ToolResult(summary, body, true, error);
    }
}
