package io.github.itech_mm.apiro.mcp.policy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Local MCP policy file (~/.apiro-cli/mcp-policy.json).
 * Local settings tighten project settings and configure execution limits.
 */
public record McpPolicyFile(Map<String, ProjectPolicy> projects, Limits limits) {

    public static final String FILE_NAME = "mcp-policy.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record EnvironmentPolicy(String access, Boolean allowUnsafe) {
        public EnvironmentAccess parsedAccess() {
            if (access == null || access.isBlank()) {
                return null;
            }
            return switch (access.trim().toLowerCase(Locale.ROOT)) {
                case "none", "blocked", "deny" -> EnvironmentAccess.NONE;
                case "read", "readonly", "read-only" -> EnvironmentAccess.READ;
                case "execute", "exec", "run" -> EnvironmentAccess.EXECUTE;
                default -> throw new IllegalArgumentException(
                        "Invalid access '" + access + "' in mcp-policy.json. Use none, read, or execute.");
            };
        }
    }

    public record ProjectPolicy(
            Map<String, EnvironmentPolicy> environments,
            List<String> allowHosts,
            Boolean suppressBodies) {
        public ProjectPolicy {
            environments = environments == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(environments));
            allowHosts = allowHosts == null ? List.of() : List.copyOf(allowHosts);
        }
    }

    public record Limits(
            Integer timeoutSeconds,
            Integer maxConcurrentRuns,
            Integer outputBytes,
            Integer maxSendsPerSession,
            Integer rateLimitPerMinute) {

        public static Limits defaults() {
            return new Limits(120, 2, 65536, 500, 60);
        }

        public long effectiveTimeoutMillis() {
            int sec = timeoutSeconds == null || timeoutSeconds <= 0 ? 120 : timeoutSeconds;
            return sec * 1000L;
        }

        public int effectiveMaxConcurrency() {
            return maxConcurrentRuns == null || maxConcurrentRuns <= 0 ? 2 : maxConcurrentRuns;
        }

        public int effectiveOutputBytes(int cliCap) {
            if (outputBytes == null || outputBytes <= 0) {
                return cliCap <= 0 ? 65536 : cliCap;
            }
            return cliCap <= 0 ? outputBytes : Math.min(cliCap, outputBytes);
        }

        public int effectiveSendBudget() {
            return maxSendsPerSession == null || maxSendsPerSession <= 0 ? 500 : maxSendsPerSession;
        }

        public int effectiveRateLimit() {
            return rateLimitPerMinute == null || rateLimitPerMinute <= 0 ? 60 : rateLimitPerMinute;
        }
    }

    public record LoadResult(McpPolicyFile policy, Path file, boolean exists, String error) {
        public boolean ok() {
            return error == null || error.isBlank();
        }
    }

    public McpPolicyFile {
        projects = projects == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(projects));
        limits = limits == null ? Limits.defaults() : limits;
    }

    public static McpPolicyFile empty() {
        return new McpPolicyFile(Map.of(), Limits.defaults());
    }

    public static Path pathFor(Path workspaceHome) {
        return workspaceHome == null ? null : workspaceHome.resolve(FILE_NAME);
    }

    public static LoadResult load(Path workspaceHome) {
        Path file = pathFor(workspaceHome);
        if (file == null || !Files.isRegularFile(file)) {
            return new LoadResult(empty(), file, false, "");
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return new LoadResult(empty(), file, true, "");
            }
            McpPolicyFile parsed = GSON.fromJson(raw, McpPolicyFile.class);
            if (parsed == null) {
                return new LoadResult(empty(), file, true, "");
            }
            // Validate enum strings eagerly so doctor/status catch typos immediately.
            for (Map.Entry<String, ProjectPolicy> projEntry : parsed.projects().entrySet()) {
                ProjectPolicy pp = projEntry.getValue();
                if (pp == null || pp.environments() == null) {
                    continue;
                }
                for (Map.Entry<String, EnvironmentPolicy> envEntry : pp.environments().entrySet()) {
                    if (envEntry.getValue() != null) {
                        envEntry.getValue().parsedAccess();
                    }
                }
            }
            return new LoadResult(parsed, file, true, "");
        } catch (IOException | JsonParseException | IllegalArgumentException error) {
            return new LoadResult(empty(), file, true, error.getMessage());
        }
    }

    public void save(Path workspaceHome) throws IOException {
        Path file = pathFor(workspaceHome);
        if (file == null) {
            throw new IOException("Workspace home directory is not configured.");
        }
        AtomicFiles.write(file, GSON.toJson(this));
    }

    public PolicyContext toPolicyContext(Set<String> exposedProjects, boolean cliAllowUnsafe,
                                         Set<String> cliAllowedHosts, int cliOutputBytes) {
        Map<String, EnvironmentAccess> envAccess = new LinkedHashMap<>();
        Map<String, Boolean> envAllowUnsafe = new LinkedHashMap<>();
        Set<String> suppressBodies = new LinkedHashSet<>();
        Set<String> hosts = new LinkedHashSet<>(cliAllowedHosts == null ? Set.of() : cliAllowedHosts);

        for (Map.Entry<String, ProjectPolicy> projEntry : projects.entrySet()) {
            String projKey = projEntry.getKey() == null ? "" : projEntry.getKey().trim().toLowerCase(Locale.ROOT);
            ProjectPolicy pp = projEntry.getValue();
            if (projKey.isEmpty() || pp == null) {
                continue;
            }
            if (Boolean.TRUE.equals(pp.suppressBodies())) {
                suppressBodies.add(projKey);
            }
            for (String host : pp.allowHosts()) {
                if (host != null && !host.isBlank()) {
                    hosts.add(host.trim().toLowerCase(Locale.ROOT));
                }
            }
            for (Map.Entry<String, EnvironmentPolicy> envEntry : pp.environments().entrySet()) {
                String envKey = envEntry.getKey() == null ? "" : envEntry.getKey().trim().toLowerCase(Locale.ROOT);
                EnvironmentPolicy ep = envEntry.getValue();
                if (envKey.isEmpty() || ep == null) {
                    continue;
                }
                String compound = projKey + ":" + envKey;
                EnvironmentAccess access = ep.parsedAccess();
                if (access != null) {
                    envAccess.put(compound, access);
                }
                if (ep.allowUnsafe() != null) {
                    envAllowUnsafe.put(compound, ep.allowUnsafe());
                }
            }
        }
        int effectiveBytes = limits.effectiveOutputBytes(cliOutputBytes);
        return new PolicyContext(
                exposedProjects,
                cliAllowUnsafe,
                hosts,
                envAccess,
                effectiveBytes,
                envAllowUnsafe,
                suppressBodies);
    }
}
