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
import java.util.regex.Pattern;

public final class ThemeJson {
    private static final Pattern PACK_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public record Parsed(ThemeDefinition theme, List<String> warnings) {
        public Parsed {
            warnings = List.copyOf(warnings);
        }
    }

    private ThemeJson() {
    }

    public static Parsed parse(String json, boolean builtin) {
        return parse(json, null, null, null, builtin);
    }

    public static Parsed parse(String json, String fallbackId, String fallbackName, ThemeBase fallbackBase,
                               boolean builtin) {
        JsonObject root = rootObject(json);
        List<String> warnings = new ArrayList<>();
        String id = textOrFallback(root, "id", fallbackId);
        String name = textOrFallback(root, "name", fallbackName);
        ThemeBase base = baseOrFallback(root, fallbackBase);
        Map<String, String> ui = section(root, "ui", true, warnings);
        Map<String, String> editor = section(root, "editor", false, warnings);
        ThemeFonts fonts = fonts(root, warnings);
        String iconPack = optionalId(root, "iconPack", warnings);
        String editorBase = optionalText(root, "editorBase", warnings);
        ThemeDefinition theme = new ThemeDefinition(id, name, base, editorBase, ui, editor, fonts, iconPack, builtin);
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
        if (!theme.fonts().empty()) {
            JsonObject fonts = new JsonObject();
            if (theme.fonts().hasUi()) {
                fonts.addProperty("ui", theme.fonts().ui());
            }
            if (theme.fonts().hasMono()) {
                fonts.addProperty("mono", theme.fonts().mono());
            }
            root.add("fonts", fonts);
        }
        if (!theme.iconPack().isEmpty()) {
            root.addProperty("iconPack", theme.iconPack());
        }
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

    private static String textOrFallback(JsonObject root, String field, String fallback) {
        JsonElement element = root.get(field);
        if (element == null || element.isJsonNull()) {
            if (fallback != null && !fallback.isBlank()) {
                return fallback;
            }
            throw new ThemeException("Theme field \"" + field + "\" is required and must be text");
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new ThemeException("Theme field \"" + field + "\" is required and must be text");
        }
        return element.getAsString();
    }

    private static ThemeBase baseOrFallback(JsonObject root, ThemeBase fallback) {
        JsonElement element = root.get("base");
        if (element == null || element.isJsonNull()) {
            if (fallback != null) {
                return fallback;
            }
            throw new ThemeException("Theme field \"base\" is required and must be text");
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new ThemeException("Theme field \"base\" is required and must be text");
        }
        return ThemeBase.parse(element.getAsString());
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

    private static String optionalId(JsonObject root, String field, List<String> warnings) {
        JsonElement element = root.get(field);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            warnings.add("\"" + field + "\" ignored: expected text id");
            return "";
        }
        String text = element.getAsString().trim();
        if (!PACK_ID.matcher(text).matches()) {
            warnings.add("\"" + field + "\" ignored: invalid icon pack id");
            return "";
        }
        return text;
    }

    private static ThemeFonts fonts(JsonObject root, List<String> warnings) {
        JsonElement element = root.get("fonts");
        if (element == null || element.isJsonNull()) {
            return ThemeFonts.EMPTY;
        }
        if (!element.isJsonObject()) {
            warnings.add("\"fonts\" ignored: expected an object");
            return ThemeFonts.EMPTY;
        }
        JsonObject object = element.getAsJsonObject();
        String ui = fontValue(object, "ui", warnings);
        String mono = fontValue(object, "mono", warnings);
        for (String key : object.keySet()) {
            if (!key.equals("ui") && !key.equals("mono")) {
                warnings.add("fonts \"" + key + "\" ignored: unknown key");
            }
        }
        return new ThemeFonts(ui, mono);
    }

    private static String fontValue(JsonObject object, String key, List<String> warnings) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return "";
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            warnings.add("fonts \"" + key + "\" skipped: value must be text");
            return "";
        }
        String text = value.getAsString().trim();
        if (!ThemeValidator.validFontFamily(text)) {
            warnings.add("fonts \"" + key + "\" skipped: invalid font family name");
            return "";
        }
        return text;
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
