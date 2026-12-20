package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.LocalLicenseManager;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Presentation
public final class LicenseCommand implements Command {

    private static final String JSON = "--json";
    private static final DateTimeFormatter EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    @Override
    public String name() {
        return "license";
    }

    @Override
    public String summary() {
        return "Manage the local Apiro license";
    }

    @Override
    public String usage() {
        return """
                Usage:
                  apiro license status [--json]
                  apiro license device-id [--json]
                  apiro license activate <file.fxs>
                  apiro license signout

                Subcommands:
                  status                  Show current license status
                  device-id               Print this device's fingerprint
                  activate <file.fxs>     Activate MCP using a .fxs license file
                  signout                 Remove the saved license on this device

                Options:
                  --json                  Print status or device-id output as JSON

                Exit codes:
                  0  Success
                  1  Unexpected error
                  2  Usage or file error
                  4  License missing, invalid, or expired
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of();
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().isEmpty()) {
            throw new CliException("Expected a subcommand: status, device-id, activate, or signout");
        }
        String subcommand = arguments.positionals().get(0);
        return switch (subcommand) {
            case "status" -> {
                requireExactArgs(arguments.positionals(), 1, "status");
                yield status(arguments.flag(JSON), out);
            }
            case "device-id" -> {
                requireExactArgs(arguments.positionals(), 1, "device-id");
                yield deviceId(arguments.flag(JSON), out);
            }
            case "activate" -> {
                requireExactArgs(arguments.positionals(), 2, "activate <file.fxs>");
                yield activate(arguments.positionals().get(1), out, err);
            }
            case "signout" -> {
                requireExactArgs(arguments.positionals(), 1, "signout");
                yield signOut(out, err);
            }
            default -> throw new CliException(
                    "Unknown license subcommand '" + subcommand + "'. Use status, device-id, activate, or signout.");
        };
    }

    private static int status(boolean json, PrintStream out) {
        Path home = ProjectRegistry.standard().home();
        EntitlementResult result = LocalLicenseManager.check(home);
        List<String> features = List.copyOf(new TreeSet<>(result.features()));
        if (json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("active", result.allowed());
            payload.put("tier", result.tier());
            payload.put("features", features);
            payload.put("inGracePeriod", result.inGracePeriod());
            payload.put("graceDaysRemaining", result.graceDaysRemaining());
            payload.put("expiresAt", result.expiresAt() == null ? null : result.expiresAt().toString());
            payload.put("message", LocalLicenseManager.friendlyMessage(result));
            SendOutput.json(out, payload);
        } else if (result.allowed()) {
            String state = result.inGracePeriod()
                    ? "Grace period (" + result.graceDaysRemaining() + "d left)"
                    : "Active";
            if (!result.tier().isBlank()) {
                state += " · " + result.tier();
            }
            out.println("License:  " + state);
            if (!features.isEmpty()) {
                out.println("Features: " + String.join(", ", features));
            }
            if (result.expiresAt() != null) {
                out.println("Expires:  " + EXPIRY_FORMAT.format(result.expiresAt()));
            }
        } else {
            out.println("License: Inactive");
            out.println(LocalLicenseManager.friendlyMessage(result));
        }
        return result.allowed() ? 0 : McpServer.EXIT_LICENSE_ERROR;
    }

    private static int deviceId(boolean json, PrintStream out) {
        String id = LocalLicenseManager.deviceId();
        if (json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("deviceId", id);
            SendOutput.json(out, payload);
        } else {
            out.println(id);
            out.println();
            out.println("Send this device fingerprint to us to get a license file for this device.");
        }
        return 0;
    }

    private static int activate(String rawPath, PrintStream out, PrintStream err) {
        Path file;
        try {
            file = Path.of(rawPath.trim());
        } catch (InvalidPathException error) {
            throw new CliException("Invalid license file path.");
        }
        if (!LocalLicenseManager.isFxsFile(file)) {
            throw new CliException("Please provide a .fxs license file.");
        }
        if (!Files.isRegularFile(file)) {
            throw new CliException("License file not found.");
        }
        Path home = ProjectRegistry.standard().home();
        EntitlementResult result;
        try {
            result = LocalLicenseManager.activateFile(home, file);
        } catch (IOException error) {
            err.println("apiro: could not activate this license. Please try again.");
            return 1;
        }
        if (!result.allowed()) {
            err.println("apiro: license error: " + LocalLicenseManager.friendlyMessage(result));
            return McpServer.EXIT_LICENSE_ERROR;
        }
        EntitlementResult effective = LocalLicenseManager.check(home);
        if (LocalLicenseManager.isEnvSet() && !effective.allowed()) {
            err.println("apiro: license saved, but an environment license setting is taking priority.");
            return McpServer.EXIT_LICENSE_ERROR;
        }
        out.println("MCP access enabled.");
        return 0;
    }

    private static int signOut(PrintStream out, PrintStream err) {
        Path home = ProjectRegistry.standard().home();
        try {
            LocalLicenseManager.signOut(home);
        } catch (IOException error) {
            err.println("apiro: could not remove the saved license. Please try again.");
            return 1;
        }
        out.println("Signed out of MCP.");
        if (LocalLicenseManager.isEnvSet()) {
            out.println("Note: an environment license is still active on this device.");
        }
        return 0;
    }

    private static void requireExactArgs(List<String> positionals, int expected, String usageLabel) {
        if (positionals.size() != expected) {
            throw new CliException("Usage: apiro license " + usageLabel);
        }
    }
}
