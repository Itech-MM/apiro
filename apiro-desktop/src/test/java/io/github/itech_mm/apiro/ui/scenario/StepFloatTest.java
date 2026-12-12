package io.github.itech_mm.apiro.ui.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StepFloatTest {

    @Test
    void targetWidthUsesDefaultWhenHostUnmeasuredOrInvalid() {
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(0));
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(-50));
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(Double.NaN));
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(Double.POSITIVE_INFINITY));
    }

    @Test
    void targetWidthCapsToHostWidthWhenNarrowAndHonorsPreferredWhenWide() {
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(994));
        assertEquals(StepFloat.WIDTH, StepFloat.targetWidth(StepFloat.WIDTH));
        assertEquals(280, StepFloat.targetWidth(280));
        assertEquals(520, StepFloat.targetWidth(1200, 520));
        assertEquals(StepFloat.MIN_WIDTH, StepFloat.targetWidth(1200, 120));
    }

    @Test
    void dividerPositionAllocatesPreferredPanelWidthWhileKeepingDiagramVisible() {
        assertEquals(0.6, StepFloat.dividerPosition(0, StepFloat.WIDTH), 1e-6);
        assertEquals(1.0 - (400.0 / 1000.0), StepFloat.dividerPosition(1000, 400), 1e-6);
        assertEquals(1.0 - (520.0 / 1200.0), StepFloat.dividerPosition(1200, 520), 1e-6);
        double narrow = StepFloat.dividerPosition(500, 400);
        assertTrue(narrow >= 0.4 && narrow <= 0.6, "Expected balanced narrow split, got " + narrow);
    }
}
