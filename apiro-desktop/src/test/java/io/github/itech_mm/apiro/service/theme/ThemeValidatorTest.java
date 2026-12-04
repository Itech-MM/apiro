package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ThemeValidatorTest {
    @Test
    void acceptsHexRgbAndTransparentColors() {
        assertTrue(ThemeValidator.validColor("#FFF"));
        assertTrue(ThemeValidator.validColor("#ffff"));
        assertTrue(ThemeValidator.validColor("#1E1E2E"));
        assertTrue(ThemeValidator.validColor("#1E1E2E80"));
        assertTrue(ThemeValidator.validColor("rgb(10, 20, 30)"));
        assertTrue(ThemeValidator.validColor("rgba(59, 130, 246, 0.10)"));
        assertTrue(ThemeValidator.validColor("rgba(0,0,0,.5)"));
        assertTrue(ThemeValidator.validColor("rgba(0,0,0,1)"));
        assertTrue(ThemeValidator.validColor("transparent"));
    }

    @Test
    void rejectsMalformedColors() {
        assertFalse(ThemeValidator.validColor(null));
        assertFalse(ThemeValidator.validColor(""));
        assertFalse(ThemeValidator.validColor("red"));
        assertFalse(ThemeValidator.validColor("#12"));
        assertFalse(ThemeValidator.validColor("#12345"));
        assertFalse(ThemeValidator.validColor("#GGGGGG"));
        assertFalse(ThemeValidator.validColor("rgb(256, 0, 0)"));
        assertFalse(ThemeValidator.validColor("rgba(0, 0, 0, 1.5)"));
        assertFalse(ThemeValidator.validColor("rgba(0, 0, 0)"));
    }

    @Test
    void rejectsValuesThatCouldBreakOutOfTheRule() {
        assertFalse(ThemeValidator.validUiValue("#FFFFFF; -fx-shape: \"M0 0\""));
        assertFalse(ThemeValidator.validUiValue("#FFFFFF } .root { "));
        assertFalse(ThemeValidator.validUiValue("url(http://example.test/x.png)"));
    }

    @Test
    void uiValuesMayReferenceOtherVariables() {
        assertTrue(ThemeValidator.validUiValue("-fx-primary"));
        assertFalse(ThemeValidator.validColor("-fx-primary"));
        assertFalse(ThemeValidator.validUiValue("fx-primary"));
    }

    @Test
    void checksKeyShapes() {
        assertTrue(ThemeValidator.validUiKey("-fx-base"));
        assertTrue(ThemeValidator.validUiKey("-method-get-tint"));
        assertFalse(ThemeValidator.validUiKey("fx-base"));
        assertFalse(ThemeValidator.validUiKey("-fx-base: red"));
        assertFalse(ThemeValidator.validUiKey("-FX-BASE"));
        assertTrue(ThemeValidator.validEditorKey("token-keyword"));
        assertFalse(ThemeValidator.validEditorKey("-token"));
        assertFalse(ThemeValidator.validEditorKey("Token"));
    }

    @Test
    void checksFontFamilyNames() {
        assertTrue(ThemeValidator.validFontFamily("Fira Sans"));
        assertTrue(ThemeValidator.validFontFamily("JetBrains Mono"));
        assertFalse(ThemeValidator.validFontFamily(null));
        assertFalse(ThemeValidator.validFontFamily("   "));
        assertFalse(ThemeValidator.validFontFamily("Fira; -fx-base: #000"));
        assertFalse(ThemeValidator.validFontFamily("Fira\"Sans"));
        assertFalse(ThemeValidator.validFontFamily("Fira/*comment*/"));
    }
}
