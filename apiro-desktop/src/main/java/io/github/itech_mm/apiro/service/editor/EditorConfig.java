package io.github.itech_mm.apiro.service.editor;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public record EditorConfig(
        int version,
        String fontFamily,
        double fontSize,
        int tabSize,
        boolean insertSpaces,
        boolean showLineNumbers,
        boolean highlightCurrentLine,
        Map<String, String> colors,
        Map<String, LanguageConfig> languages) {

    public static final int CURRENT_VERSION = 1;
    public static final double DEFAULT_FONT_SIZE = 13.0;
    public static final int DEFAULT_TAB_SIZE = 2;

    public static final List<String> FORMATTER_CHOICES = List.of("auto", "json", "xml", "brace", "none");

    public static final List<ColorToken> COLOR_TOKENS = List.of(
            new ColorToken("token-keyword", "Keyword"),
            new ColorToken("token-keyword-control", "Control Keyword"),
            new ColorToken("token-string", "String"),
            new ColorToken("token-string-escape", "String Escape"),
            new ColorToken("token-number", "Number"),
            new ColorToken("token-comment", "Comment"),
            new ColorToken("token-type", "Type"),
            new ColorToken("token-function", "Function"),
            new ColorToken("token-variable", "Variable"),
            new ColorToken("token-constant", "Constant"),
            new ColorToken("token-operator", "Operator"),
            new ColorToken("token-punctuation", "Punctuation"),
            new ColorToken("token-tag", "Tag"),
            new ColorToken("token-attribute", "Attribute"),
            new ColorToken("token-invalid", "Invalid"),
            new ColorToken("background", "Editor Background"),
            new ColorToken("foreground", "Editor Foreground"),
            new ColorToken("caret", "Caret"),
            new ColorToken("selection", "Selection"),
            new ColorToken("current-line", "Current Line"),
            new ColorToken("line-number", "Line Number"));

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final Pattern HEX_OR_RGBA = Pattern.compile(
            "^(?:#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})|rgba?\\(\\s*\\d{1,3}\\s*,\\s*\\d{1,3}\\s*,\\s*\\d{1,3}(?:\\s*,\\s*(?:0|1|0?\\.\\d+))?\\s*\\))$");

    public record ColorToken(String key, String label) {
    }

    public record LanguageConfig(
            String formatter,
            Integer tabSize,
            Boolean insertSpaces,
            List<String> keywords) {

        public static final LanguageConfig EMPTY = new LanguageConfig("auto", null, null, List.of());

        public LanguageConfig {
            String normalizedFormatter = formatter == null || formatter.isBlank()
                    ? "auto"
                    : formatter.trim().toLowerCase(Locale.ROOT);
            formatter = FORMATTER_CHOICES.contains(normalizedFormatter) ? normalizedFormatter : "auto";
            if (tabSize != null) {
                tabSize = Math.max(1, Math.min(16, tabSize));
            }
            keywords = normalizeKeywords(keywords);
        }

        public boolean isEmpty() {
            return "auto".equals(formatter) && tabSize == null && insertSpaces == null && keywords.isEmpty();
        }
    }

    public EditorConfig {
        version = version <= 0 ? CURRENT_VERSION : version;
        fontFamily = fontFamily == null ? "" : fontFamily.trim();
        fontSize = fontSize <= 0 ? DEFAULT_FONT_SIZE : Math.max(9.0, Math.min(32.0, fontSize));
        tabSize = tabSize <= 0 ? DEFAULT_TAB_SIZE : Math.max(1, Math.min(16, tabSize));
        Map<String, String> cleanColors = new LinkedHashMap<>();
        if (colors != null) {
            colors.forEach((key, value) -> {
                if (key == null || value == null) {
                    return;
                }
                String k = key.trim().toLowerCase(Locale.ROOT);
                String v = value.trim();
                if (!k.isEmpty() && !v.isEmpty()) {
                    cleanColors.put(k, v);
                }
            });
        }
        colors = Collections.unmodifiableMap(cleanColors);

        Map<String, LanguageConfig> cleanLanguages = new LinkedHashMap<>();
        if (languages != null) {
            languages.forEach((key, value) -> {
                if (key == null || value == null) {
                    return;
                }
                String id = key.trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty() && !value.isEmpty()) {
                    cleanLanguages.put(id, value);
                }
            });
        }
        languages = Collections.unmodifiableMap(cleanLanguages);
    }

    public static EditorConfig defaults() {
        return new EditorConfig(
                CURRENT_VERSION,
                "",
                DEFAULT_FONT_SIZE,
                DEFAULT_TAB_SIZE,
                true,
                true,
                false,
                Map.of(),
                Map.of());
    }

    public LanguageConfig language(String languageId) {
        if (languageId == null || languageId.isBlank()) {
            return LanguageConfig.EMPTY;
        }
        return languages.getOrDefault(languageId.trim().toLowerCase(Locale.ROOT), LanguageConfig.EMPTY);
    }

    public int effectiveTabSize(String languageId) {
        Integer override = language(languageId).tabSize();
        return override != null ? override : tabSize;
    }

    public boolean effectiveInsertSpaces(String languageId) {
        Boolean override = language(languageId).insertSpaces();
        return override != null ? override : insertSpaces;
    }

    public String effectiveFormatter(String languageId) {
        return language(languageId).formatter();
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static EditorConfig fromJson(String json) {
        if (json == null || json.isBlank()) {
            return defaults();
        }
        JsonElement element = JsonParser.parseString(json);
        if (!element.isJsonObject()) {
            throw new JsonParseException("Editor config JSON must be an object");
        }
        JsonObject obj = element.getAsJsonObject();
        EditorConfig parsed = GSON.fromJson(obj, EditorConfig.class);
        if (parsed == null) {
            throw new JsonParseException("Editor config JSON is empty");
        }
        EditorConfig def = defaults();
        boolean insertSpaces = hasNonNull(obj, "insertSpaces") ? parsed.insertSpaces() : def.insertSpaces();
        boolean showLineNumbers = hasNonNull(obj, "showLineNumbers") ? parsed.showLineNumbers() : def.showLineNumbers();
        boolean highlightCurrentLine = hasNonNull(obj, "highlightCurrentLine")
                ? parsed.highlightCurrentLine()
                : def.highlightCurrentLine();
        return new EditorConfig(
                parsed.version(),
                parsed.fontFamily(),
                parsed.fontSize(),
                parsed.tabSize(),
                insertSpaces,
                showLineNumbers,
                highlightCurrentLine,
                parsed.colors(),
                parsed.languages());
    }

    private static boolean hasNonNull(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull();
    }

    public static String validate(EditorConfig config, Set<String> validTokens) {
        if (config == null) {
            return "Configuration is empty";
        }
        if (config.fontSize() < 9.0 || config.fontSize() > 32.0) {
            return "Font size must be between 9 and 32";
        }
        if (config.tabSize() < 1 || config.tabSize() > 16) {
            return "Tab size must be between 1 and 16";
        }
        for (Map.Entry<String, String> entry : config.colors().entrySet()) {
            if (validTokens != null && !validTokens.isEmpty() && !validTokens.contains(entry.getKey())) {
                return "Unknown color token: " + entry.getKey();
            }
            if (!isValidColor(entry.getValue())) {
                return "Invalid color for '" + entry.getKey() + "': " + entry.getValue();
            }
        }
        return "";
    }

    public static boolean isValidColor(String value) {
        return value != null && HEX_OR_RGBA.matcher(value.trim()).matches();
    }

    public static List<String> parseKeywords(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String[] parts = raw.split("[,\\s]+");
        List<String> list = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return normalizeKeywords(list);
    }

    private static List<String> normalizeKeywords(List<String> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String word : source) {
            if (word == null) {
                continue;
            }
            String trimmed = word.trim();
            if (!trimmed.isEmpty()) {
                seen.add(trimmed);
            }
        }
        return List.copyOf(seen);
    }
}
