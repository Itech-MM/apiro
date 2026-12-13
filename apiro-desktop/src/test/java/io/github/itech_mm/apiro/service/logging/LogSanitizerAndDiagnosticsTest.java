package io.github.itech_mm.apiro.service.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.logging.DiagnosticsExporter.ExportResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogSanitizerAndDiagnosticsTest {

    @Test
    void redactsAuthHeadersQuerySecretsJsonFieldsAndExplicitSecrets() {
        String raw = "Authorization: Bearer super_secret_jwt_12345\n"
                + "GET https://api.example.com/v1?api_key=abc999&page=1\n"
                + "{\"password\":\"hunter2\",\"user\":\"ada\"}\n"
                + "Custom token my-private-key-9999";
        String clean = LogSanitizer.redact(raw, List.of("my-private-key-9999"));
        assertFalse(clean.contains("super_secret_jwt_12345"));
        assertFalse(clean.contains("abc999"));
        assertFalse(clean.contains("hunter2"));
        assertFalse(clean.contains("my-private-key-9999"));
        assertTrue(clean.contains("page=1"));
        assertTrue(clean.contains("\"user\":\"ada\""));
    }

    @Test
    void exportsSanitizedDiagnosticsZip(@TempDir Path temp) throws IOException {
        Path logsDir = temp.resolve("logs");
        Files.createDirectories(logsDir);
        Files.writeString(logsDir.resolve("apiro.log"),
                "2026-12-13 10:00:00.000 [INFO ] [main] Test - Authorization: Bearer topsecretvalue\n",
                StandardCharsets.UTF_8);

        Path archive = temp.resolve("diag.zip");
        ExportResult result = DiagnosticsExporter.export(archive, logsDir, Map.of("Theme", "dark"));
        assertEquals(1, result.logFileCount());
        assertTrue(Files.exists(archive));

        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry sys = zip.getEntry("system-info.txt");
            ZipEntry log = zip.getEntry("logs/apiro.log");
            assertTrue(sys != null);
            assertTrue(log != null);
            String sysText = new String(zip.getInputStream(sys).readAllBytes(), StandardCharsets.UTF_8);
            String logText = new String(zip.getInputStream(log).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sysText.contains("Theme: dark"));
            assertFalse(logText.contains("topsecretvalue"));
            assertTrue(logText.contains("[REDACTED]"));
        }
    }
}
