package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ThemeJsonTest {
    private static final String VALID = """
            {
              "id": "midnight",
              "name": "Midnight",
              "base": "dark",
              "ui": { "-fx-base": "#0B0F1A", "-fx-accent": "-fx-primary" },
              "editor": { "background": "#0B0F1A", "token-keyword": "rgba(1, 2, 3, 0.5)" },
              "fonts": { "ui": "Fira Sans", "mono": "Fira Code" },
              "iconPack": "rounded"
            }
            """;

    @Test
    void readsAValidTheme() {
        ThemeJson.Parsed parsed = ThemeJson.parse(VALID, false);
        ThemeDefinition theme = parsed.theme();
        assertTrue(parsed.warnings().isEmpty());
        assertEquals("midnight", theme.id());
        assertEquals("Midnight", theme.name());
        assertEquals(ThemeBase.DARK, theme.base());
        assertFalse(theme.builtin());
        assertEquals("#0B0F1A", theme.ui().get("-fx-base"));
        assertEquals("-fx-primary", theme.ui().get("-fx-accent"));
        assertEquals("rgba(1, 2, 3, 0.5)", theme.editor().get("token-keyword"));
        assertEquals("Fira Sans", theme.fonts().ui());
        assertEquals("Fira Code", theme.fonts().mono());
        assertEquals("rounded", theme.iconPack());
    }

    @Test
    void acceptsMetadataFallbacksFromPluginManifest() {
        String partial = """
                {
                  "ui": { "-fx-base": "#0B0F1A" }
                }
                """;
        ThemeJson.Parsed parsed = ThemeJson.parse(partial, "midnight", "Midnight", ThemeBase.DARK, false);
        assertTrue(parsed.warnings().isEmpty());
        assertEquals("midnight", parsed.theme().id());
        assertEquals("Midnight", parsed.theme().name());
        assertEquals(ThemeBase.DARK, parsed.theme().base());
        assertEquals("#0B0F1A", parsed.theme().ui().get("-fx-base"));
    }

    @Test
    void warnsAndSkipsInvalidFonts() {
        String json = """
                {
                  "id": "badfont",
                  "name": "Bad Font",
                  "base": "dark",
                  "fonts": { "ui": "Bad;Font", "mono": "Fira Code", "extra": "Nope" }
                }
                """;
        ThemeJson.Parsed parsed = ThemeJson.parse(json, false);
        assertEquals("", parsed.theme().fonts().ui());
        assertEquals("Fira Code", parsed.theme().fonts().mono());
        assertEquals(2, parsed.warnings().size());
    }

    @Test
    void roundTripsThroughJson() {
        ThemeDefinition theme = ThemeJson.parse(VALID, false).theme();
        ThemeDefinition again = ThemeJson.parse(ThemeJson.toJson(theme), false).theme();
        assertEquals(theme, again);
        assertEquals(List.copyOf(theme.ui().keySet()), List.copyOf(again.ui().keySet()));
    }

    @Test
    void skipsInvalidEntriesWithAWarning() {
        String json = """
                {
                  "id": "odd", "name": "Odd", "base": "light",
                  "ui": { "-fx-base": "#FFFFFF", "-fx-text-color": "red", "fx-bad": "#000000",
                          "-fx-injected": "#000000; -fx-shape: 'M0 0'", "-fx-number": 5 },
                  "editor": { "background": "#FFFFFF", "Token": "#000000", "token-string": "nope" }
                }
                """;
        ThemeJson.Parsed parsed = ThemeJson.parse(json, false);
        assertEquals(Map.of("-fx-base", "#FFFFFF"), parsed.theme().ui());
        assertEquals(Map.of("background", "#FFFFFF"), parsed.theme().editor());
        assertEquals(6, parsed.warnings().size());
    }

    @Test
    void defaultsTheEditorBaseFromTheBase() {
        ThemeDefinition light = ThemeJson.parse("{\"id\":\"a\",\"name\":\"A\",\"base\":\"light\"}", false).theme();
        ThemeDefinition dark = ThemeJson.parse("{\"id\":\"b\",\"name\":\"B\",\"base\":\"dark\"}", false).theme();
        assertEquals("light-plus", light.editorBase());
        assertEquals("monokai", dark.editorBase());
    }

    @Test
    void rejectsFilesWithoutTheRequiredFields() {
        assertThrows(ThemeException.class, () -> ThemeJson.parse("{\"name\":\"A\",\"base\":\"light\"}", false));
        assertThrows(ThemeException.class, () -> ThemeJson.parse("{\"id\":\"a\",\"base\":\"light\"}", false));
        assertThrows(ThemeException.class, () -> ThemeJson.parse("{\"id\":\"a\",\"name\":\"A\"}", false));
        assertThrows(ThemeException.class,
                () -> ThemeJson.parse("{\"id\":\"a\",\"name\":\"A\",\"base\":\"sepia\"}", false));
        assertThrows(ThemeException.class,
                () -> ThemeJson.parse("{\"id\":\"A B\",\"name\":\"A\",\"base\":\"dark\"}", false));
    }

    @Test
    void rejectsInvalidJson() {
        assertThrows(ThemeException.class, () -> ThemeJson.parse("{", false));
        assertThrows(ThemeException.class, () -> ThemeJson.parse("[]", false));
        assertThrows(ThemeException.class, () -> ThemeJson.parse("", false));
        assertThrows(ThemeException.class, () -> ThemeJson.parse(null, false));
    }
}
