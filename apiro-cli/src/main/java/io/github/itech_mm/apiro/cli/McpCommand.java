package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.mcp.McpServer;
import io.github.itech_mm.apiro.mcp.McpServerConfig;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Profile;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.PrintStream;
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
    private static final String ALLOW_UNSAFE = "--allow-unsafe";
    private static final String JSON = "--json";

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
                  --json                  Print status as JSON
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(PROJECT, PROFILE, ALLOW_HOST, OUTPUT_BYTES);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(ALLOW_UNSAFE, JSON);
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
            case "status" -> status(config, arguments.flag(JSON), out);
            default -> throw new CliException("Unknown mcp subcommand '" + subcommand + "'. Use serve or status.");
        };
    }

    private static int serve(McpServerConfig config, PrintStream out, PrintStream err) {
        PrintStream previousOut = System.out;
        System.setOut(err);
        try {
            McpServer server = McpServer.create(config);
            server.serveStdio(System.in, out, err);
            return 0;
        } finally {
            System.setOut(previousOut);
        }
    }

    private static int status(McpServerConfig config, boolean json, PrintStream out) {
        McpServer server = McpServer.create(config);
        ProjectRegistry registry = server.context().workspace().registry();
        List<String> registered = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String name : config.exposedProjects()) {
            if (registry.find(name).isPresent()) {
                registered.add(name);
            } else {
                missing.add(name);
            }
        }
        List<String> tools = server.registry().list().stream().map(McpTool::name).toList();
        if (json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("version", config.serverVersion());
            payload.put("profile", config.profile().name().toLowerCase());
            payload.put("exposedProjects", List.copyOf(config.exposedProjects()));
            payload.put("missingProjects", missing);
            payload.put("allowUnsafe", config.allowUnsafe());
            payload.put("allowedHosts", List.copyOf(config.allowedHosts()));
            payload.put("outputBytes", config.outputBytes());
            payload.put("toolCount", tools.size());
            payload.put("tools", tools);
            SendOutput.json(out, payload);
            return 0;
        }
        out.println("MCP Server: apiro-mcp v" + config.serverVersion());
        out.println("  Profile:      " + config.profile().name().toLowerCase());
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
        return 0;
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
        return new McpServerConfig(
                profile,
                projects,
                arguments.flag(ALLOW_UNSAFE),
                hosts,
                outputBytes,
                null,
                Banner.version());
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
