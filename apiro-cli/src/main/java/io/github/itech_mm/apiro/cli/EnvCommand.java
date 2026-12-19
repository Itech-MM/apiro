package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;

import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Presentation
public final class EnvCommand implements Command {

    private static final String JSON = "--json";
    private static final String MOCK = "--mock";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record EnvironmentLine(String id, String name, int variables, boolean mock) {
    }

    @Override
    public String name() {
        return "env";
    }

    @Override
    public String summary() {
        return "List, add and remove environments";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro env list <project> [--json]
                       apiro env add <project> <name> [--mock]
                       apiro env remove <project> <environment>

                An environment holds its own variables, set with 'apiro var set ... -e <name>'.
                Choose one when sending with 'apiro send ... -e <name>'.

                Removing an environment also removes its variables and secrets.
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of();
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON, MOCK);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        List<String> given = arguments.positionals();
        String action = given.isEmpty() ? "" : given.get(0);
        if (action.equals("list") && given.size() == 2) {
            if (arguments.flag(MOCK)) {
                throw new CliException(MOCK + " is only used with 'env add'");
            }
            list(ProjectFiles.open(given.get(1)).project(), arguments.flag(JSON), out);
            return 0;
        }
        if (arguments.flag(JSON)) {
            throw new CliException(JSON + " is only used with 'env list'");
        }
        if (action.equals("add") && given.size() == 3) {
            add(given.get(1), given.get(2).trim(), arguments.flag(MOCK), out);
            return 0;
        }
        if (arguments.flag(MOCK)) {
            throw new CliException(MOCK + " is only used with 'env add'");
        }
        if (action.equals("remove") && given.size() == 3) {
            remove(given.get(1), given.get(2), out);
            return 0;
        }
        throw new CliException("Expected 'list <project>', 'add <project> <name>' or "
                + "'remove <project> <environment>'");
    }

    private static void list(Project project, boolean json, PrintStream out) {
        List<EnvironmentLine> lines = project.environments().stream()
                .map(environment -> new EnvironmentLine(environment.id(), environment.name(),
                        environment.variables().size(), environment.mock()))
                .toList();
        if (json) {
            out.println(GSON.toJson(lines));
            return;
        }
        if (lines.isEmpty()) {
            out.println("No environments. Add one with 'apiro env add <project> <name>'.");
            return;
        }
        lines.forEach(line -> out.println("  " + line.id() + "  " + line.name() + "  (variables: "
                + line.variables() + ")" + (line.mock() ? " [mock]" : "")));
    }

    private static void add(String reference, String name, boolean mock, PrintStream out) throws IOException {
        if (name.isEmpty()) {
            throw new CliException("An environment needs a name");
        }
        String file = ProjectFiles.resolve(reference);
        ProjectStore.Opened opened = ProjectFiles.openFile(file);
        Project project = opened.project();
        if (project.environments().stream().anyMatch(environment -> environment.name().equalsIgnoreCase(name))) {
            throw new CliException("An environment named '" + name + "' already exists");
        }
        List<Environment> environments = new ArrayList<>(project.environments());
        environments.add(mock ? Environment.mock(name, List.of()) : Environment.of(name, List.of()));
        ProjectStore.save(ProjectEdits.withEnvironments(project, environments), opened.state(), Path.of(file));
        out.println("Added " + (mock ? "mock " : "") + "environment '" + name + "'");
    }

    private static void remove(String reference, String environmentReference, PrintStream out) throws IOException {
        String file = ProjectFiles.resolve(reference);
        ProjectStore.Opened opened = ProjectFiles.openFile(file);
        Project project = opened.project();
        Environment removed = ProjectLookup.environment(project, environmentReference);
        List<Environment> environments = new ArrayList<>(project.environments());
        environments.remove(removed);
        LocalState state = opened.state();
        if (state.activeEnvironmentId().equals(removed.id())) {
            state = state.withActiveEnvironment("");
        }
        ProjectStore.save(ProjectEdits.withEnvironments(project, environments), state, Path.of(file));
        out.println("Removed environment '" + removed.name() + "' (variables: " + removed.variables().size() + ")");
    }
}
