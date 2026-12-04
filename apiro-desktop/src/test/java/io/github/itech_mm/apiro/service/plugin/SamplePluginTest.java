package io.github.itech_mm.apiro.service.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.plugin.PluginRecord.Status;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SamplePluginTest {
    @Test
    void samplePluginLoadsCleanlyWithoutWarnings(@TempDir Path temp) throws IOException {
        Path source = Files.isDirectory(Path.of("docs", "sample-plugin"))
                ? Path.of("docs", "sample-plugin")
                : Path.of("..", "docs", "sample-plugin");
        assertTrue(Files.isDirectory(source), "Sample plugin directory must exist");

        Path target = temp.resolve("acme.midnight");
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path entry : walk.toList()) {
                Path relative = source.relativize(entry);
                Path dest = target.resolve(relative);
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(entry, dest);
                }
            }
        }

        PluginScanResult result = PluginLoader.load(temp);
        assertEquals(1, result.plugins().size());
        PluginRecord plugin = result.plugins().get(0);
        assertEquals(Status.LOADED, plugin.status());
        assertTrue(plugin.warnings().isEmpty(), plugin.warnings().toString());
        assertEquals("", plugin.error());
        assertEquals(1, result.themes().size());
        assertEquals("midnight", result.themes().get(0).id());
        assertEquals("rounded", result.themes().get(0).iconPack());
        assertEquals(1, result.iconPacks().size());
        assertEquals("rounded", result.iconPacks().get(0).id());
    }
}
