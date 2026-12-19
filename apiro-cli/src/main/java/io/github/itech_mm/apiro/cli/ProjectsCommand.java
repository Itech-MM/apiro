package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

@Presentation
public final class ProjectsCommand implements Command {

    private static final String JSON = "--json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record ProjectLine(String name, String file, String source, boolean found) {
    }

    @Override
    public String name() {
        return "projects";
    }

    @Override
    public String summary() {
        return "Show the projects you can use by name";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro projects [--json]

                Shows the registered projects and their files.
                The list is kept in the .apiro-cli folder of your user folder.
                Set APIRO_HOME to keep it somewhere else.

                Options:
                  --json   Print the list as JSON
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of();
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (!arguments.positionals().isEmpty()) {
            throw new CliException("This command takes no arguments");
        }
        List<ProjectLine> projects = ProjectRegistry.standard().entries().stream()
                .map(entry -> new ProjectLine(entry.name(), entry.file(), entry.source(),
                        exists(entry.file())))
                .toList();
        if (arguments.flag(JSON)) {
            out.println(GSON.toJson(projects));
            return 0;
        }
        if (projects.isEmpty()) {
            out.println("No projects yet. Create one with 'apiro import <name> --from <url or file>',");
            out.println("or register a project file with 'apiro add <name> <project-file>'.");
            return 0;
        }
        int width = projects.stream().mapToInt(project -> project.name().length()).max().orElse(1);
        for (ProjectLine project : projects) {
            out.println(String.format("  %-" + width + "s  %s%s", project.name(), project.file(),
                    project.found() ? "" : "  (file not found)"));
        }
        return 0;
    }

    private static boolean exists(String file) {
        try {
            return Files.isRegularFile(Path.of(file));
        } catch (InvalidPathException error) {
            return false;
        }
    }
}
