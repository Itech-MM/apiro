package io.github.itech_mm.apiro.repository;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ProjectJson {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .registerTypeAdapter(ProjectItem.class, new ProjectItemAdapter())
            .create();

    private ProjectJson() {
    }

    public static String toJson(Project project) {
        return GSON.toJson(stamped(project));
    }

    public static Project fromJson(String json) {
        Project project = GSON.fromJson(json, Project.class);
        if (project == null) {
            throw new JsonParseException("Project JSON is empty");
        }
        if (!Project.FORMAT.equals(project.format())) {
            throw new JsonParseException("Not an Apiro project file");
        }
        if (project.version() > Project.CURRENT_VERSION) {
            throw new JsonParseException("Project file was saved by a newer version of Apiro");
        }
        return project;
    }

    private static Project stamped(Project project) {
        int version = requiredVersion(project.items(),
                project.computed().isEmpty() ? Project.BASE_VERSION : Project.COMPUTED_VERSION);
        if (!project.prerequisites().isEmpty()) {
            version = Math.max(version, Project.PREREQUISITES_VERSION);
        }
        if (!project.mocks().isEmpty() || project.environments().stream().anyMatch(Environment::mock)) {
            version = Math.max(version, Project.MOCKS_VERSION);
        }
        if (project.environments().stream().anyMatch(env -> env.access() != null)) {
            version = Math.max(version, Project.ENVIRONMENT_ACCESS_VERSION);
        }
        if (version == project.version()) {
            return project;
        }
        return new Project(project.format(), version, project.id(), project.name(), project.description(),
                project.settings(), project.auth(), project.headers(), project.variables(),
                project.environments(), project.items(), project.computed(), project.prerequisites(), project.mocks(),
                project.mockProfile());
    }

    private static int requiredVersion(List<ProjectItem> items, int found) {
        int version = found;
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario) {
                version = Math.max(version, Project.SCENARIO_VERSION);
                for (Step step : scenario.steps()) {
                    if (step.isEnd()) {
                        version = Math.max(version, Project.END_STEP_VERSION);
                    }
                    if (step.auth() != null) {
                        version = Math.max(version, Project.STEP_AUTH_VERSION);
                    }
                    if (!step.headers().isEmpty()) {
                        version = Math.max(version, Project.HEADERS_VERSION);
                    }
                    if (step.bodyOverride() != null) {
                        version = Math.max(version, Project.OVERRIDES_VERSION);
                    }
                    if (!step.query().isEmpty() || !step.urlOverride().isBlank()) {
                        version = Math.max(version, Project.STEP_REQUEST_OVERRIDES_VERSION);
                    }
                }
                if (usesBranches(scenario)) {
                    version = Math.max(version, Project.BRANCHES_VERSION);
                }
                if (usesLoopsOrData(scenario)) {
                    version = Math.max(version, Project.LOOPS_DATA_VERSION);
                }
            } else if (item instanceof Folder folder) {
                if (!folder.computed().isEmpty()) {
                    version = Math.max(version, Project.COMPUTED_VERSION);
                }
                if (!folder.prerequisites().isEmpty()) {
                    version = Math.max(version, Project.PREREQUISITES_VERSION);
                }
                version = requiredVersion(folder.items(), version);
            } else if (item instanceof RequestItem request) {
                if (request.manifestEndpointId() != null) {
                    version = Math.max(version, Project.MANIFEST_VERSION);
                }
                if (!request.computed().isEmpty()) {
                    version = Math.max(version, Project.COMPUTED_VERSION);
                }
                if (!request.captures().isEmpty()) {
                    version = Math.max(version, Project.CAPTURES_VERSION);
                }
                if (!request.prerequisites().isEmpty()) {
                    version = Math.max(version, Project.PREREQUISITES_VERSION);
                }
            }
        }
        return version;
    }

    private static boolean usesBranches(ScenarioItem scenario) {
        if (scenario.edges().isEmpty()) {
            return false;
        }
        Map<String, Integer> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        for (Edge edge : scenario.edges()) {
            if (edge.isConditional() || !edge.label().isBlank()) {
                return true;
            }
            if (outgoing.merge(edge.from(), 1, Integer::sum) > 1) {
                return true;
            }
            if (incoming.merge(edge.to(), 1, Integer::sum) > 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean usesLoopsOrData(ScenarioItem scenario) {
        if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
            return true;
        }
        for (Edge edge : scenario.edges()) {
            if (edge.isLoopConfigured() || edge.delayMillis() > 0) {
                return true;
            }
        }
        return false;
    }
}
