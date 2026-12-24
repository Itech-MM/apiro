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
    public static final String WRITE_MODE_REVIEW = "review";
    public static final String WRITE_MODE_AUTO_APPLY = "auto-apply";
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
            Boolean suppressBodies,
            String writeMode) {
        public ProjectPolicy {
            environments = environments == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(environments));
            allowHosts = allowHosts == null ? List.of() : List.copyOf(allowHosts);
            writeMode = writeMode == null || writeMode.isBlank() ? null : writeMode.trim().toLowerCase(Locale.ROOT);
        }

        public ProjectPolicy(
                Map<String, EnvironmentPolicy> environments,
                List<String> allowHosts,
                Boolean suppressBodies) {
            this(environments, allowHosts, suppressBodies, null);
        }

        public String parsedWriteMode() {
            if (writeMode == null || writeMode.isBlank()) {
                return WRITE_MODE_REVIEW;
            }
            return switch (writeMode.trim().toLowerCase(Locale.ROOT)) {
                case WRITE_MODE_REVIEW -> WRITE_MODE_REVIEW;
                case WRITE_MODE_AUTO_APPLY -> WRITE_MODE_AUTO_APPLY;
                default -> throw new IllegalArgumentException(
                        "Invalid writeMode '" + writeMode + "' in mcp-policy.json. Use review or auto-apply.");
            };
        }

        public boolean autoApply() {
            return WRITE_MODE_AUTO_APPLY.equals(parsedWriteMode());
        }

        public ProjectPolicy withWriteMode(String nextWriteMode) {
            String normalized = normalizeWriteMode(nextWriteMode);
            return new ProjectPolicy(environments, allowHosts, suppressBodies, normalized);
        }
    }

    public record Limits(
            String preset,
            Integer timeoutSeconds,
            Integer maxConcurrentRuns,
            Integer outputBytes,
            Integer maxSendsPerSession,
            Integer rateLimitPerMinute,
            Boolean suppressBodies) {

        public Limits(
                Integer timeoutSeconds,
                Integer maxConcurrentRuns,
                Integer outputBytes,
                Integer maxSendsPerSession,
                Integer rateLimitPerMinute) {
            this(null, timeoutSeconds, maxConcurrentRuns, outputBytes, maxSendsPerSession, rateLimitPerMinute, null);
        }

        public static Limits defaults() {
            return new Limits(
                    UsageBudget.HIGH.id(),
                    UsageBudget.HIGH.timeoutSeconds(),
                    UsageBudget.HIGH.maxConcurrentRuns(),
                    UsageBudget.HIGH.outputBytes(),
                    UsageBudget.HIGH.maxSendsPerSession(),
                    UsageBudget.HIGH.rateLimitPerMinute(),
                    UsageBudget.HIGH.suppressBodies());
        }

        public UsageBudget parsedPreset() {
            if (preset == null || preset.isBlank()) {
                return null;
            }
            return UsageBudget.parse(preset);
        }

        public UsageBudget baseBudget() {
            UsageBudget parsed = parsedPreset();
            if (parsed != null && parsed.isPreset()) {
                return parsed;
            }
            return UsageBudget.HIGH;
        }

        public long effectiveTimeoutMillis() {
            int sec = timeoutSeconds == null || timeoutSeconds <= 0 ? baseBudget().timeoutSeconds() : timeoutSeconds;
            return sec * 1000L;
        }

        public int effectiveMaxConcurrency() {
            return maxConcurrentRuns == null || maxConcurrentRuns <= 0
                    ? baseBudget().maxConcurrentRuns()
                    : maxConcurrentRuns;
        }

        public int effectiveOutputBytes(int cliCap) {
            int resolved = outputBytes == null || outputBytes <= 0 ? baseBudget().outputBytes() : outputBytes;
            return cliCap <= 0 ? resolved : Math.min(cliCap, resolved);
        }

        public int effectiveSendBudget() {
            return maxSendsPerSession == null || maxSendsPerSession <= 0
                    ? baseBudget().maxSendsPerSession()
                    : maxSendsPerSession;
        }

        public int effectiveRateLimit() {
            return rateLimitPerMinute == null || rateLimitPerMinute <= 0
                    ? baseBudget().rateLimitPerMinute()
                    : rateLimitPerMinute;
        }

        public boolean effectiveSuppressBodies() {
            return suppressBodies == null ? baseBudget().suppressBodies() : suppressBodies;
        }

        public UsageBudget effectivePreset() {
            UsageBudget parsed = parsedPreset();
            if (parsed != null) {
                return parsed;
            }
            return UsageBudget.match(
                    (int) (effectiveTimeoutMillis() / 1000L),
                    effectiveMaxConcurrency(),
                    effectiveOutputBytes(0),
                    effectiveSendBudget(),
                    effectiveRateLimit(),
                    effectiveSuppressBodies());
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
            if (parsed.limits() != null) {
                parsed.limits().parsedPreset();
            }
            for (Map.Entry<String, ProjectPolicy> projEntry : parsed.projects().entrySet()) {
                ProjectPolicy pp = projEntry.getValue();
                if (pp == null) {
                    continue;
                }
                pp.parsedWriteMode();
                if (pp.environments() == null) {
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

    public static String normalizeWriteMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return WRITE_MODE_REVIEW;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case WRITE_MODE_REVIEW -> WRITE_MODE_REVIEW;
            case WRITE_MODE_AUTO_APPLY -> WRITE_MODE_AUTO_APPLY;
            default -> throw new IllegalArgumentException(
                    "Invalid writeMode '" + raw + "'. Use review or auto-apply.");
        };
    }

    public String writeModeFor(String project) {
        if (project == null || project.isBlank()) {
            return WRITE_MODE_REVIEW;
        }
        String wanted = project.trim();
        for (Map.Entry<String, ProjectPolicy> entry : projects.entrySet()) {
            if (entry.getKey() != null && entry.getKey().trim().equalsIgnoreCase(wanted)
                    && entry.getValue() != null) {
                return entry.getValue().parsedWriteMode();
            }
        }
        return WRITE_MODE_REVIEW;
    }

    public McpPolicyFile withProjectWriteMode(String project, String writeMode) {
        if (project == null || project.isBlank()) {
            return this;
        }
        String normalizedMode = normalizeWriteMode(writeMode);
        String wanted = project.trim();
        Map<String, ProjectPolicy> nextProjects = new LinkedHashMap<>();
        boolean updated = false;
        for (Map.Entry<String, ProjectPolicy> entry : projects.entrySet()) {
            String key = entry.getKey();
            ProjectPolicy value = entry.getValue();
            if (key != null && key.trim().equalsIgnoreCase(wanted)) {
                ProjectPolicy base = value == null ? new ProjectPolicy(Map.of(), List.of(), null, null) : value;
                nextProjects.put(key, base.withWriteMode(normalizedMode));
                updated = true;
            } else {
                nextProjects.put(key, value);
            }
        }
        if (!updated) {
            nextProjects.put(wanted, new ProjectPolicy(Map.of(), List.of(), null, normalizedMode));
        }
        return new McpPolicyFile(nextProjects, limits);
    }

    public static boolean isAutoApply(Path workspaceHome, String project) {
        LoadResult loaded = load(workspaceHome);
        if (!loaded.ok()) {
            return false;
        }
        return WRITE_MODE_AUTO_APPLY.equals(loaded.policy().writeModeFor(project));
    }

    public static void setProjectWriteMode(Path workspaceHome, String project, String writeMode) throws IOException {
        if (project == null || project.isBlank()) {
            throw new IllegalArgumentException("Project name is required.");
        }
        LoadResult loaded = load(workspaceHome);
        if (!loaded.ok()) {
            throw new IOException("Cannot update mcp-policy.json: " + loaded.error());
        }
        McpPolicyFile updated = loaded.policy().withProjectWriteMode(project, writeMode);
        updated.save(workspaceHome);
    }

    public PolicyContext toPolicyContext(Set<String> exposedProjects, boolean cliAllowUnsafe,
                                         Set<String> cliAllowedHosts, int cliOutputBytes) {
        Map<String, EnvironmentAccess> envAccess = new LinkedHashMap<>();
        Map<String, Boolean> envAllowUnsafe = new LinkedHashMap<>();
        Set<String> suppressBodies = new LinkedHashSet<>();
        Set<String> autoApplyProjects = new LinkedHashSet<>();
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
            if (pp.autoApply()) {
                autoApplyProjects.add(projKey);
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
                suppressBodies,
                limits.effectiveSuppressBodies(),
                autoApplyProjects);
    }
}
