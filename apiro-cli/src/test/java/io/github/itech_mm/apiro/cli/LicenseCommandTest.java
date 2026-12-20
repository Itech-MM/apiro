package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.itech_mm.apiro.mcp.McpServer;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LicenseCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void supportsDeviceIdStatusValidationAndSignOutWithoutLeakingInternals() throws Exception {
        Assumptions.assumeTrue(System.getenv("APIRO_LICENSE_TOKEN") == null
                || System.getenv("APIRO_LICENSE_TOKEN").isBlank());
        String previousUserHome = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
        try {
            LicenseCommand command = new LicenseCommand();

            RunResult device = run(command, List.of("device-id"));
            assertEquals(0, device.exit());
            assertFalse(device.out().isBlank());
            assertTrue(device.out().contains("Send this device fingerprint"));

            RunResult status = run(command, List.of("status"));
            assertEquals(McpServer.EXIT_LICENSE_ERROR, status.exit());
            assertTrue(status.out().contains("Inactive"));
            assertNoLeakedTerms(status.out());

            Path txtFile = tempDir.resolve("bad.txt");
            Files.writeString(txtFile, "abc", StandardCharsets.UTF_8);
            CliException nonFxs = assertThrows(
                    CliException.class, () -> run(command, List.of("activate", txtFile.toString())));
            assertNoLeakedTerms(nonFxs.getMessage());

            Path invalidFxs = tempDir.resolve("bad.fxs");
            Files.writeString(invalidFxs, "not-a-valid-license", StandardCharsets.UTF_8);
            RunResult invalid = run(command, List.of("activate", invalidFxs.toString()));
            assertEquals(McpServer.EXIT_LICENSE_ERROR, invalid.exit());
            assertNoLeakedTerms(invalid.err());

            RunResult signOut = run(command, List.of("signout"));
            assertEquals(0, signOut.exit());
            assertTrue(signOut.out().contains("Signed out of MCP."));
        } finally {
            if (previousUserHome == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", previousUserHome);
            }
        }
    }

    private static void assertNoLeakedTerms(String text) {
        String lower = text.toLowerCase();
        assertFalse(lower.contains("jwt"));
        assertFalse(lower.contains("rs256"));
        assertFalse(lower.contains("encrypt"));
        assertFalse(lower.contains("decrypt"));
        assertFalse(lower.contains("signature"));
        assertFalse(lower.contains("license.token"));
        assertFalse(lower.contains(".apiro-cli"));
    }

    private static RunResult run(LicenseCommand command, List<String> raw) {
        Arguments args = Arguments.parse(raw, command.valueOptions(), command.flagOptions());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = command.run(
                args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new RunResult(
                exit,
                out.toString(StandardCharsets.UTF_8),
                err.toString(StandardCharsets.UTF_8));
    }

    private record RunResult(int exit, String out, String err) {
    }
}
