package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestImporter;
import io.github.itech_mm.apiro.service.manifest.ManifestReimport;

import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

@Presentation
public final class ImportCommand implements Command {

    private static final String FROM = "--from";
    private static final String BASE_URL = "--base-url";
    private static final String TOKEN = "--token";

    @Override
    public String name() {
        return "import";
    }

    @Override
    public String summary() {
        return "Create a project from a manifest";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro import <name> --from <url or file> [options]

                Creates a new project from an Apiro manifest (URL or file), an OpenAPI 3.x /
                Swagger 2.0 JSON spec, or a Postman Collection v2.x JSON file, and saves it in the .apiro-cli folder of your user folder.
                Set APIRO_HOME to keep it somewhere else.

                The source is remembered, so 'apiro update <name>' can import it again.

                Options:
                  --from <url|file>   Manifest address (http or https) or file
                  --base-url <url>    Value of the baseUrl variable. With an address, it
                                      defaults to the scheme, host and port of that address
                  --token <token>     Access token, if the application asks for one.
                                      It is not saved
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(FROM, BASE_URL, TOKEN);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of();
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        if (arguments.positionals().size() != 1) {
            throw new CliException("Expected a project name");
        }
        String name = arguments.positionals().get(0);
        String from = arguments.value(FROM);
        if (from == null) {
            throw new CliException("Missing " + FROM + " <url or file>");
        }
        ProjectRegistry registry = ProjectRegistry.standard();
        registry.requireAvailable(name);
        Path target = registry.projectFile(name);
        if (Files.exists(target)) {
            throw new CliException("A project file is already there: " + target + ". Use it with 'apiro add "
                    + name + " \"" + target + "\"', or delete it and import again.");
        }
        ManifestSource source = ManifestSource.of(from);
        ManifestDocument document = source.loadDocument(arguments.value(TOKEN));
        Project empty = Project.create(name);
        ManifestDiff diff = ManifestReimport.diff(empty, document);
        String baseUrl = arguments.value(BASE_URL);
        AuthVariables.Result linked = AuthVariables.fill(ManifestImporter.withBaseUrl(
                ManifestReimport.applyAll(empty, diff),
                baseUrl == null || baseUrl.isBlank() ? source.origin() : baseUrl), Set.of());
        Project project = linked.project();
        ProjectStore.save(project, LocalState.empty(), target);
        registry.add(new ProjectRegistry.Entry(name, target.toString(), source.location()));

        ImportReport.warnings(diff.warnings(), err);
        out.println("Imported '" + name + "' (requests: " + diff.added().size() + ", folders: "
                + project.items().size() + ")");
        out.println("  File:     " + target);
        out.println("  Source:   " + source.location());
        if (!project.mocks().isEmpty()) {
            out.println("  Mocks:    " + project.mocks().size() + " rules");
        }
        ImportReport.baseUrl(project).ifPresent(value -> out.println("  Base URL: " + value));
        ImportReport.warnIfNoBaseUrl(project, name, err);
        out.println("Run 'apiro list " + name + "' to see the requests and their ids.");
        ImportReport.authVariables(project, name, linked.names(), out);
        return 0;
    }
}
