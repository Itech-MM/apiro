package io.github.itech_mm.apiro.service.plugin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.service.plugin.PluginManifest.FontContribution;
import io.github.itech_mm.apiro.service.plugin.PluginManifest.IconPackContribution;
import io.github.itech_mm.apiro.service.plugin.PluginManifest.ThemeContribution;
import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PluginManifestJson {
    public record Parsed(PluginManifest manifest, List<String> warnings) {
        public Parsed {
            warnings = List.copyOf(warnings);
        }
    }

    private PluginManifestJson() {
    }

    public static Parsed parse(String json) {
        JsonObject root = rootObject(json);
        List<String> warnings = new ArrayList<>();
        String id = requiredText(root, "id");
        String name = requiredText(root, "name");
        String version = requiredText(root, "version");
        String apiro = optionalText(root, "apiro", warnings);
        JsonObject contributes = contributesObject(root, warnings);
        List<ThemeContribution> themes = parseThemes(contributes, warnings);
        List<FontContribution> fonts = parseFonts(contributes, warnings);
        List<IconPackContribution> iconPacks = parseIconPacks(contributes, warnings);
        return new Parsed(new PluginManifest(id, name, version, apiro, themes, fonts, iconPacks), warnings);
    }

    private static JsonObject contributesObject(JsonObject root, List<String> warnings) {
        JsonElement contributesElement = root.get("contributes");
        if (contributesElement == null || contributesElement.isJsonNull()) {
            return null;
        }
        if (!contributesElement.isJsonObject()) {
            warnings.add("\"contributes\" ignored: expected an object");
            return null;
        }
        return contributesElement.getAsJsonObject();
    }

    private static List<ThemeContribution> parseThemes(JsonObject contributes, List<String> warnings) {
        if (contributes == null) {
            return List.of();
        }
        JsonElement themesElement = contributes.get("themes");
        if (themesElement == null || themesElement.isJsonNull()) {
            return List.of();
        }
        if (!themesElement.isJsonArray()) {
            warnings.add("\"contributes.themes\" ignored: expected an array");
            return List.of();
        }
        List<ThemeContribution> contributions = new ArrayList<>();
        int index = 0;
        for (JsonElement item : themesElement.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                warnings.add("contributes.themes[" + index + "] skipped: expected an object");
                index++;
                continue;
            }
            JsonObject entry = item.getAsJsonObject();
            try {
                String id = requiredText(entry, "id");
                String name = requiredText(entry, "name");
                ThemeBase base = ThemeBase.parse(requiredText(entry, "base"));
                String file = requiredText(entry, "file");
                contributions.add(new ThemeContribution(id, name, base, file));
            } catch (PluginException | ThemeException error) {
                warnings.add("contributes.themes[" + index + "] skipped: " + error.getMessage());
            }
            index++;
        }
        return contributions;
    }

    private static List<FontContribution> parseFonts(JsonObject contributes, List<String> warnings) {
        if (contributes == null) {
            return List.of();
        }
        JsonElement fontsElement = contributes.get("fonts");
        if (fontsElement == null || fontsElement.isJsonNull()) {
            return List.of();
        }
        if (!fontsElement.isJsonArray()) {
            warnings.add("\"contributes.fonts\" ignored: expected an array");
            return List.of();
        }
        List<FontContribution> contributions = new ArrayList<>();
        int index = 0;
        for (JsonElement item : fontsElement.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                warnings.add("contributes.fonts[" + index + "] skipped: expected an object");
                index++;
                continue;
            }
            JsonObject entry = item.getAsJsonObject();
            try {
                String family = requiredText(entry, "family");
                List<String> files = fontFiles(entry, index, warnings);
                if (!files.isEmpty()) {
                    contributions.add(new FontContribution(family, files));
                } else {
                    warnings.add("contributes.fonts[" + index + "] skipped: no valid font files");
                }
            } catch (PluginException error) {
                warnings.add("contributes.fonts[" + index + "] skipped: " + error.getMessage());
            }
            index++;
        }
        return contributions;
    }

    private static List<IconPackContribution> parseIconPacks(JsonObject contributes, List<String> warnings) {
        if (contributes == null) {
            return List.of();
        }
        JsonElement element = contributes.get("iconPacks");
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        if (!element.isJsonArray()) {
            warnings.add("\"contributes.iconPacks\" ignored: expected an array");
            return List.of();
        }
        List<IconPackContribution> contributions = new ArrayList<>();
        int index = 0;
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                warnings.add("contributes.iconPacks[" + index + "] skipped: expected an object");
                index++;
                continue;
            }
            JsonObject entry = item.getAsJsonObject();
            try {
                String id = requiredText(entry, "id");
                String name = requiredText(entry, "name");
                String file = requiredText(entry, "file");
                contributions.add(new IconPackContribution(id, name, file));
            } catch (PluginException error) {
                warnings.add("contributes.iconPacks[" + index + "] skipped: " + error.getMessage());
            }
            index++;
        }
        return contributions;
    }

    private static List<String> fontFiles(JsonObject entry, int index, List<String> warnings) {
        JsonElement filesElement = entry.get("files");
        if (filesElement == null || !filesElement.isJsonArray()) {
            throw new PluginException("Font field \"files\" is required and must be an array");
        }
        List<String> files = new ArrayList<>();
        int fileIndex = 0;
        for (JsonElement fileItem : filesElement.getAsJsonArray()) {
            if (!fileItem.isJsonPrimitive() || !fileItem.getAsJsonPrimitive().isString()
                    || fileItem.getAsString().isBlank()) {
                warnings.add("contributes.fonts[" + index + "].files[" + fileIndex + "] skipped: expected text path");
            } else {
                String path = fileItem.getAsString().trim();
                String lower = path.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) {
                    warnings.add("contributes.fonts[" + index + "].files[" + fileIndex
                            + "] skipped: only .ttf and .otf font files are supported");
                } else {
                    files.add(path);
                }
            }
            fileIndex++;
        }
        return files;
    }

    private static JsonObject rootObject(String json) {
        try {
            JsonElement element = JsonParser.parseString(json == null ? "" : json);
            if (!element.isJsonObject()) {
                throw new PluginException("Plugin manifest must contain a JSON object");
            }
            return element.getAsJsonObject();
        } catch (JsonParseException error) {
            throw new PluginException("Plugin manifest is not valid JSON: " + error.getMessage(), error);
        }
    }

    private static String requiredText(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new PluginException("Manifest field \"" + field + "\" is required and must be text");
        }
        return element.getAsString().trim();
    }

    private static String optionalText(JsonObject object, String field, List<String> warnings) {
        JsonElement element = object.get(field);
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            warnings.add("\"" + field + "\" ignored: expected text");
            return "";
        }
        return element.getAsString().trim();
    }
}
