package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ThemeSheetTest {
    private static ThemeDefinition theme(String id, ThemeBase base, Map<String, String> ui) {
        return new ThemeDefinition(id, id, base, null, ui, Map.of(), false);
    }

    @Test
    void themeValuesOverrideTheBaseAndKeepItsOrder() {
        ThemeDefinition base = theme("base", ThemeBase.DARK, Map.of());
        ThemeDefinition lightBase = new ThemeDefinition("light", "Light", ThemeBase.LIGHT, null,
                new java.util.LinkedHashMap<>(Map.of("-fx-base", "#FFFFFF")), Map.of(), true);
        ThemeDefinition custom = theme("custom", ThemeBase.LIGHT, Map.of("-fx-base", "#101010", "-app-extra", "#222222"));
        String css = ThemeSheet.css(custom, lightBase);
        assertTrue(css.startsWith(".root {\n"));
        assertTrue(css.contains("    -fx-base: #101010;\n"));
        assertFalse(css.contains("#FFFFFF"));
        assertTrue(css.contains("    -app-extra: #222222;\n"));
        assertTrue(css.endsWith("}\n"));
        assertEquals(".root {\n}\n", ThemeSheet.css(base, base));
    }

    @Test
    void aThemeMissingKeysFallsBackToItsBase() {
        ThemeCatalog catalog = ThemeCatalog.builtIn();
        ThemeDefinition dark = catalog.fallback(ThemeBase.DARK);
        ThemeDefinition sparse = theme("sparse", ThemeBase.DARK, Map.of("-fx-primary", "#FF0000"));
        String css = ThemeSheet.css(sparse, dark);
        assertTrue(css.contains("    -fx-primary: #FF0000;\n"));
        assertTrue(css.contains("    -fx-base: " + dark.ui().get("-fx-base") + ";\n"));
        assertEquals(dark.ui().size(), css.lines().count() - 2);
    }

    @Test
    void emitsUiAndMonoFontRulesWhenProvided() {
        ThemeDefinition base = theme("dark", ThemeBase.DARK, Map.of("-fx-base", "#1E1E2E"));
        ThemeDefinition styled = new ThemeDefinition("styled", "Styled", ThemeBase.DARK, null,
                Map.of(), Map.of(), new ThemeFonts("Fira Sans", "Fira Code"), false);
        String css = ThemeSheet.css(styled, base);
        assertTrue(css.contains("    -fx-font-family: \"Fira Sans\";\n"));
        assertTrue(css.contains(".method-text,"));
        assertTrue(css.contains(".step-log-details,"));
        assertTrue(css.contains("-fx-font-family: \"Fira Code\";"));
    }

    @Test
    void emitsIconShapesAndFallsBackToDefaultPackForMissingIcons() {
        IconPackDefinition defaultPack = IconPackCatalog.builtIn().defaultPack();
        IconPackDefinition partial = new IconPackDefinition("rounded", "Rounded",
                Map.of("play", "M9 6v12l9-6z"), false);
        ThemeDefinition base = theme("dark", ThemeBase.DARK, Map.of("-fx-base", "#1E1E2E"));
        String css = ThemeSheet.css(base, base, partial, defaultPack);
        assertTrue(css.contains(".icon-play {\n    -fx-shape: \"M9 6v12l9-6z\";\n}\n"));
        assertTrue(css.contains(".icon-stop {\n    -fx-shape: \"" + defaultPack.icons().get("stop") + "\";\n}\n"));
        assertTrue(css.contains(".check-box > .box > .mark {\n"));
    }

    @Test
    void encodesTheSheetAsADataUri() {
        String uri = ThemeSheet.dataUri(".root {\n}\n");
        assertTrue(uri.startsWith("data:text/css;base64,"));
        String decoded = new String(Base64.getDecoder().decode(uri.substring(uri.indexOf(',') + 1)),
                StandardCharsets.UTF_8);
        assertEquals(".root {\n}\n", decoded);
    }

    @Test
    void customPackOverridingFolderKeepsOwnShapeOnExpandUnlessFolderOpenIsProvided() {
        IconPackDefinition defaultPack = IconPackCatalog.builtIn().defaultPack();
        IconPackDefinition customFolderOnly = new IconPackDefinition("sharp", "Sharp",
                Map.of("folder", "M2 4h8l2 2h10v14H2z"), false);
        IconPackDefinition customWithOpen = new IconPackDefinition("sharp-open", "Sharp Open",
                Map.of("folder", "M2 4h8l2 2h10v14H2z", "folder-open", "M2 4h8l2 2h10v12H2z"), false);
        ThemeDefinition base = theme("dark", ThemeBase.DARK, Map.of("-fx-base", "#1E1E2E"));

        String onlyFolderCss = ThemeSheet.css(base, base, customFolderOnly, defaultPack);
        assertTrue(onlyFolderCss.contains(".icon-folder-open,\n.request-tree .tree-cell:expanded .icon-folder {\n    -fx-shape: \"M2 4h8l2 2h10v14H2z\";\n}"));

        String withOpenCss = ThemeSheet.css(base, base, customWithOpen, defaultPack);
        assertTrue(withOpenCss.contains(".icon-folder-open,\n.request-tree .tree-cell:expanded .icon-folder {\n    -fx-shape: \"M2 4h8l2 2h10v12H2z\";\n}"));
    }
}
