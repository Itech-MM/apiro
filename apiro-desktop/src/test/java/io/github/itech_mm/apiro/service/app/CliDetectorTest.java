package io.github.itech_mm.apiro.service.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliDetectorTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesFirstLineOfVersionOutput() {
        assertEquals("apiro 1.1.0", CliDetector.parseVersionOutput("  apiro 1.1.0\nextra line  "));
        assertEquals("", CliDetector.parseVersionOutput(null));
        assertEquals("", CliDetector.parseVersionOutput("   \n  "));
    }

    @Test
    void findsExecutableOnPathAndReturnsNullWhenAbsent() throws Exception {
        Path bin = Files.createDirectory(tempDir.resolve("bin"));
        Path empty = Files.createDirectory(tempDir.resolve("empty"));
        assertNull(CliDetector.findExecutable(empty.toString(), tempDir.toString(), null, null, true));

        Path winExe = Files.writeString(bin.resolve("apiro.exe"), "stub");
        assertEquals(winExe.toAbsolutePath().normalize(),
                CliDetector.findExecutable(bin.toString(), tempDir.toString(), null, null, true));
    }
}