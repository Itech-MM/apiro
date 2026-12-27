package io.github.itech_mm.apiro.mcp.policy;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

public record PolicyContext(
        Set<String> exposedProjects,
        boolean allowUnsafe,
        Set<String> allowedHosts,
        Map<String, EnvironmentAccess> environmentAccess,
        int outputBytes,
        Map<String, Boolean> environmentAllowUnsafe,
        Set<String> suppressBodiesProjects,
        boolean globalSuppressBodies,
        Set<String> autoApplyProjects) {

    public PolicyContext {
        exposedProjects = exposedProjects == null ? Set.of() : Set.copyOf(exposedProjects);
        allowedHosts = allowedHosts == null ? Set.of() : Set.copyOf(allowedHosts);
        environmentAccess = environmentAccess == null ? Map.of() : Map.copyOf(environmentAccess);
        outputBytes = outputBytes <= 0 ? 65536 : outputBytes;
        environmentAllowUnsafe = environmentAllowUnsafe == null ? Map.of() : Map.copyOf(environmentAllowUnsafe);
        suppressBodiesProjects = suppressBodiesProjects == null ? Set.of() : Set.copyOf(suppressBodiesProjects);
        autoApplyProjects = autoApplyProjects == null ? Set.of() : Set.copyOf(autoApplyProjects);
    }

    public PolicyContext(
            Set<String> exposedProjects,
            boolean allowUnsafe,
            Set<String> allowedHosts,
            Map<String, EnvironmentAccess> environmentAccess,
            int outputBytes,
            Map<String, Boolean> environmentAllowUnsafe,
            Set<String> suppressBodiesProjects,
            boolean globalSuppressBodies) {
        this(exposedProjects, allowUnsafe, allowedHosts, environmentAccess, outputBytes,
                environmentAllowUnsafe, suppressBodiesProjects, globalSuppressBodies, Set.of());
    }

    public PolicyContext(
            Set<String> exposedProjects,
            boolean allowUnsafe,
            Set<String> allowedHosts,
            Map<String, EnvironmentAccess> environmentAccess,
            int outputBytes,
            Map<String, Boolean> environmentAllowUnsafe,
            Set<String> suppressBodiesProjects) {
        this(exposedProjects, allowUnsafe, allowedHosts, environmentAccess, outputBytes,
                environmentAllowUnsafe, suppressBodiesProjects, false, Set.of());
    }

    public PolicyContext(
            Set<String> exposedProjects,
            boolean allowUnsafe,
            Set<String> allowedHosts,
            Map<String, EnvironmentAccess> environmentAccess,
            int outputBytes) {
        this(exposedProjects, allowUnsafe, allowedHosts, environmentAccess, outputBytes,
                Map.of(), Set.of(), false, Set.of());
    }

    public boolean isProjectExposed(String project) {
        if (project == null || project.isBlank()) {
            return false;
        }
        return exposedProjects.stream().anyMatch(name -> name.equalsIgnoreCase(project));
    }

    public EnvironmentAccess accessFor(String project, String environmentName, boolean isMock) {
        return accessFor(project, environmentName, isMock, null);
    }

    public EnvironmentAccess accessFor(
            String project,
            String environmentName,
            boolean isMock,
            io.github.itech_mm.apiro.model.EnvironmentAccess projectDeclaredAccess) {
        if (isMock) {
            return EnvironmentAccess.EXECUTE;
        }
        EnvironmentAccess local = null;
        if (project != null && environmentName != null) {
            String key = compoundKey(project, environmentName);
            local = environmentAccess.get(key);
        }
        EnvironmentAccess shared = EnvironmentAccess.fromModel(projectDeclaredAccess);
        EnvironmentAccess combined = EnvironmentAccess.strictest(shared, local);
        if (combined != null) {
            return combined;
        }
        if (io.github.itech_mm.apiro.model.EnvironmentAccess.looksProduction(environmentName)) {
            return EnvironmentAccess.READ;
        }
        if (io.github.itech_mm.apiro.model.EnvironmentAccess.looksLocalOrDev(environmentName)) {
            return EnvironmentAccess.EXECUTE;
        }
        return EnvironmentAccess.READ;
    }

    public boolean allowUnsafeFor(String project, String environmentName) {
        if (project != null && environmentName != null) {
            Boolean override = environmentAllowUnsafe.get(compoundKey(project, environmentName));
            if (override != null) {
                return override;
            }
        }
        return allowUnsafe;
    }

    public boolean isAutoApply(String project) {
        if (project == null || project.isBlank()) {
            return false;
        }
        return autoApplyProjects.contains(project.trim().toLowerCase(Locale.ROOT));
    }

    public boolean suppressBodiesFor(String project) {
        if (globalSuppressBodies) {
            return true;
        }
        if (project == null || project.isBlank()) {
            return false;
        }
        return suppressBodiesProjects.contains(project.trim().toLowerCase(Locale.ROOT));
    }

    public boolean isHostAllowed(String host, String environmentBaseHost) {
        if (host == null || host.isBlank()) {
            return true;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (environmentBaseHost != null && !environmentBaseHost.isBlank()
                && normalized.equals(environmentBaseHost.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return allowedHosts.stream().anyMatch(allowed -> normalized.equals(allowed.trim().toLowerCase(Locale.ROOT)));
    }

    private static String compoundKey(String project, String environmentName) {
        return project.trim().toLowerCase(Locale.ROOT) + ":" + environmentName.trim().toLowerCase(Locale.ROOT);
    }
}
