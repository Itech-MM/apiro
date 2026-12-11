package io.github.itech_mm.apiro.ui.component;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Pure model/builder for rendering an interactive JSON tree with exact JSONPath expressions and copyable values.
 */
public final class JsonPathTreeBuilder {
    public enum ValueKind {
        OBJECT,
        ARRAY,
        STRING,
        NUMBER,
        BOOLEAN,
        NULL
    }

    public record JsonNodeItem(
            String keyLabel,
            String valuePreview,
            String rawValue,
            String jsonPath,
            ValueKind kind,
            List<JsonNodeItem> children) {
        public JsonNodeItem {
            keyLabel = keyLabel == null ? "" : keyLabel;
            valuePreview = valuePreview == null ? "" : valuePreview;
            rawValue = rawValue == null ? "" : rawValue;
            jsonPath = jsonPath == null || jsonPath.isBlank() ? "$" : jsonPath;
            kind = kind == null ? ValueKind.NULL : kind;
            children = children == null ? List.of() : List.copyOf(children);
        }

        public boolean isContainer() {
            return kind == ValueKind.OBJECT || kind == ValueKind.ARRAY;
        }
    }

    private static final Pattern SIMPLE_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final int MAX_PREVIEW_CHARS = 140;

    private JsonPathTreeBuilder() {
    }

    public static Optional<JsonNodeItem> tryBuild(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        String trimmed = json.stripLeading();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return Optional.empty();
        }
        try {
            JsonElement parsed = JsonParser.parseString(trimmed);
            if (!parsed.isJsonObject() && !parsed.isJsonArray()) {
                return Optional.empty();
            }
            return Optional.of(buildNode("$", "$", parsed));
        } catch (JsonParseException error) {
            return Optional.empty();
        }
    }

    public static String childPath(String parentPath, String propertyKey) {
        String prefix = parentPath == null || parentPath.isBlank() ? "$" : parentPath;
        if (propertyKey != null && SIMPLE_KEY.matcher(propertyKey).matches()) {
            return prefix + "." + propertyKey;
        }
        String escaped = propertyKey == null ? "" : propertyKey.replace("\\", "\\\\").replace("'", "\\'");
        return prefix + "['" + escaped + "']";
    }

    public static String arrayChildPath(String parentPath, int index) {
        String prefix = parentPath == null || parentPath.isBlank() ? "$" : parentPath;
        return prefix + "[" + index + "]";
    }

    /** Produces a clean default environment-variable name from a JSON key or JSONPath. */
    public static String suggestedVarName(JsonNodeItem item) {
        if (item == null) {
            return "captured_value";
        }
        String raw = item.keyLabel();
        if (raw.startsWith("[") || raw.equals("$")) {
            raw = "captured_value";
        }
        String sanitized = raw.trim().replaceAll("[^A-Za-z0-9_]+", "_").replaceAll("^_+|_+$", "");
        if (sanitized.isEmpty() || Character.isDigit(sanitized.charAt(0))) {
            sanitized = "var_" + sanitized;
        }
        return sanitized.toLowerCase(Locale.ROOT);
    }

    public static Optional<JsonNodeItem> filterTree(JsonNodeItem node, String query) {
        if (node == null) {
            return Optional.empty();
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return Optional.of(node);
        }
        boolean selfMatches = node.keyLabel().toLowerCase(Locale.ROOT).contains(q)
                || (!node.isContainer() && node.rawValue().toLowerCase(Locale.ROOT).contains(q))
                || node.jsonPath().toLowerCase(Locale.ROOT).contains(q);
        if (!node.isContainer()) {
            return selfMatches ? Optional.of(node) : Optional.empty();
        }
        if (selfMatches && !"$".equals(node.keyLabel())) {
            return Optional.of(node);
        }
        List<JsonNodeItem> matchedChildren = new ArrayList<>();
        for (JsonNodeItem child : node.children()) {
            filterTree(child, q).ifPresent(matchedChildren::add);
        }
        if (matchedChildren.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new JsonNodeItem(
                node.keyLabel(),
                node.valuePreview(),
                node.rawValue(),
                node.jsonPath(),
                node.kind(),
                matchedChildren));
    }

    private static JsonNodeItem buildNode(String keyLabel, String path, JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return new JsonNodeItem(keyLabel, "null", "null", path, ValueKind.NULL, List.of());
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            List<JsonNodeItem> children = new ArrayList<>(obj.size());
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String k = entry.getKey();
                children.add(buildNode(k, childPath(path, k), entry.getValue()));
            }
            String preview = "{" + children.size() + (children.size() == 1 ? " key}" : " keys}");
            return new JsonNodeItem(keyLabel, preview, obj.toString(), path, ValueKind.OBJECT, children);
        }
        if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            List<JsonNodeItem> children = new ArrayList<>(arr.size());
            for (int i = 0; i < arr.size(); i++) {
                children.add(buildNode("[" + i + "]", arrayChildPath(path, i), arr.get(i)));
            }
            String preview = "[" + children.size() + (children.size() == 1 ? " item]" : " items]");
            return new JsonNodeItem(keyLabel, preview, arr.toString(), path, ValueKind.ARRAY, children);
        }
        JsonPrimitive prim = element.getAsJsonPrimitive();
        if (prim.isBoolean()) {
            String raw = Boolean.toString(prim.getAsBoolean());
            return new JsonNodeItem(keyLabel, raw, raw, path, ValueKind.BOOLEAN, List.of());
        }
        if (prim.isNumber()) {
            String raw = prim.getAsString();
            return new JsonNodeItem(keyLabel, raw, raw, path, ValueKind.NUMBER, List.of());
        }
        String raw = prim.getAsString();
        String preview = "\"" + truncate(raw.replace('\n', ' ').replace('\r', ' ')) + "\"";
        return new JsonNodeItem(keyLabel, preview, raw, path, ValueKind.STRING, List.of());
    }

    private static String truncate(String value) {
        if (value.length() <= MAX_PREVIEW_CHARS) {
            return value;
        }
        return value.substring(0, MAX_PREVIEW_CHARS - 3) + "...";
    }
}
