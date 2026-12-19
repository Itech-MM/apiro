package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.McpServerConfig;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Profile;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Presentation
public final class McpCommand implements Command {

    private static final String PROJECT = "--project";
    private static final String PROFILE = "--profile";
    private static final String ALLOW_HOST = "--allow-host";
    private static final String OUTPUT_BYTES = "--output-bytes";
    private static final String LICENSE_FILE = "--license-file";
    private static final String ALLOW_UNSAFE = "--allow-unsafe";
    private static final String REQUIRE_LICENSE = "--require-license";
    private static final String JSON = "--json";

    @Use
    private RequestExecutor executor;

    @Override
    public String name() {
        return "mcp";
    }

    @Override
    public String summary() {
        return "Serve Apiro tools over MCP (stdio)";
    }

    @Override
    public String usage() {
        return """
                Usage:
                  apiro mcp serve [options]
                  apiro mcp status [options]

                Subcommands:
                  serve                   Start the stdio MCP server (stdout is JSON-RPC only)
                  status                  Print the effective MCP server configuration

                Options:
                  --project <name>        Expose a registered CLI project (repeatable)
                  --profile <name>        Tool profile: explore, test, build, full (default: test)
                  --allow-unsafe          Allow non-safe HTTP methods when execute tools are enabled
                  --allow-host <host>     Allow requests to an extra host (repeatable)
                  --output-bytes <n>      Maximum response body bytes per tool call (default: 65536)
                  --license-file <path>   Read the license token from a file (env APIRO_LICENSE_TOKEN takes priority)
                  --require-license       Exit with code 4 on startup if no valid license is found
                  --json                  Print status as JSON

                Exit codes:
                  0  Success
                  1  Unexpected error
                  2  Usage or workspace error
                  4  License missing, invalid, or expired (with --require-license)
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(PROJECT, PROFILE, ALLOW_HOST, OUTPUT_BYTES, LICENSE_FILE);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(ALLOW_UNSAFE, REQUIRE_LICENSE, JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().isEmpty()) {
            throw new CliException("Expected a subcommand: serve or status");
        }
        String subcommand = arguments.positionals().get(0);
        if (arguments.positionals().size() > 1) {
            throw new CliException("Unexpected argument '" + arguments.positionals().get(1) + "'");
        }
        McpServerConfig config = buildConfig(arguments);
        return switch (subcommand) {
            case "serve" -> serve(config, out, err);
            case "status" -> status(config, arguments.flag(JSON), out, err);
            default -> throw new CliException("Unknown mcp subcommand '" + subcommand + "'. Use serve or status.");
        };
    }

    private int serve(McpServerConfig config, PrintStream out, PrintStream err) {
        PrintStream previousOut = System.out;
        System.setOut(err);
        try {
            McpServer server = McpServer.create(config, executor);
            if (config.requireLicense()) {
                EntitlementResult entitlement = server.context().entitlements().check(Feature.MCP_SERVER);
                if (!entitlement.allowed()) {
                    err.println("apiro: license error (" + entitlement.reason().name() + "): " + entitlement.message());
                    return McpServer.EXIT_LICENSE_ERROR;
                }
            }
            server.serveStdio(System.in, out, err);
            return 0;
        } finally {
            System.setOut(previousOut);
        }
    }

    private static int status(McpServerConfig config, boolean json, PrintStream out, PrintStream err) {
        McpServer server = McpServer.create(config);
        EntitlementResult license = server.context().entitlements().check(Feature.MCP_SERVER);
        EntitlementResult proposals = server.context().entitlements().check(Feature.MCP_PROPOSALS);
        ProjectRegistry registry = server.context().workspace().registry();
        List<String> missing = new ArrayList<>();
        for (String name : config.exposedProjects()) {
            if (registry.find(name).isEmpty()) {
                missing.add(name);
            }
        }
        List<String> tools = server.registry().list().stream().map(McpTool::name).toList();
        if (json) {
            Map<String, Object> licenseMap = new LinkedHashMap<>();
            licenseMap.put("allowed", license.allowed());
            licenseMap.put("reason", license.reason().name());
            licenseMap.put("tier", license.tier());
            licenseMap.put("expiresAt", license.expiresAt() == null ? null : license.expiresAt().toString());
            licenseMap.put("inGracePeriod", license.inGracePeriod());
            licenseMap.put("graceDaysRemaining", license.graceDaysRemaining());
            licenseMap.put("proposalsEnabled", proposals.allowed());
            licenseMap.put("source", server.context().licenseSourceName());
            licenseMap.put("message", license.message());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("version", config.serverVersion());
            payload.put("profile", config.profile().name().toLowerCase());
            payload.put("exposedProjects", List.copyOf(config.exposedProjects()));
            payload.put("missingProjects", missing);
            payload.put("allowUnsafe", config.allowUnsafe());
            payload.put("allowedHosts", List.copyOf(config.allowedHosts()));
            payload.put("outputBytes", config.outputBytes());
            payload.put("license", licenseMap);
            payload.put("toolCount", tools.size());
            payload.put("tools", tools);
            SendOutput.json(out, payload);
        } else {
            out.println("MCP Server: apiro-mcp v" + config.serverVersion());
            out.println("  Profile:      " + config.profile().name().toLowerCase());
            out.println("  License:      " + formatLicense(license, server.context().licenseSourceName()));
            out.println("  Projects:     " + (config.exposedProjects().isEmpty()
                    ? "(none - pass --project <name>)"
                    : String.join(", ", config.exposedProjects())));
            if (!missing.isEmpty()) {
                out.println("  Missing:      " + String.join(", ", missing));
            }
            out.println("  Allow unsafe: " + config.allowUnsafe());
            out.println("  Extra hosts:  " + (config.allowedHosts().isEmpty()
                    ? "(none)"
                    : String.join(", ", config.allowedHosts())));
            out.println("  Output bytes: " + config.outputBytes());
            out.println("  Tools (" + tools.size() + "):   " + String.join(", ", tools));
        }
        if (config.requireLicense() && !license.allowed()) {
            err.println("apiro: license error (" + license.reason().name() + "): " + license.message());
            return McpServer.EXIT_LICENSE_ERROR;
        }
        return 0;
    }

    private static String formatLicense(EntitlementResult license, String source) {
        StringBuilder text = new StringBuilder();
        text.append(license.allowed() ? "ACTIVE" : license.reason().name());
        if (!license.tier().isBlank()) {
            text.append(" (tier: ").append(license.tier()).append(')');
        }
        if (license.expiresAt() != null) {
            text.append(", expires ").append(license.expiresAt());
        }
        if (license.inGracePeriod()) {
            text.append(", grace days remaining: ").append(license.graceDaysRemaining());
        }
        text.append(" [source: ").append(source).append(']');
        return text.toString();
    }

    static McpServerConfig buildConfig(Arguments arguments) {
        Profile profile;
        try {
            profile = Profile.parse(arguments.value(PROFILE));
        } catch (IllegalArgumentException error) {
            throw new CliException(error.getMessage());
        }
        Set<String> projects = cleanSet(arguments.values(PROJECT));
        Set<String> hosts = cleanSet(arguments.values(ALLOW_HOST));
        int outputBytes = McpServerConfig.DEFAULT_OUTPUT_BYTES;
        String rawBytes = arguments.value(OUTPUT_BYTES);
        if (rawBytes != null) {
            try {
                outputBytes = Integer.parseInt(rawBytes.trim());
            } catch (NumberFormatException error) {
                throw new CliException("Option --output-bytes must be a positive integer");
            }
            if (outputBytes <= 0) {
                throw new CliException("Option --output-bytes must be a positive integer");
            }
        }
        String rawLicenseFile = arguments.value(LICENSE_FILE);
        Path licenseFile = rawLicenseFile == null || rawLicenseFile.isBlank() ? null : Path.of(rawLicenseFile.trim());
        return new McpServerConfig(
                profile,
                projects,
                arguments.flag(ALLOW_UNSAFE),
                hosts,
                outputBytes,
                null,
                Banner.version(),
                licenseFile,
                arguments.flag(REQUIRE_LICENSE));
    }

    private static Set<String> cleanSet(List<String> values) {
        Set<String> cleaned = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                cleaned.add(value.trim());
            }
        }
        return cleaned;
    }
}
