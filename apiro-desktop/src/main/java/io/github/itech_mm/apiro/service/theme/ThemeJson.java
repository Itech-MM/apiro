package io.github.itech_mm.apiro.service.theme;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ThemeJson {

    public record Parsed(ThemeDefinition theme, List<String> warnings) {

        public Parsed {
            warnings = List.copyOf(warnings);
        }
    }

    private ThemeJson() {
    }

    public static Parsed parse(String json, boolean builtin) {
        JsonObject root = rootObject(json);
        List<String> warnings = new ArrayList<>();
        String id = requiredText(root, "id");
        String name = requiredText(root, "name");
        ThemeBase base = ThemeBase.parse(requiredText(root, "base"));
        Map<String, String> ui = section(root, "ui", true, warnings);
        Map<String, String> editor = section(root, "editor", false, warnings);
        String editorBase = optionalText(root, "editorBase", warnings);
        ThemeDefinition theme = new ThemeDefinition(id, name, base, editorBase, ui, editor, builtin);
        return new Parsed(theme, warnings);
    }

    public static String toJson(ThemeDefinition theme) {
        JsonObject root = new JsonObject();
        root.addProperty("id", theme.id());
        root.addProperty("name", theme.name());
        root.addProperty("base", theme.base().id());
        root.addProperty("editorBase", theme.editorBase());
        root.add("ui", object(theme.ui()));
        root.add("editor", object(theme.editor()));
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
    }

    private static JsonObject object(Map<String, String> entries) {
        JsonObject object = new JsonObject();
        entries.forEach(object::addProperty);
        return object;
    }

    private static JsonObject rootObject(String json) {
        try {
            JsonElement element = JsonParser.parseString(json == null ? "" : json);
            if (!element.isJsonObject()) {
                throw new ThemeException("Theme file must contain a JSON object");
            }
            return element.getAsJsonObject();
        } catch (JsonParseException error) {
            throw new ThemeException("Theme file is not valid JSON: " + error.getMessage(), error);
        }
    }

    private static String requiredText(JsonObject root, String field) {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new ThemeException("Theme field \"" + field + "\" is required and must be text");
        }
        return element.getAsString();
    }

    private static String optionalText(JsonObject root, String field, List<String> warnings) {
        JsonElement element = root.get(field);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || !ThemeValidator.validEditorKey(element.getAsString())) {
            warnings.add("\"" + field + "\" ignored: expected a stock editor theme id");
            return null;
        }
        return element.getAsString();
    }

    private static Map<String, String> section(JsonObject root, String field, boolean ui, List<String> warnings) {
        Map<String, String> entries = new LinkedHashMap<>();
        JsonElement element = root.get(field);
        if (element == null || element.isJsonNull()) {
            return entries;
        }
        if (!element.isJsonObject()) {
            warnings.add("\"" + field + "\" ignored: expected an object");
            return entries;
        }
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            boolean validKey = ui ? ThemeValidator.validUiKey(key) : ThemeValidator.validEditorKey(key);
            if (!validKey) {
                warnings.add(field + " \"" + key + "\" skipped: invalid name");
            } else if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                warnings.add(field + " \"" + key + "\" skipped: value must be text");
            } else if (!(ui ? ThemeValidator.validUiValue(value.getAsString().trim())
                    : ThemeValidator.validColor(value.getAsString()))) {
                warnings.add(field + " \"" + key + "\" skipped: \"" + value.getAsString() + "\" is not a color");
            } else {
                entries.put(key, value.getAsString().trim());
            }
        }
        return entries;
    }
}
