package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.variables.VariableResolver;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DryRun {

    private static final String HIDDEN = "***";

    record Result(String requestId, String request, String method, String url, List<SendOutput.Header> headers,
                  RequestDetails.Body body) {
    }

    private DryRun() {
    }

    static Project masked(Project project) {
        List<Environment> environments = project.environments().stream()
                .map(environment -> new Environment(environment.id(), environment.name(),
                        mask(environment.variables())))
                .toList();
        Set<String> secrets = new HashSet<>();
        project.environments().forEach(environment -> addSecrets(environment.variables(), secrets));
        addSecrets(project.variables(), secrets);
        addFolderSecrets(project.items(), secrets);
        Set<String> hidden = new HashSet<>(secrets);
        List<ComputedVariable> rows = maskComputed(project.computed(), hidden);
        return ProjectEdits.withItems(ProjectEdits.withEnvironments(
                ProjectEdits.withVariables(project, mask(project.variables())), environments)
                .withComputed(rows), maskItems(project.items(), hidden));
    }

    static Result result(Project project, ProjectLookup.Found found, String environmentId,
                         List<Variable> overrides, PreparedRequest prepared, String url, boolean pretty) {
        Inheritance.Effective effective = Inheritance.forItem(project, found.request().id()).orElseThrow();
        String keyHeader = effective.auth().type() != AuthType.API_KEY ? ""
                : VariableResolver.forItem(project, environmentId, found.request().id(), List.of(), overrides)
                        .resolve(effective.auth().keyName());
        List<SendOutput.Header> headers = prepared.headers().stream()
                .map(header -> new SendOutput.Header(header.key(), shown(header, keyHeader)))
                .toList();
        RequestBody body = prepared.body();
        if (pretty && body.type().isText()) {
            body = new RequestBody(body.type(), SendOutput.pretty(body.text()), body.contentType(), body.charset(),
                    body.form(), body.parts(), body.filePath());
        }
        return new Result(found.request().id(), found.path(), prepared.method().name(), url, headers,
                RequestDetails.body(body));
    }

    static void print(PrintStream out, Result result) {
        StringBuilder text = new StringBuilder();
        line(text, result.method() + " " + result.url());
        result.headers().forEach(header -> line(text, header.name() + ": " + header.value()));
        RequestDetails.Body body = result.body();
        if (!body.type().equals("NONE")) {
            line(text, "");
            if (body.text() != null) {
                line(text, body.text().stripTrailing());
            } else if (body.form() != null) {
                body.form().forEach(entry -> line(text, entry.name() + " = " + entry.value()));
            } else if (body.parts() != null) {
                for (RequestDetails.Part part : body.parts()) {
                    line(text, part.name() + " = " + (part.file() == null ? part.value() : "file " + part.file()));
                }
            } else {
                line(text, "file " + body.file());
            }
        }
        SendOutput.body(out, text.toString());
    }

    private static void line(StringBuilder text, String content) {
        text.append(content).append(System.lineSeparator());
    }

    private static String shown(KeyValue header, String keyHeader) {
        String name = header.key();
        if (name.equalsIgnoreCase("Authorization") || name.equalsIgnoreCase("Proxy-Authorization")) {
            int space = header.value().indexOf(' ');
            return space < 0 ? HIDDEN : header.value().substring(0, space + 1) + HIDDEN;
        }
        return name.equalsIgnoreCase(keyHeader) ? HIDDEN : header.value();
    }

    private static List<Variable> mask(List<Variable> variables) {
        return variables.stream()
                .map(variable -> variable.secret() && !variable.value().isEmpty()
                        ? new Variable(variable.key(), HIDDEN, variable.enabled(), true) : variable)
                .toList();
    }

    private static void addSecrets(List<Variable> variables, Set<String> secrets) {
        variables.stream().filter(Variable::secret).forEach(variable -> secrets.add(variable.key()));
    }

    private static void addFolderSecrets(List<ProjectItem> items, Set<String> secrets) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                addSecrets(folder.variables(), secrets);
                addFolderSecrets(folder.items(), secrets);
            }
        }
    }

    private static List<ComputedVariable> maskComputed(List<ComputedVariable> rows, Set<String> hidden) {
        Map<String, ComputedVariable> masked = new LinkedHashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (ComputedVariable row : rows) {
                if (row.enabled() && !masked.containsKey(row.name()) && refersTo(row, hidden)) {
                    hidden.add(row.name());
                    masked.put(row.name(),
                            new ComputedVariable(row.name(), "template", Map.of("value", HIDDEN), true));
                    changed = true;
                }
            }
        }
        return rows.stream().map(row -> row.enabled() ? masked.getOrDefault(row.name(), row) : row).toList();
    }

    private static boolean refersTo(ComputedVariable row, Set<String> names) {
        return row.inputs().values().stream().anyMatch(input -> VariableResolver.REFERENCE.matcher(input)
                .results().anyMatch(match -> names.contains(match.group(1))));
    }

    private static List<ProjectItem> maskItems(List<ProjectItem> items, Set<String> inherited) {
        List<ProjectItem> result = new ArrayList<>();
        for (ProjectItem item : items) {
            Set<String> hidden = new HashSet<>(inherited);
            if (item instanceof Folder folder) {
                List<ComputedVariable> rows = maskComputed(folder.computed(), hidden);
                result.add(folder.withVariables(mask(folder.variables())).withComputed(rows)
                        .withItems(maskItems(folder.items(), hidden)));
            } else if (item instanceof RequestItem request && !request.computed().isEmpty()) {
                result.add(new RequestItem(request.id(), request.name(), request.method(), request.url(),
                        request.query(), request.headers(), request.auth(), request.body(), request.settings(),
                        request.manifestEndpointId(), request.imported(),
                        maskComputed(request.computed(), hidden)));
            } else {
                result.add(item);
            }
        }
        return result;
    }
}
