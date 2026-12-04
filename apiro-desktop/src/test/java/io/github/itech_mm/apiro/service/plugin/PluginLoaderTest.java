package io.github.itech_mm.apiro.service.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.plugin.PluginRecord.Status;
import io.github.itech_mm.apiro.service.theme.ThemeBase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginLoaderTest {
    @Test
    void missingPluginsDirectoryReturnsEmptyWithoutErrors(@TempDir Path temp) {
        PluginScanResult result = PluginLoader.load(temp.resolve("does-not-exist"));
        assertTrue(result.plugins().isEmpty());
        assertTrue(result.themes().isEmpty());
        assertTrue(result.fonts().isEmpty());
        assertTrue(result.iconPacks().isEmpty());
    }

    @Test
    void loadsThemesFontsAndIconPacksAndIsolatesBrokenPlugins(@TempDir Path temp) throws IOException {
        Path good = Files.createDirectories(temp.resolve("acme.midnight"));
        Files.createDirectories(good.resolve("themes"));
        Files.createDirectories(good.resolve("icons"));
        Files.createDirectories(good.resolve("fonts"));
        Files.write(good.resolve("fonts/FiraSans-Regular.ttf"), new byte[] {0, 1, 0, 0});
        Files.writeString(good.resolve("plugin.json"), """
                {
                  "id": "acme.midnight",
                  "name": "Midnight",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [
                      { "id": "midnight", "name": "Midnight", "base": "dark", "file": "themes/midnight.json" }
                    ],
                    "iconPacks": [
                      { "id": "rounded", "name": "Rounded", "file": "icons/rounded.json" }
                    ],
                    "fonts": [
                      { "family": "Fira Sans", "files": ["fonts/FiraSans-Regular.ttf"] }
                    ]
                  }
                }
                """);
        Files.writeString(good.resolve("themes/midnight.json"), """
                {
                  "ui": { "-fx-base": "#0B0F1A", "-fx-primary": "#7C5CFF" },
                  "fonts": { "ui": "Fira Sans", "mono": "JetBrains Mono" },
                  "iconPack": "rounded"
                }
                """);
        Files.writeString(good.resolve("icons/rounded.json"), """
                {
                  "icons": {
                    "play": "M8 5v14l11-7z"
                  }
                }
                """);

        Path broken = Files.createDirectories(temp.resolve("acme.broken"));
        Files.writeString(broken.resolve("plugin.json"), "{not-json");

        Path traversal = Files.createDirectories(temp.resolve("acme.escape"));
        Files.writeString(traversal.resolve("plugin.json"), """
                {
                  "id": "acme.escape",
                  "name": "Escape",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [
                      { "id": "escape", "name": "Escape", "base": "light", "file": "../secret.json" },
                      { "id": "dark", "name": "OverrideDark", "base": "dark", "file": "themes/ok.json" }
                    ],
                    "iconPacks": [
                      { "id": "default", "name": "OverrideDefault", "file": "icons/ok.json" }
                    ],
                    "fonts": [
                      { "family": "Escape Font", "files": ["../outside.ttf"] }
                    ]
                  }
                }
                """);
        Files.createDirectories(traversal.resolve("themes"));
        Files.createDirectories(traversal.resolve("icons"));
        Files.writeString(traversal.resolve("themes/ok.json"), "{}");
        Files.writeString(traversal.resolve("icons/ok.json"), "{}");

        List<Path> registeredFonts = new ArrayList<>();
        PluginScanResult result = PluginLoader.load(temp, file -> {
            registeredFonts.add(file);
            return true;
        });
        assertEquals(3, result.plugins().size());
        assertEquals(1, result.themes().size());
        assertEquals(1, result.iconPacks().size());
        assertEquals(1, registeredFonts.size());
        assertEquals("midnight", result.themes().get(0).id());
        assertEquals("rounded", result.themes().get(0).iconPack());
        assertEquals(ThemeBase.DARK, result.themes().get(0).base());
        assertEquals("Fira Sans", result.themes().get(0).fonts().ui());
        assertEquals("rounded", result.iconPacks().get(0).id());

        PluginRecord brokenRecord = result.plugins().get(0);
        assertEquals(Status.ERROR, brokenRecord.status());
        assertFalse(brokenRecord.loaded());

        PluginRecord escapeRecord = result.plugins().get(1);
        assertEquals(Status.WARNING, escapeRecord.status());
        assertEquals(4, escapeRecord.warnings().size());

        PluginRecord goodRecord = result.plugins().get(2);
        assertEquals(Status.LOADED, goodRecord.status());
        assertEquals(1, goodRecord.fonts().size());
        assertEquals(1, goodRecord.iconPacks().size());
        assertTrue(goodRecord.warnings().isEmpty());
    }

    @Test
    void disabledPluginsStayListedAndContributeNothing(@TempDir Path temp) throws IOException {
        Path plugin = Files.createDirectories(temp.resolve("acme.midnight"));
        Files.createDirectories(plugin.resolve("themes"));
        Files.createDirectories(plugin.resolve("icons"));
        Files.createDirectories(plugin.resolve("fonts"));
        Files.write(plugin.resolve("fonts/FiraSans-Regular.ttf"), new byte[] {0, 1, 0, 0});
        Files.writeString(plugin.resolve("plugin.json"), """
                {
                  "id": "acme.midnight",
                  "name": "Midnight",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [
                      { "id": "midnight", "name": "Midnight", "base": "dark", "file": "themes/midnight.json" }
                    ],
                    "iconPacks": [
                      { "id": "rounded", "name": "Rounded", "file": "icons/rounded.json" }
                    ],
                    "fonts": [
                      { "family": "Fira Sans", "files": ["fonts/FiraSans-Regular.ttf"] }
                    ]
                  }
                }
                """);
        Files.writeString(plugin.resolve("themes/midnight.json"), "{\"ui\":{\"-fx-base\":\"#0B0F1A\"}}");
        Files.writeString(plugin.resolve("icons/rounded.json"), "{\"icons\":{\"play\":\"M8 5v14l11-7z\"}}");
        Files.writeString(plugin.resolve(PluginLoader.DISABLED_MARKER), "disabled\n");

        List<Path> registeredFonts = new ArrayList<>();
        PluginScanResult result = PluginLoader.load(temp, file -> {
            registeredFonts.add(file);
            return true;
        });

        assertEquals(1, result.plugins().size());
        PluginRecord record = result.plugins().get(0);
        assertEquals(Status.DISABLED, record.status());
        assertTrue(record.disabled());
        assertFalse(record.loaded());
        assertEquals("Midnight", record.displayName());
        assertEquals("acme.midnight", record.manifest().id());
        assertTrue(record.themes().isEmpty());
        assertTrue(record.iconPacks().isEmpty());
        assertTrue(record.fonts().isEmpty());
        assertTrue(result.themes().isEmpty());
        assertTrue(result.iconPacks().isEmpty());
        assertTrue(result.fonts().isEmpty());
        assertTrue(registeredFonts.isEmpty());
    }
}
