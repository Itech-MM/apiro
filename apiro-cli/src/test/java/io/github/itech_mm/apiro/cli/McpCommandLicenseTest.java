package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.McpServerConfig;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McpCommandLicenseTest {

    @TempDir
    Path tempDir;

    @Test
    void rejectsRawLicenseFlagAndParsesLicenseFileAndRequireFlag() {
        McpCommand command = new McpCommand();
        assertFalse(command.valueOptions().contains("--license"));
        assertFalse(command.flagOptions().contains("--license"));
        assertThrows(CliException.class, () -> Arguments.parse(
                List.of("serve", "--license", "secret-jwt"), command.valueOptions(), command.flagOptions()));

        Path file = tempDir.resolve("apiro.lic");
        Arguments args = Arguments.parse(
                List.of("status", "--license-file", file.toString(), "--require-license", "--json"),
                command.valueOptions(),
                command.flagOptions());
        McpServerConfig config = McpCommand.buildConfig(args);
        assertEquals(file, config.licenseFile());
        assertTrue(config.requireLicense());
    }

    @Test
    void returnsExitCodeFourWhenRequireLicenseFails() {
        Assumptions.assumeTrue(System.getenv("APIRO_LICENSE_TOKEN") == null
                || System.getenv("APIRO_LICENSE_TOKEN").isBlank());
        String previousUserHome = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
        try {
            Path localToken = ProjectRegistry.standard().home().resolve(DefaultEntitlementService.LOCAL_TOKEN_FILE);
            Assumptions.assumeFalse(Files.isRegularFile(localToken));
            McpCommand command = new McpCommand();
            Arguments args = Arguments.parse(
                    List.of("status", "--license-file", tempDir.resolve("missing.lic").toString(), "--require-license"),
                    command.valueOptions(),
                    command.flagOptions());
            ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
            ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
            int exit = command.run(
                    args,
                    new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                    new PrintStream(errBytes, true, StandardCharsets.UTF_8));
            assertEquals(McpServer.EXIT_LICENSE_ERROR, exit);
            assertTrue(errBytes.toString(StandardCharsets.UTF_8).contains("license error"));
        } finally {
            if (previousUserHome == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", previousUserHome);
            }
        }
    }
}
