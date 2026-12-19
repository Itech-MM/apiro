package io.github.itech_mm.apiro.service.workspace;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public final class ProjectLookup {

    public record Found(RequestItem request, String path) {
    }

    public record FoundScenario(ScenarioItem scenario, String path) {
    }

    private ProjectLookup() {
    }

    public static Found request(Project project, String id) {
        List<Found> all = new ArrayList<>();
        collect(project.items(), "", all);
        for (Found found : all) {
            if (found.request().id().equals(id)) {
                return found;
            }
        }
        throw new WorkspaceException("No request with id '" + id + "'. Run 'apiro list <project>' to see the ids.");
    }

    public static Environment environment(Project project, String reference) {
        for (Environment environment : project.environments()) {
            if (environment.id().equals(reference)) {
                return environment;
            }
        }
        List<Environment> matches = project.environments().stream()
                .filter(environment -> environment.name().equals(reference))
                .toList();
        if (matches.isEmpty()) {
            matches = project.environments().stream()
                    .filter(environment -> environment.name().equalsIgnoreCase(reference))
                    .toList();
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            String choices = matches.stream()
                    .map(environment -> "  " + environment.id() + "  " + environment.name())
                    .collect(Collectors.joining(System.lineSeparator()));
            throw new WorkspaceException("More than one environment is named '" + reference + "'. Use one of these ids:"
                    + System.lineSeparator() + choices);
        }
        if (project.environments().isEmpty()) {
            throw new WorkspaceException("Unknown environment '" + reference + "'. This project has no environments.");
        }
        throw new WorkspaceException("Unknown environment '" + reference + "'. Available: " + environmentNames(project));
    }

    public record FolderPath(Folder folder, String path) {
    }

    public static List<FolderPath> folders(Project project) {
        List<FolderPath> result = new ArrayList<>();
        collectFolders(project.items(), "", result);
        return result;
    }

    public static FolderPath folder(Project project, String reference) {
        List<FolderPath> all = folders(project);
        for (FolderPath candidate : all) {
            if (candidate.folder().id().equals(reference)) {
                return candidate;
            }
        }
        List<FolderPath> matches = all.stream()
                .filter(candidate -> candidate.path().equals(reference) || candidate.folder().name().equals(reference))
                .toList();
        if (matches.isEmpty()) {
            matches = all.stream()
                    .filter(candidate -> candidate.path().equalsIgnoreCase(reference)
                            || candidate.folder().name().equalsIgnoreCase(reference))
                    .toList();
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            String choices = matches.stream()
                    .map(candidate -> "  " + candidate.folder().id() + "  " + candidate.path())
                    .collect(Collectors.joining(System.lineSeparator()));
            throw new WorkspaceException("More than one folder is named '" + reference + "'. Use one of these ids:"
                    + System.lineSeparator() + choices);
        }
        throw new WorkspaceException("Unknown folder '" + reference + "'. Run 'apiro list <project>' to see the folders.");
    }

    private static void collectFolders(List<ProjectItem> items, String prefix, List<FolderPath> result) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                String path = prefix + folder.name();
                result.add(new FolderPath(folder, path));
                collectFolders(folder.items(), path + " / ", result);
            }
        }
    }

    public static List<FoundScenario> scenarios(Project project) {
        List<FoundScenario> result = new ArrayList<>();
        collectScenarios(project.items(), "", result);
        return result;
    }

    public static FoundScenario scenario(Project project, String reference) {
        List<FoundScenario> all = scenarios(project);
        for (FoundScenario candidate : all) {
            if (candidate.scenario().id().equals(reference)) {
                return candidate;
            }
        }
        List<FoundScenario> matches = all.stream()
                .filter(candidate -> candidate.path().equals(reference) || candidate.scenario().name().equals(reference))
                .toList();
        if (matches.isEmpty()) {
            matches = all.stream()
                    .filter(candidate -> candidate.path().equalsIgnoreCase(reference)
                            || candidate.scenario().name().equalsIgnoreCase(reference))
                    .toList();
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            String choices = matches.stream()
                    .map(candidate -> "  " + candidate.scenario().id() + "  " + candidate.path())
                    .collect(Collectors.joining(System.lineSeparator()));
            throw new WorkspaceException("More than one scenario is named '" + reference + "'. Use one of these ids:"
                    + System.lineSeparator() + choices);
        }
        throw new WorkspaceException("No scenario '" + reference + "'. Run 'apiro scenario list <project>' to see scenarios.");
    }

    private static void collectScenarios(List<ProjectItem> items, String prefix, List<FoundScenario> result) {
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario) {
                result.add(new FoundScenario(scenario, prefix + scenario.name()));
            } else if (item instanceof Folder folder) {
                collectScenarios(folder.items(), prefix + folder.name() + " / ", result);
            }
        }
    }

    public static String environmentNames(Project project) {
        return project.environments().stream().map(Environment::name).collect(Collectors.joining(", "));
    }

    private static void collect(List<ProjectItem> items, String prefix, List<Found> result) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                result.add(new Found(request, prefix + request.name()));
            } else if (item instanceof Folder folder) {
                collect(folder.items(), prefix + folder.name() + " / ", result);
            }
        }
    }
}
