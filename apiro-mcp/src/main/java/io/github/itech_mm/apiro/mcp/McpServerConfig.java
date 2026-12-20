package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.policy.UsageBudget;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

public record McpServerConfig(
        Profile profile,
        Set<String> exposedProjects,
        boolean allowUnsafe,
        Set<String> allowedHosts,
        int outputBytes,
        Path workspaceHome,
        String serverVersion,
        Path licenseFile,
        boolean requireLicense,
        UsageBudget budget) {

    public static final int DEFAULT_OUTPUT_BYTES = 65536;
    public static final String DEFAULT_VERSION = "1.0.1";

    public McpServerConfig {
        profile = profile == null ? Profile.TEST : profile;
        exposedProjects = exposedProjects == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(exposedProjects));
        allowedHosts = allowedHosts == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(allowedHosts));
        outputBytes = outputBytes <= 0 ? DEFAULT_OUTPUT_BYTES : outputBytes;
        serverVersion = serverVersion == null || serverVersion.isBlank() ? DEFAULT_VERSION : serverVersion;
    }

    public McpServerConfig(
            Profile profile,
            Set<String> exposedProjects,
            boolean allowUnsafe,
            Set<String> allowedHosts,
            int outputBytes,
            Path workspaceHome,
            String serverVersion,
            Path licenseFile,
            boolean requireLicense) {
        this(profile, exposedProjects, allowUnsafe, allowedHosts, outputBytes, workspaceHome, serverVersion,
                licenseFile, requireLicense, null);
    }

    public McpServerConfig(
            Profile profile,
            Set<String> exposedProjects,
            boolean allowUnsafe,
            Set<String> allowedHosts,
            int outputBytes,
            Path workspaceHome,
            String serverVersion) {
        this(profile, exposedProjects, allowUnsafe, allowedHosts, outputBytes, workspaceHome, serverVersion,
                null, false, null);
    }

    public static McpServerConfig of(Profile profile, Set<String> exposedProjects) {
        return new McpServerConfig(profile, exposedProjects, false, Set.of(),
                DEFAULT_OUTPUT_BYTES, null, DEFAULT_VERSION, null, false, null);
    }
}
