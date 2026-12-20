package io.github.itech_mm.apiro.ui.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_framework.code_editor.language.LanguageRegistry;
import io.github.itech_framework.code_editor.language.template.TemplateLanguages;
import io.github.itech_framework.code_editor.language.template.TemplateLoader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class McpAuditLogLanguage {

    public static final String ID = "apiro-mcp-log";

    private static final String RESOURCE = "/languages/apiro-mcp-log.json";
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static boolean registered;

    private McpAuditLogLanguage() {
    }

    public static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }
        try (InputStream in = McpAuditLogLanguage.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + RESOURCE);
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            LanguageRegistry.getDefault().register(TemplateLanguages.fromTemplate(TemplateLoader.load(RESOURCE, json)));
            registered = true;
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read " + RESOURCE, error);
        }
    }

    public static String formatEntries(List<JsonObject> entries, String projectKey) {
        if (entries == null || entries.isEmpty()) {
            return "No MCP calls recorded for '" + projectKey + "' yet.";
        }
        int toolWidth = 0;
        for (JsonObject entry : entries) {
            toolWidth = Math.max(toolWidth, str(entry, "tool").length());
        }
        toolWidth = Math.min(Math.max(toolWidth, 16), 34);
        StringBuilder out = new StringBuilder();
        out.append("# ").append(entries.size()).append(" MCP audit entry(s) for ").append(projectKey).append('\n');
        for (JsonObject obj : entries) {
            String time = formatTimestamp(str(obj, "timestamp"));
            String decision = bracket(str(obj, "decision"), "UNKNOWN");
            String outcome = bracket(str(obj, "outcome"), "UNKNOWN");
            String tool = str(obj, "tool");
            if (tool.isEmpty()) {
                tool = "unknown_tool";
            }
            String env = str(obj, "environment");
            long duration = num(obj, "durationMillis");
            String code = str(obj, "code");
            List<String> items = stringList(obj, "itemIds");
            String clientName = str(obj, "clientName");
            String clientVersion = str(obj, "clientVersion");

            out.append(time)
                    .append("  ")
                    .append(pad(decision, 10))
                    .append(' ')
                    .append(pad(outcome, 10))
                    .append(' ')
                    .append(pad(tool, toolWidth));
            if (!env.isEmpty()) {
                out.append("  @").append(env);
            }
            if (duration > 0 || (obj.has("durationMillis") && obj.get("durationMillis").isJsonPrimitive())) {
                out.append("  ").append(duration).append(" ms");
            }
            if (!code.isEmpty() && !"OK".equalsIgnoreCase(code)) {
                out.append("  code=").append(code);
            }
            if (!items.isEmpty()) {
                out.append("  #").append(String.join(",", items));
            }
            if (!clientName.isEmpty()) {
                out.append("  (").append(clientName);
                if (!clientVersion.isEmpty()) {
                    out.append(' ').append(clientVersion);
                }
                out.append(')');
            }
            out.append('\n');
        }
        return out.toString().stripTrailing();
    }

    public static String formatJson(List<JsonObject> entries) {
        if (entries == null || entries.isEmpty()) {
            return "[]";
        }
        JsonArray array = new JsonArray();
        for (JsonObject entry : entries) {
            array.add(entry);
        }
        return PRETTY_GSON.toJson(array);
    }

    private static String formatTimestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return "0000-00-00 00:00:00Z";
        }
        return raw.trim().replace('T', ' ');
    }

    private static String bracket(String raw, String fallback) {
        String value = (raw == null || raw.isBlank()) ? fallback : raw.trim().toUpperCase(Locale.ROOT);
        return "[" + value + "]";
    }

    private static String pad(String text, int width) {
        if (text.length() >= width) {
            return text;
        }
        return text + " ".repeat(width - text.length());
    }

    private static String str(JsonObject obj, String key) {
        return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString().trim() : "";
    }

    private static long num(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return 0;
        }
        try {
            return Math.max(0, obj.get(key).getAsLong());
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static List<String> stringList(JsonObject obj, String key) {
        List<String> list = new ArrayList<>();
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonArray()) {
            return list;
        }
        for (JsonElement element : obj.getAsJsonArray(key)) {
            if (element != null && element.isJsonPrimitive()) {
                String value = element.getAsString().trim();
                if (!value.isEmpty()) {
                    list.add(value);
                }
            }
        }
        return list;
    }
}
