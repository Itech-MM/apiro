package io.github.itech_mm.apiro.service.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.theme.ThemeBase;
import org.junit.jupiter.api.Test;

class PluginManifestJsonTest {
    @Test
    void parsesAValidPluginManifestWithThemesIconPacksAndFonts() {
        String json = """
                {
                  "id": "acme.midnight",
                  "name": "Midnight",
                  "version": "1.0.0",
                  "apiro": ">=1.0.0",
                  "contributes": {
                    "themes": [
                      { "id": "midnight", "name": "Midnight", "base": "dark", "file": "themes/midnight.json" }
                    ],
                    "iconPacks": [
                      { "id": "rounded", "name": "Rounded", "file": "icons/rounded.json" }
                    ],
                    "fonts": [
                      { "family": "Fira Sans", "files": ["fonts/FiraSans-Regular.ttf", "fonts/FiraSans-Bold.otf"] }
                    ]
                  }
                }
                """;
        PluginManifestJson.Parsed parsed = PluginManifestJson.parse(json);
        assertTrue(parsed.warnings().isEmpty());
        PluginManifest manifest = parsed.manifest();
        assertEquals("acme.midnight", manifest.id());
        assertEquals("Midnight", manifest.name());
        assertEquals("1.0.0", manifest.version());
        assertEquals(">=1.0.0", manifest.apiro());
        assertEquals(1, manifest.themes().size());
        assertEquals(ThemeBase.DARK, manifest.themes().get(0).base());
        assertEquals("themes/midnight.json", manifest.themes().get(0).file());
        assertEquals(1, manifest.iconPacks().size());
        assertEquals("rounded", manifest.iconPacks().get(0).id());
        assertEquals("icons/rounded.json", manifest.iconPacks().get(0).file());
        assertEquals(1, manifest.fonts().size());
        assertEquals("Fira Sans", manifest.fonts().get(0).family());
        assertEquals(2, manifest.fonts().get(0).files().size());
    }

    @Test
    void skipsInvalidContributionsWithWarnings() {
        String json = """
                {
                  "id": "acme.mixed",
                  "name": "Mixed",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [
                      { "id": "good", "name": "Good", "base": "light", "file": "themes/good.json" },
                      { "id": "bad", "name": "Bad", "base": "sepia", "file": "themes/bad.json" },
                      "not-an-object"
                    ],
                    "iconPacks": [
                      { "id": "Bad Pack", "name": "Bad", "file": "icons/bad.json" }
                    ],
                    "fonts": [
                      { "family": "Fira;Bad", "files": ["fonts/a.ttf"] },
                      { "family": "BadExt", "files": ["fonts/readme.txt"] }
                    ]
                  }
                }
                """;
        PluginManifestJson.Parsed parsed = PluginManifestJson.parse(json);
        assertEquals(1, parsed.manifest().themes().size());
        assertTrue(parsed.manifest().iconPacks().isEmpty());
        assertTrue(parsed.manifest().fonts().isEmpty());
        assertEquals(6, parsed.warnings().size());
    }

    @Test
    void rejectsMalformedManifestsAndInvalidIds() {
        assertThrows(PluginException.class, () -> PluginManifestJson.parse("{"));
        assertThrows(PluginException.class, () -> PluginManifestJson.parse("{\"name\":\"X\",\"version\":\"1.0.0\"}"));
        assertThrows(PluginException.class,
                () -> PluginManifestJson.parse("{\"id\":\"Bad Id\",\"name\":\"X\",\"version\":\"1.0.0\"}"));
        assertThrows(PluginException.class, () -> PluginManifestJson.parse("{\"id\":\"acme.x\",\"name\":\"X\"}"));
    }
}
