package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.AuthType;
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
import java.util.List;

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
        return ProjectEdits.withItems(ProjectEdits.withEnvironments(
                ProjectEdits.withVariables(project, mask(project.variables())), environments), maskItems(project.items()));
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

    private static List<ProjectItem> maskItems(List<ProjectItem> items) {
        List<ProjectItem> result = new ArrayList<>();
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                result.add(new Folder(folder.id(), folder.name(), folder.auth(), folder.headers(),
                        mask(folder.variables()), folder.settings(), maskItems(folder.items())));
            } else {
                result.add(item);
            }
        }
        return result;
    }
}
