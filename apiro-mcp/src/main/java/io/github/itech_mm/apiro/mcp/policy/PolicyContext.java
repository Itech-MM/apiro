package io.github.itech_mm.apiro.mcp.policy;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

public record PolicyContext(Set<String> exposedProjects, boolean allowUnsafe, Set<String> allowedHosts,
                            Map<String, EnvironmentAccess> environmentAccess, int outputBytes) {

    public PolicyContext {
        exposedProjects = exposedProjects == null ? Set.of() : Set.copyOf(exposedProjects);
        allowedHosts = allowedHosts == null ? Set.of() : Set.copyOf(allowedHosts);
        environmentAccess = environmentAccess == null ? Map.of() : Map.copyOf(environmentAccess);
        outputBytes = outputBytes <= 0 ? 65536 : outputBytes;
    }

    public boolean isProjectExposed(String project) {
        if (project == null || project.isBlank()) {
            return false;
        }
        return exposedProjects.stream().anyMatch(name -> name.equalsIgnoreCase(project));
    }

    public EnvironmentAccess accessFor(String project, String environmentName, boolean isMock) {
        if (isMock) {
            return EnvironmentAccess.EXECUTE;
        }
        if (project != null && environmentName != null) {
            String key = project.toLowerCase(Locale.ROOT) + ":" + environmentName.toLowerCase(Locale.ROOT);
            if (environmentAccess.containsKey(key)) {
                return environmentAccess.get(key);
            }
        }
        String normalized = environmentName == null ? "" : environmentName.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("prod") || normalized.equals("production") || normalized.startsWith("prod-")
                || normalized.endsWith("-prod")) {
            return EnvironmentAccess.READ;
        }
        return EnvironmentAccess.EXECUTE;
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
}
