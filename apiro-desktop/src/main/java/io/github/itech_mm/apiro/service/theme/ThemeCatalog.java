package io.github.itech_mm.apiro.service.theme;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ThemeCatalog {

    public static final String LIGHT_ID = "light";
    public static final String DARK_ID = "dark";

    private static final List<String> BUILT_IN_FILES = List.of("light", "dark");

    private final Map<String, ThemeDefinition> themes;

    private ThemeCatalog(Map<String, ThemeDefinition> themes) {
        this.themes = themes;
    }

    public static ThemeCatalog builtIn() {
        Map<String, ThemeDefinition> themes = new LinkedHashMap<>();
        for (String file : BUILT_IN_FILES) {
            ThemeDefinition theme = ThemeJson.parse(read("/static/themes/" + file + ".json"), true).theme();
            themes.put(theme.id(), theme);
        }
        return new ThemeCatalog(themes);
    }

    public static ThemeCatalog of(List<ThemeDefinition> definitions) {
        Map<String, ThemeDefinition> themes = new LinkedHashMap<>();
        for (ThemeDefinition theme : definitions) {
            themes.putIfAbsent(theme.id(), theme);
        }
        if (!themes.containsKey(LIGHT_ID) || !themes.containsKey(DARK_ID)) {
            throw new ThemeException("The catalog must contain the built-in light and dark themes");
        }
        return new ThemeCatalog(themes);
    }

    public List<ThemeDefinition> all() {
        return List.copyOf(themes.values());
    }

    public Optional<ThemeDefinition> find(String id) {
        return Optional.ofNullable(id == null ? null : themes.get(id.trim()));
    }

    public ThemeDefinition fallback(ThemeBase base) {
        return themes.get(base.dark() ? DARK_ID : LIGHT_ID);
    }

    public ThemeDefinition resolve(String id, ThemeBase fallbackBase) {
        return find(id).orElseGet(() -> fallback(fallbackBase));
    }

    private static String read(String path) {
        try (InputStream stream = ThemeCatalog.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new ThemeException("Built-in theme is missing: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new ThemeException("Built-in theme could not be read: " + path, error);
        }
    }
}
