package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.manifest.ManifestImporter;

import java.io.PrintStream;
import java.util.List;
import java.util.Optional;
import java.util.Set;

final class ImportReport {

    private ImportReport() {
    }

    static void warnings(List<String> warnings, PrintStream err) {
        warnings.forEach(warning -> err.println("apiro: warning: " + warning));
    }

    static void authVariables(Project project, String name, Set<String> variables, PrintStream out) {
        if (variables.isEmpty()) {
            return;
        }
        out.println("Authorization now uses these variables: " + String.join(", ", variables));
        out.println("Save their values in an environment:");
        String environment = "dev";
        if (project.environments().isEmpty()) {
            out.println("  apiro env add " + name + " " + environment);
        } else {
            environment = quoted(project.environments().get(0).name());
        }
        for (String variable : variables) {
            out.println("  apiro var set " + name + " " + variable + " -e " + environment + " --secret");
        }
    }

    private static String quoted(String text) {
        return text.contains(" ") ? "\"" + text + "\"" : text;
    }

    static Optional<String> baseUrl(Project project) {
        return project.variables().stream()
                .filter(variable -> variable.enabled()
                        && variable.key().equals(ManifestImporter.BASE_URL_VARIABLE))
                .map(Variable::value)
                .findFirst();
    }

    static void warnIfNoBaseUrl(Project project, String name, PrintStream err) {
        if (!ManifestImporter.hasBaseUrl(project)) {
            err.println("apiro: warning: no base URL is set. Set it with 'apiro update " + name
                    + " --base-url <url>'.");
        }
    }
}
