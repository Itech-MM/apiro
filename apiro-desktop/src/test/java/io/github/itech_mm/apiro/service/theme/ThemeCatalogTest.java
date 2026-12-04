package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ThemeCatalogTest {

    private static final List<String> STYLESHEETS = List.of("app", "dialog", "settings", "editor");
    private static final Pattern THEME_VARIABLE = Pattern.compile("-(?:app|dg|method)-[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern DEFINITION = Pattern.compile("(?m)^\\s*(-[a-z][a-z0-9-]*)\\s*:");

    private static String resource(String path) throws IOException {
        try (InputStream stream = ThemeCatalogTest.class.getResourceAsStream(path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void containsTheBuiltInThemes() {
        ThemeCatalog catalog = ThemeCatalog.builtIn();
        assertEquals(List.of("light", "dark"), catalog.all().stream().map(ThemeDefinition::id).toList());
        assertTrue(catalog.all().stream().allMatch(ThemeDefinition::builtin));
        assertEquals(ThemeBase.LIGHT, catalog.fallback(ThemeBase.LIGHT).base());
        assertEquals(ThemeBase.DARK, catalog.fallback(ThemeBase.DARK).base());
    }

    @Test
    void builtInFilesParseWithoutWarnings() throws IOException {
        for (String name : List.of("light", "dark")) {
            ThemeJson.Parsed parsed = ThemeJson.parse(resource("/static/themes/" + name + ".json"), true);
            assertTrue(parsed.warnings().isEmpty(), name + ": " + parsed.warnings());
        }
    }

    @Test
    void builtInThemesDefineTheSameVariables() {
        ThemeCatalog catalog = ThemeCatalog.builtIn();
        ThemeDefinition light = catalog.fallback(ThemeBase.LIGHT);
        ThemeDefinition dark = catalog.fallback(ThemeBase.DARK);
        assertEquals(light.ui().keySet(), dark.ui().keySet());
        assertTrue(dark.editor().keySet().containsAll(light.editor().keySet()));
        assertTrue(light.editor().containsKey(ThemeDefinition.INSET_BACKGROUND));
        assertTrue(dark.editor().containsKey(ThemeDefinition.INSET_BACKGROUND));
    }

    @Test
    void everyThemeVariableUsedByTheStylesheetsIsDefined() throws IOException {
        ThemeDefinition light = ThemeCatalog.builtIn().fallback(ThemeBase.LIGHT);
        Set<String> known = new HashSet<>(light.ui().keySet());
        Set<String> used = new HashSet<>();
        for (String name : STYLESHEETS) {
            String css = resource("/static/css/" + name + ".css");
            Matcher definitions = DEFINITION.matcher(css);
            while (definitions.find()) {
                known.add(definitions.group(1));
            }
            Matcher usages = THEME_VARIABLE.matcher(css);
            while (usages.find()) {
                used.add(usages.group());
            }
        }
        used.removeAll(known);
        assertEquals(Set.of(), used);
    }

    @Test
    void stylesheetsNoLongerDefineRootColors() throws IOException {
        String css = resource("/static/css/app.css");
        assertFalse(css.contains(".root.dark-mode {"));
        assertFalse(css.contains("-fx-base:"));
    }

    @Test
    void resolvesUnknownIdsToABuiltInOfTheGivenBase() {
        ThemeCatalog catalog = ThemeCatalog.builtIn();
        assertEquals("dark", catalog.resolve("missing", ThemeBase.DARK).id());
        assertEquals("light", catalog.resolve(null, ThemeBase.LIGHT).id());
        assertEquals("dark", catalog.resolve(" dark ", ThemeBase.LIGHT).id());
    }

    @Test
    void customCatalogsMustKeepTheBuiltIns() {
        ThemeDefinition custom = new ThemeDefinition("custom", "Custom", ThemeBase.DARK, null, Map.of(), Map.of(),
                false);
        assertThrows(ThemeException.class, () -> ThemeCatalog.of(List.of(custom)));
        List<ThemeDefinition> all = new java.util.ArrayList<>(ThemeCatalog.builtIn().all());
        all.add(custom);
        assertEquals(3, ThemeCatalog.of(all).all().size());
    }

    @Test
    void revisionKeyChangesWithTheContent() {
        ThemeDefinition one = new ThemeDefinition("x", "X", ThemeBase.DARK, null, Map.of("-fx-base", "#000000"),
                Map.of(), false);
        ThemeDefinition two = new ThemeDefinition("x", "X", ThemeBase.DARK, null, Map.of("-fx-base", "#111111"),
                Map.of(), false);
        assertNotEquals(one.revisionKey(), two.revisionKey());
        assertEquals(one.revisionKey(), new ThemeDefinition("x", "X", ThemeBase.DARK, null,
                Map.of("-fx-base", "#000000"), Map.of(), false).revisionKey());
    }
}
