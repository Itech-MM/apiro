package io.github.itech_mm.apiro.ui.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Result;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppSettingsValidatorTest {

    @Test
    void acceptsValidValues(@TempDir Path temp) {
        Result result = AppSettingsValidator.validateAll("dark", "5000", "15000", "12", "500", temp.toString(), false, false, "rounded");
        assertTrue(result.valid());
        assertEquals("dark", result.values().themeId());
        assertEquals(5000, result.values().connectTimeoutMillis());
        assertEquals(15000, result.values().socketTimeoutMillis());
        assertEquals(12, result.values().maxRecentProjects());
        assertEquals(500, result.values().historyLimit());
        assertEquals(temp.toString(), result.values().defaultProjectLocation());
        assertFalse(result.values().sslVerification());
        assertFalse(result.values().cookiesEnabled());
        assertEquals("rounded", result.values().iconPackId());
    }

    @Test
    void allowsBlankDefaultProjectLocation() {
        Result result = AppSettingsValidator.validateAll("light", "10000", "30000", "10", "200", "   ");
        assertTrue(result.valid());
        assertEquals("", result.values().defaultProjectLocation());
        assertTrue(result.values().sslVerification());
        assertTrue(result.values().cookiesEnabled());
    }

    @Test
    void rejectsNegativeAndOutOfRangeValues(@TempDir Path temp) throws Exception {
        assertFalse(AppSettingsValidator.validateAll("light", "-1", "30000", "10", "200", "").valid());
        assertFalse(AppSettingsValidator.validateAll("light", "10000", "abc", "10", "200", "").valid());
        assertFalse(AppSettingsValidator.validateAll("light", "10000", "30000", "0", "200", "").valid());
        assertFalse(AppSettingsValidator.validateAll("light", "10000", "30000", "10", "0", "").valid());
        Path file = Files.createFile(temp.resolve("not-a-dir.txt"));
        assertFalse(AppSettingsValidator.validateAll("light", "10000", "30000", "10", "200", file.toString()).valid());
        assertFalse(AppSettingsValidator.validateAll("light", "10000", "30000", "10", "200",
                temp.resolve("missing").toString()).valid());
    }
}
