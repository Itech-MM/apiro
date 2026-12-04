package io.github.itech_mm.apiro.service.theme;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class IconPackJson {
    private static final Pattern ICON_KEY = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    public record Parsed(IconPackDefinition iconPack, List<String> warnings) {
        public Parsed {
            warnings = List.copyOf(warnings);
        }
    }

    private IconPackJson() {
    }

    public static Parsed parse(String json, boolean builtin) {
        return parse(json, null, null, builtin);
    }

    public static Parsed parse(String json, String fallbackId, String fallbackName, boolean builtin) {
        JsonObject root = rootObject(json);
        List<String> warnings = new ArrayList<>();
        String id = textOrFallback(root, "id", fallbackId);
        String name = textOrFallback(root, "name", fallbackName);
        Map<String, String> icons = icons(root, warnings);
        return new Parsed(new IconPackDefinition(id, name, icons, builtin), warnings);
    }

    private static JsonObject rootObject(String json) {
        try {
            JsonElement element = JsonParser.parseString(json == null ? "" : json);
            if (!element.isJsonObject()) {
                throw new ThemeException("Icon pack file must contain a JSON object");
            }
            return element.getAsJsonObject();
        } catch (JsonParseException error) {
            throw new ThemeException("Icon pack file is not valid JSON: " + error.getMessage(), error);
        }
    }

    private static String textOrFallback(JsonObject root, String field, String fallback) {
        JsonElement element = root.get(field);
        if (element == null || element.isJsonNull()) {
            if (fallback != null && !fallback.isBlank()) {
                return fallback;
            }
            throw new ThemeException("Icon pack field \"" + field + "\" is required and must be text");
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new ThemeException("Icon pack field \"" + field + "\" is required and must be text");
        }
        return element.getAsString().trim();
    }

    private static Map<String, String> icons(JsonObject root, List<String> warnings) {
        JsonElement element = root.get("icons");
        Map<String, String> icons = new LinkedHashMap<>();
        if (element == null || element.isJsonNull()) {
            return icons;
        }
        if (!element.isJsonObject()) {
            warnings.add("\"icons\" ignored: expected an object");
            return icons;
        }
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            if (!ICON_KEY.matcher(key).matches()) {
                warnings.add("icon \"" + key + "\" skipped: invalid name");
            } else if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                warnings.add("icon \"" + key + "\" skipped: path must be text");
            } else {
                String svgPath = value.getAsString().trim();
                if (!IconPathValidator.valid(svgPath)) {
                    warnings.add("icon \"" + key + "\" skipped: invalid SVG path");
                } else {
                    icons.put(key, svgPath);
                }
            }
        }
        return icons;
    }
}
