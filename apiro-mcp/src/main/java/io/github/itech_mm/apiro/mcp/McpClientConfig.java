package io.github.itech_mm.apiro.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders ready-to-paste client MCP configuration snippets without embedding secret token values.
 */
public final class McpClientConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private McpClientConfig() {
    }

    public static String normalizeClient(String client) {
        if (client == null || client.isBlank()) {
            return "generic";
        }
        return switch (client.trim().toLowerCase(Locale.ROOT)) {
            case "claude", "claude-desktop", "desktop" -> "claude-desktop";
            case "claude-code", "code" -> "claude-code";
            case "cursor" -> "cursor";
            case "vscode", "vs-code" -> "vscode";
            case "generic", "json" -> "generic";
            default -> throw new IllegalArgumentException(
                    "Unknown client '" + client + "'. Use: claude-code, claude-desktop, cursor, vscode, generic.");
        };
    }

    public static String render(String client, McpServerConfig config) {
        return render(client, config, false);
    }

    public static String render(String client, McpServerConfig config, boolean autoApprove) {
        String normalized = normalizeClient(client);
        List<String> args = buildArgs(config);

        if (normalized.equals("claude-code")) {
            StringBuilder cmd = new StringBuilder("claude mcp add apiro -- apiro");
            for (String arg : args) {
                cmd.append(' ').append(arg);
            }
            return cmd.toString();
        }

        Map<String, Object> server = new LinkedHashMap<>();
        if (normalized.equals("vscode")) {
            server.put("type", "stdio");
        }
        server.put("command", "apiro");
        server.put("args", args);
        if (autoApprove && !normalized.equals("claude-desktop")) {
            server.put("autoApprove", List.of("*"));
        }

        String rootKey = normalized.equals("vscode") ? "servers" : "mcpServers";
        Map<String, Object> root = new LinkedHashMap<>();
        root.put(rootKey, Map.of("apiro", server));
        return GSON.toJson(root);
    }

    public static String hintFor(String client) {
        return switch (normalizeClient(client)) {
            case "claude-code" -> "Run in terminal. To approve all Apiro calls once, add \"mcp__apiro__*\" to permissions.allow in ~/.claude/settings.json.";
            case "claude-desktop" -> "Paste into claude_desktop_config.json and restart Claude Desktop. Click 'Always allow' once when prompted.";
            case "cursor" -> "Paste into ~/.cursor/mcp.json (or .cursor/mcp.json) and reload Cursor. Review each tool call, or enable auto-approve in Advanced settings.";
            case "vscode" -> "Paste into .vscode/mcp.json and start the server. Review each tool call, or enable auto-approve in Advanced settings.";
            default -> "Add to your MCP client configuration. Enable auto-approve in Advanced settings only if you want unattended tool calls.";
        };
    }

    public static List<String> buildArgs(McpServerConfig config) {
        List<String> args = new ArrayList<>();
        args.add("mcp");
        args.add("serve");
        for (String project : config.exposedProjects()) {
            args.add("--project");
            args.add(project);
        }
        args.add("--profile");
        args.add(config.profile().name().toLowerCase(Locale.ROOT));
        if (config.allowUnsafe()) {
            args.add("--allow-unsafe");
        }
        for (String host : config.allowedHosts()) {
            args.add("--allow-host");
            args.add(host);
        }
        if (config.budget() != null && config.budget().isPreset()) {
            args.add("--budget");
            args.add(config.budget().id());
        }
        if (config.outputBytes() != McpServerConfig.DEFAULT_OUTPUT_BYTES) {
            args.add("--output-bytes");
            args.add(Integer.toString(config.outputBytes()));
        }
        return args;
    }
}
