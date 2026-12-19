package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestImporter;
import io.github.itech_mm.apiro.service.manifest.ManifestReimport;

import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Presentation
public final class UpdateCommand implements Command {

    private static final String FROM = "--from";
    private static final String BASE_URL = "--base-url";
    private static final String TOKEN = "--token";

    @Override
    public String name() {
        return "update";
    }

    @Override
    public String summary() {
        return "Import a project's manifest again";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro update <name> [options]

                Imports the manifest again from the saved source. New requests are added and
                changed requests are updated. No request is deleted: those no longer in the
                code are listed and kept. A request with unsaved edits from the desktop app
                is left as it is.

                Close the project in the desktop app before updating it.

                Options:
                  --from <url|file>   Use this source, and remember it for next time
                  --base-url <url>    Set the baseUrl project variable
                  --token <token>     Access token, if the application asks for one.
                                      It is not saved, so pass it on every update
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
        String reference = arguments.positionals().get(0);
        ProjectRegistry registry = ProjectRegistry.standard();
        ProjectRegistry.Entry entry = registry.find(reference)
                .orElseThrow(() -> new CliException(ProjectRegistry.unknown(reference)));
        String from = arguments.value(FROM);
        if (from == null && entry.source() == null) {
            throw new CliException("'" + entry.name() + "' has no saved source. Pass " + FROM
                    + " <url or file> once.");
        }
        String baseUrl = arguments.value(BASE_URL);
        if (baseUrl != null && baseUrl.isBlank()) {
            throw new CliException("Option " + BASE_URL + " needs a value");
        }
        ProjectStore.Opened opened = ProjectFiles.openFile(entry.file());
        ManifestSource source = ManifestSource.of(from == null ? entry.source() : from);
        ManifestDocument document = source.loadDocument(arguments.value(TOKEN));
        ManifestDiff diff = ManifestReimport.diff(opened.project(), document);

        Set<String> accepted = new LinkedHashSet<>(diff.applicableKeys());
        List<ManifestDiff.Updated> changed = new ArrayList<>();
        List<ManifestDiff.Updated> skipped = new ArrayList<>();
        for (ManifestDiff.Updated update : diff.updated()) {
            if (opened.state().drafts().containsKey(update.requestId())) {
                accepted.remove(update.key());
                skipped.add(update);
            } else {
                changed.add(update);
            }
        }
        Project merged = ManifestReimport.apply(opened.project(), diff, accepted);
        AuthVariables.Result linked = AuthVariables.fill(baseUrl == null
                ? ManifestImporter.withBaseUrl(merged, source.origin())
                : replaceBaseUrl(merged, baseUrl.trim()), opened.state().drafts().keySet());
        Project project = linked.project();
        boolean written = !project.equals(opened.project());
        if (written) {
            ProjectStore.save(project, opened.state(), Path.of(entry.file()));
        }
        if (!source.location().equals(entry.source())) {
            registry.replace(new ProjectRegistry.Entry(entry.name(), entry.file(), source.location()));
        }

        ImportReport.warnings(diff.warnings(), err);
        out.println((written ? "Updated '" : "No changes to '") + entry.name() + "': " + diff.added().size()
                + " new, " + changed.size() + " changed, " + diff.removed().size() + " no longer in code, "
                + diff.unchanged() + " unchanged" + (skipped.isEmpty() ? "" : ", " + skipped.size() + " skipped"));
        if (!ImportReport.baseUrl(project).equals(ImportReport.baseUrl(opened.project()))) {
            ImportReport.baseUrl(project).ifPresent(value -> out.println("Base URL: " + value));
        }
        printAdded(diff.added(), out);
        printChanged(changed, out);
        if (!skipped.isEmpty()) {
            out.println("Skipped because of unsaved edits in the desktop app:");
            skipped.forEach(update -> out.println("  " + update.requestId() + "  " + update.requestName()));
        }
        if (!diff.removed().isEmpty()) {
            out.println("No longer in code, kept:");
            diff.removed().forEach(gone -> out.println("  " + gone.requestId() + "  " + gone.requestName()));
        }
        printMockChanges(diff.mockChanges(), out);
        ImportReport.authVariables(project, entry.name(), linked.names(), out);
        ImportReport.warnIfNoBaseUrl(project, entry.name(), err);
        return 0;
    }

    private static void printMockChanges(ManifestDiff.MockChanges mocks, PrintStream out) {
        if (mocks == null || !mocks.hasChanges()) {
            return;
        }
        List<String> parts = new ArrayList<>();
        if (!mocks.added().isEmpty()) {
            parts.add(mocks.added().size() + " added");
        }
        if (!mocks.regenerated().isEmpty()) {
            parts.add(mocks.regenerated().size() + " regenerated");
        }
        if (!mocks.outOfDate().isEmpty()) {
            parts.add(mocks.outOfDate().size() + " out of date (edited, kept)");
        }
        if (!mocks.endpointRemoved().isEmpty()) {
            parts.add(mocks.endpointRemoved().size() + " endpoint removed (kept)");
        }
        out.println("Mocks: " + String.join(", ", parts));
    }

    private static void printAdded(List<ManifestDiff.Added> added, PrintStream out) {
        if (added.isEmpty()) {
            return;
        }
        out.println("New:");
        for (ManifestDiff.Added entry : added) {
            RequestItem request = entry.request();
            out.println(String.format("  %s  %-7s %s / %s", request.id(), request.method(), entry.folderName(),
                    request.name()));
        }
    }

    private static void printChanged(List<ManifestDiff.Updated> changed, PrintStream out) {
        if (changed.isEmpty()) {
            return;
        }
        out.println("Changed:");
        for (ManifestDiff.Updated update : changed) {
            out.println("  " + update.requestId() + "  " + update.requestName());
            update.changes().forEach(change -> out.println("      " + change));
        }
    }

    private static Project replaceBaseUrl(Project project, String baseUrl) {
        List<Variable> variables = new ArrayList<>(project.variables());
        Variable wanted = Variable.of(ManifestImporter.BASE_URL_VARIABLE, baseUrl);
        boolean replaced = false;
        for (int i = 0; i < variables.size(); i++) {
            if (variables.get(i).key().equals(ManifestImporter.BASE_URL_VARIABLE)) {
                variables.set(i, wanted);
                replaced = true;
            }
        }
        if (!replaced) {
            variables.add(wanted);
        }
        return ProjectEdits.withVariables(project, variables);
    }
}
