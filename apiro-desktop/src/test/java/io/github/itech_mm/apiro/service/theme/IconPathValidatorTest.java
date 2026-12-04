package io.github.itech_mm.apiro.service.theme;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IconPathValidatorTest {
    @Test
    void acceptsValidSvgPaths() {
        assertTrue(IconPathValidator.valid("M8 5v14l11-7z"));
        assertTrue(IconPathValidator.valid("M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"));
        assertTrue(IconPathValidator.valid("M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19z"));
        assertTrue(IconPathValidator.valid("m 0 0 l 12 12 z"));
    }

    @Test
    void rejectsMalformedOrUnsafeSvgPaths() {
        assertFalse(IconPathValidator.valid(null));
        assertFalse(IconPathValidator.valid(""));
        assertFalse(IconPathValidator.valid("L10 10"));
        assertFalse(IconPathValidator.valid("M10 10; -fx-base: red"));
        assertFalse(IconPathValidator.valid("M10 10 } .root {"));
        assertFalse(IconPathValidator.valid("M10 10 /* comment */"));
        assertFalse(IconPathValidator.valid("M"));
        assertFalse(IconPathValidator.valid("M10 10 Q12 ?"));
    }
}
