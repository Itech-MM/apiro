package io.github.itech_mm.apiro.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class StdioMcpHost implements McpHost {

    public static final String PROTOCOL_LATEST = "2026-07-28";
    public static final String PROTOCOL_CLASSIC = "2024-11-05";
    private static final int TOOL_LIST_TTL_MS = 60_000;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final ToolRegistry registry;
    private final ToolContext context;
    private final Set<String> cancelledIds = ConcurrentHashMap.newKeySet();

    public StdioMcpHost(ToolRegistry registry, ToolContext context) {
        this.registry = registry;
        this.context = context;
    }

    @Override
    public void serve(InputStream in, PrintStream out, PrintStream err) {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                JsonObject response = handleLine(trimmed, err);
                if (response != null) {
                    writeLine(out, response);
                }
            }
        } catch (IOException error) {
            err.println("apiro-mcp: stdin read error: " + error.getMessage());
        }
    }

    public JsonObject handleLine(String rawLine, PrintStream err) {
        JsonObject request;
        try {
            JsonElement parsed = JsonParser.parseString(rawLine);
            if (!parsed.isJsonObject()) {
                return rpcError(null, -32600, "Invalid Request");
            }
            request = parsed.getAsJsonObject();
        } catch (JsonParseException error) {
            return rpcError(null, -32700, "Parse error");
        }
        JsonElement id = request.has("id") ? request.get("id") : null;
        if (!request.has("method") || !request.get("method").isJsonPrimitive()) {
            return id == null ? null : rpcError(id, -32600, "Invalid Request");
        }
        String method = request.get("method").getAsString();
        JsonObject params = request.has("params") && request.get("params").isJsonObject()
                ? request.getAsJsonObject("params")
                : new JsonObject();
        if (method.startsWith("notifications/")) {
            handleNotification(method, params);
            return null;
        }
        if (id == null) {
            return null;
        }
        return switch (method) {
            case "initialize" -> rpcResult(id, handleInitialize(params));
            case "server/discover" -> rpcResult(id, handleDiscover(params));
            case "ping" -> rpcResult(id, new JsonObject());
            case "tools/list" -> rpcResult(id, handleToolsList());
            case "tools/call" -> handleToolsCall(id, params);
            case "resources/list" -> rpcResult(id, emptyList("resources"));
            case "prompts/list" -> rpcResult(id, emptyList("prompts"));
            default -> rpcError(id, -32601, "Method not found: " + method);
        };
    }

    private void handleNotification(String method, JsonObject params) {
        if (method.equals("notifications/cancelled") && params.has("requestId")) {
            cancelledIds.add(params.get("requestId").toString());
        }
    }

    private JsonObject handleInitialize(JsonObject params) {
        String protocol = params.has("protocolVersion") && params.get("protocolVersion").isJsonPrimitive()
                ? params.get("protocolVersion").getAsString()
                : PROTOCOL_CLASSIC;
        JsonObject result = new JsonObject();
        result.addProperty("protocolVersion", protocol.equals(PROTOCOL_LATEST) ? PROTOCOL_LATEST : PROTOCOL_CLASSIC);
        result.add("capabilities", capabilities());
        result.add("serverInfo", serverInfo());
        return result;
    }

    private JsonObject handleDiscover(JsonObject params) {
        JsonObject result = new JsonObject();
        JsonArray versions = new JsonArray();
        versions.add(PROTOCOL_LATEST);
        versions.add(PROTOCOL_CLASSIC);
        result.add("protocolVersions", versions);
        result.addProperty("protocolVersion", PROTOCOL_LATEST);
        result.add("capabilities", capabilities());
        result.add("serverInfo", serverInfo());
        result.addProperty("profile", registry.profile().name().toLowerCase());
        return result;
    }

    private JsonObject capabilities() {
        JsonObject toolsCap = new JsonObject();
        toolsCap.addProperty("listChanged", false);
        JsonObject caps = new JsonObject();
        caps.add("tools", toolsCap);
        return caps;
    }

    private JsonObject serverInfo() {
        JsonObject info = new JsonObject();
        info.addProperty("name", "apiro-mcp");
        info.addProperty("version", context.serverVersion());
        return info;
    }

    private JsonObject handleToolsList() {
        JsonArray toolsArray = new JsonArray();
        for (McpTool tool : registry.list()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", tool.name());
            entry.addProperty("title", tool.title());
            entry.addProperty("description", tool.description());
            entry.add("inputSchema", tool.inputSchema());
            entry.add("outputSchema", tool.outputSchema());
            JsonObject annotations = new JsonObject();
            annotations.addProperty("readOnlyHint", tool.readOnly());
            annotations.addProperty("destructiveHint", false);
            annotations.addProperty("openWorldHint", !tool.readOnly());
            entry.add("annotations", annotations);
            toolsArray.add(entry);
        }
        JsonObject result = new JsonObject();
        result.add("tools", toolsArray);
        JsonObject cache = new JsonObject();
        cache.addProperty("ttlMs", TOOL_LIST_TTL_MS);
        cache.addProperty("cacheScope", "session");
        result.add("_cache", cache);
        return result;
    }

    private JsonObject handleToolsCall(JsonElement id, JsonObject params) {
        if (!params.has("name") || !params.get("name").isJsonPrimitive()) {
            return rpcError(id, -32602, "Missing required parameter 'name'.");
        }
        String name = params.get("name").getAsString();
        JsonObject args = params.has("arguments") && params.get("arguments").isJsonObject()
                ? params.getAsJsonObject("arguments")
                : new JsonObject();
        if (cancelledIds.remove(id.toString())) {
            return rpcError(id, -32800, "Request cancelled.");
        }
        ToolResult toolResult = registry.call(name, args, context);
        JsonObject contentItem = new JsonObject();
        contentItem.addProperty("type", "text");
        contentItem.addProperty("text", toolResult.text());
        JsonArray content = new JsonArray();
        content.add(contentItem);
        JsonObject payload = new JsonObject();
        payload.add("content", content);
        if (toolResult.structuredContent() != null) {
            payload.add("structuredContent", toolResult.structuredContent());
        }
        payload.addProperty("isError", toolResult.isError());
        return rpcResult(id, payload);
    }

    private static JsonObject emptyList(String key) {
        JsonObject result = new JsonObject();
        result.add(key, new JsonArray());
        return result;
    }

    private static JsonObject rpcResult(JsonElement id, JsonObject result) {
        JsonObject message = new JsonObject();
        message.addProperty("jsonrpc", "2.0");
        message.add("id", id);
        message.add("result", result);
        return message;
    }

    private static JsonObject rpcError(JsonElement id, int code, String message) {
        JsonObject err = new JsonObject();
        err.addProperty("code", code);
        err.addProperty("message", message);
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id == null ? com.google.gson.JsonNull.INSTANCE : id);
        response.add("error", err);
        return response;
    }

    private static void writeLine(PrintStream out, JsonObject message) {
        byte[] bytes = (GSON.toJson(message) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (out) {
            out.write(bytes, 0, bytes.length);
            out.flush();
        }
    }
}
