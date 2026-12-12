package io.github.itech_mm.apiro.service.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Result;
import org.junit.jupiter.api.Test;

class GridUnitTest {

    @Test
    void convertsPhysicalAndPixelUnitsAtConfiguredDpi() {
        assertEquals(20.0, GridUnit.PX.toPixels(20.0, 96), 1e-6);
        assertEquals(96.0, GridUnit.IN.toPixels(1.0, 96), 1e-6);
        assertEquals(24.0, GridUnit.IN.toPixels(0.25, 96), 1e-6);
        assertEquals(36.0, GridUnit.IN.toPixels(0.25, 144), 1e-6);
        assertEquals(96.0 / 2.54, GridUnit.CM.toPixels(1.0, 96), 1e-6);
        assertEquals(96.0 / 25.4 * 5.0, GridUnit.MM.toPixels(5.0, 96), 1e-6);
        assertEquals(20.0, GridUnit.PT.toPixels(15.0, 96), 1e-6);
    }

    @Test
    void scalesLinearlyWithZoomWithoutAutoResizingJumps() {
        double at100 = GridUnit.PX.scaledPixels(20.0, 96, 1.0);
        double at60 = GridUnit.PX.scaledPixels(20.0, 96, 0.6);
        double at55 = GridUnit.PX.scaledPixels(20.0, 96, 0.55);
        double at25 = GridUnit.PX.scaledPixels(20.0, 96, 0.25);

        assertEquals(20.0, at100, 1e-6);
        assertEquals(12.0, at60, 1e-6);
        // Previously jumped 5x to 55 px below 60% zoom; must now scale strictly linearly.
        assertEquals(11.0, at55, 1e-6);
        assertEquals(5.0, at25, 1e-6);

        double cmAt50 = GridUnit.CM.scaledPixels(1.0, 96, 0.5);
        assertEquals(GridUnit.CM.toPixels(1.0, 96) * 0.5, cmAt50, 1e-6);
    }

    @Test
    void parsesKeysAndFormatsReadableDescriptions() {
        assertEquals(GridUnit.PX, GridUnit.fromKey("px"));
        assertEquals(GridUnit.CM, GridUnit.fromKey("CM"));
        assertEquals(GridUnit.IN, GridUnit.fromKey("in"));
        assertEquals(GridUnit.MM, GridUnit.fromKey("mm"));
        assertEquals(GridUnit.PT, GridUnit.fromKey("pt"));
        assertEquals(GridUnit.PX, GridUnit.fromKey("unknown"));

        assertEquals("20", GridUnit.formatNumber(20.0));
        assertEquals("0.25", GridUnit.formatNumber(0.25));
        assertTrue(GridUnit.CM.describe(1.0, 96, 5).contains("1 cm"));
        assertTrue(GridUnit.CM.describe(1.0, 96, 5).contains("96 DPI"));
        assertTrue(GridUnit.PX.describe(20.0, 96, 5).contains("100 px"));
    }

    @Test
    void validatesGridMeasurementSettingsInAppSettingsValidator() {
        Result valid = AppSettingsValidator.validateAll(
                "dark", "10000", "30000", "10", "200", "", true, true, "",
                GridUnit.IN, "0.25", "96", "4");
        assertTrue(valid.valid(), valid.problem());
        assertEquals(GridUnit.IN, valid.values().diagramGridUnit());
        assertEquals(0.25, valid.values().diagramGridSize(), 1e-6);
        assertEquals(96, valid.values().diagramGridDpi());
        assertEquals(4, valid.values().diagramGridMajorEvery());

        assertFalse(AppSettingsValidator.validateGridSpacing(GridUnit.PX, "0", "96").isEmpty());
        assertFalse(AppSettingsValidator.validateGridSpacing(GridUnit.PX, "2", "96").isEmpty());
        assertFalse(AppSettingsValidator.validateGridSpacing(GridUnit.IN, "20", "96").isEmpty());
        assertFalse(AppSettingsValidator.validateGridSpacing(GridUnit.CM, "1", "10").isEmpty());
        assertTrue(AppSettingsValidator.validateGridSpacing(GridUnit.CM, "1", "96").isEmpty());
    }
}
