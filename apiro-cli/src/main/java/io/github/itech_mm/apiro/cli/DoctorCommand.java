package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.project.ProjectDoctor;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Issue;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Report;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.PrintStream;
import java.util.Set;

@Presentation
public final class DoctorCommand implements Command {

    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String JSON = "--json";
    private static final String FAIL = "--fail";

    @Override
    public String name() {
        return "doctor";
    }

    @Override
    public String summary() {
        return "Check a project for missing setup";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro doctor <project> [options]

                Checks a project for missing baseUrl, empty or unset secrets, unresolved
                variables, invalid JSON/XML bodies, missing upload files, broken scenario
                body overrides, and shadowed mock rules, then prints suggested fixes.

                Options:
                  -e, --env <environment>   Check against this environment (defaults to active)
                  --json                    Print the report as JSON
                  --fail                    Exit with code 1 when any error is found
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON, FAIL);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().size() != 1) {
            throw new CliException("Expected a project");
        }
        ProjectStore.Opened opened = ProjectFiles.open(arguments.positionals().get(0));
        Project project = opened.project();
        String reference = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        Environment environment = resolveEnvironment(project, opened, reference);
        String envId = environment == null ? "" : environment.id();

        Report report = ProjectDoctor.diagnose(project, opened.state(), envId);
        if (arguments.flag(JSON)) {
            SendOutput.json(out, report);
        } else {
            printText(out, report);
        }
        return arguments.flag(FAIL) && report.errorCount() > 0 ? 1 : 0;
    }

    private static Environment resolveEnvironment(Project project, ProjectStore.Opened opened, String reference) {
        if (reference != null) {
            return ProjectLookup.environment(project, reference);
        }
        String activeId = opened.state().activeEnvironmentId();
        if (!activeId.isBlank()) {
            return project.findEnvironment(activeId).orElse(null);
        }
        if (project.environments().size() == 1) {
            return project.environments().get(0);
        }
        return null;
    }

    private static void printText(PrintStream out, Report report) {
        String envSuffix = report.environmentName().isBlank() ? "" : " (environment: " + report.environmentName() + ")";
        out.println("Doctor: " + report.projectName() + envSuffix);
        if (report.issues().isEmpty()) {
            out.println("  All checks passed (0 errors, 0 warnings).");
            return;
        }
        out.println();
        for (Issue issue : report.issues()) {
            String tag = switch (issue.severity()) {
                case ERROR -> "[ERROR]";
                case WARNING -> "[WARN] ";
                case INFO -> "[INFO] ";
            };
            out.println("  " + tag + " " + issue.title());
            if (!issue.detail().isBlank()) {
                out.println("          " + issue.detail());
            }
            if (!issue.suggestedCommand().isBlank()) {
                out.println("          Fix: " + issue.suggestedCommand());
            }
        }
        out.println();
        out.println("Summary: " + report.errorCount() + " error(s), " + report.warningCount() + " warning(s).");
    }
}
