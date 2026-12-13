package io.github.itech_mm.apiro.service.project;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Configurable options controlling what is included when exporting a {@link io.github.itech_mm.apiro.model.Project}.
 */
public record ProjectExportOptions(
        ProjectTransferFormat format,
        boolean includeScenarios,
        boolean includeMocks,
        boolean includeEnvironments,
        Set<String> selectedEnvironmentIds,
        boolean includeSecrets) {

    public ProjectExportOptions {
        format = format == null ? ProjectTransferFormat.APIRO_JSON : format;
        selectedEnvironmentIds = selectedEnvironmentIds == null
                ? Set.of()
                : Set.copyOf(new LinkedHashSet<>(selectedEnvironmentIds));
    }

    public static ProjectExportOptions defaults() {
        return new ProjectExportOptions(
                ProjectTransferFormat.APIRO_JSON,
                true,
                true,
                true,
                Set.of(),
                false);
    }

    public boolean includesEnvironment(String environmentId) {
        if (!includeEnvironments) {
            return false;
        }
        return selectedEnvironmentIds.isEmpty() || selectedEnvironmentIds.contains(environmentId);
    }
}
