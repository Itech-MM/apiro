package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IconPackCatalogTest {
    private static String resource(String path) throws IOException {
        try (InputStream stream = IconPackCatalogTest.class.getResourceAsStream(path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void builtInDefaultPackParsesWithoutWarningsAndCoversEverySelector() throws IOException {
        IconPackJson.Parsed parsed = IconPackJson.parse(resource("/static/icons/default.json"), true);
        assertTrue(parsed.warnings().isEmpty(), parsed.warnings().toString());
        IconPackDefinition pack = parsed.iconPack();
        assertEquals("default", pack.id());
        assertTrue(pack.builtin());
        assertEquals(IconPackCatalog.SELECTORS.keySet(), pack.icons().keySet());
        for (String path : pack.icons().values()) {
            assertTrue(IconPathValidator.valid(path));
        }
    }

    @Test
    void appStylesheetNoLongerHardcodesShapes() throws IOException {
        String css = resource("/static/css/app.css");
        assertFalse(css.contains("-fx-shape:"));
        assertTrue(css.contains("-fx-shape-snap:"));
    }

    @Test
    void customCatalogMustKeepDefaultPack() {
        IconPackDefinition custom = new IconPackDefinition("rounded", "Rounded",
                Map.of("play", "M8 5v14l11-7z"), false);
        assertThrows(ThemeException.class, () -> IconPackCatalog.of(List.of(custom)));
        List<IconPackDefinition> merged = List.of(IconPackCatalog.builtIn().defaultPack(), custom);
        IconPackCatalog catalog = IconPackCatalog.of(merged);
        assertEquals("rounded", catalog.resolve("rounded").id());
        assertEquals("default", catalog.resolve("missing").id());
    }
}
