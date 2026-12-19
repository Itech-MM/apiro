package io.github.itech_mm.apiro.service.workspace;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.nio.file.Path;
import java.util.List;

public final class ProjectWorkspace {

    private final ProjectRegistry registry;

    public ProjectWorkspace(ProjectRegistry registry) {
        this.registry = registry;
    }

    public static ProjectWorkspace standard() {
        return new ProjectWorkspace(ProjectRegistry.standard());
    }

    public static ProjectWorkspace at(Path home) {
        return new ProjectWorkspace(new ProjectRegistry(home));
    }

    public ProjectRegistry registry() {
        return registry;
    }

    public List<ProjectRegistry.Entry> listProjects() {
        return registry.entries();
    }

    public String resolve(String reference) {
        return ProjectFiles.resolve(registry, reference);
    }

    public ProjectStore.Opened open(String reference) {
        return ProjectFiles.open(registry, reference);
    }

    public ProjectStore.Opened openFile(String file) {
        return ProjectFiles.openFile(file);
    }

    public ProjectLookup.Found findRequest(Project project, String id) {
        return ProjectLookup.request(project, id);
    }

    public Environment findEnvironment(Project project, String reference) {
        return ProjectLookup.environment(project, reference);
    }

    public List<ProjectLookup.FolderPath> folders(Project project) {
        return ProjectLookup.folders(project);
    }

    public ProjectLookup.FolderPath findFolder(Project project, String reference) {
        return ProjectLookup.folder(project, reference);
    }

    public List<ProjectLookup.FoundScenario> scenarios(Project project) {
        return ProjectLookup.scenarios(project);
    }

    public ProjectLookup.FoundScenario findScenario(Project project, String reference) {
        return ProjectLookup.scenario(project, reference);
    }

    public RequestDetails requestDetails(Project project, ProjectLookup.Found found, Environment environment) {
        return RequestDetails.of(project, found, environment);
    }
}
