package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.CurlCodec;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import io.github.itech_mm.apiro.service.workspace.RequestDetails;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Presentation
public final class ShowCommand implements Command {

    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String BODY = "--body";
    private static final String JSON = "--json";
    private static final String CURL = "--curl";
    private static final String REVEAL = "--reveal";

    @Override
    public String name() {
        return "show";
    }

    @Override
    public String summary() {
        return "Show the details of a request";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro show <project> <request-id> [options]

                Shows the method, URL, query parameters, headers, authorization and body of a
                request as saved, then the variables it uses and where each value comes from.
                Secret values and typed credentials are hidden. Nothing is sent.

                Options:
                  -e, --env <environment>   Take variables from this environment too
                  --body                    Print only the body, for example to save it:
                                            apiro show shop <request-id> --body > body.json
                  --json                    Print the details as JSON
                  --curl                    Print the request as a cURL command (secrets masked)
                  --reveal                  Include unmasked secret values when used with --curl
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(BODY, JSON, CURL, REVEAL);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().size() != 2) {
            throw new CliException("Expected a project and a request id");
        }
        String reference = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        boolean bodyOnly = arguments.flag(BODY);
        boolean jsonOnly = arguments.flag(JSON);
        boolean curlOnly = arguments.flag(CURL);
        boolean reveal = arguments.flag(REVEAL);
        if (reveal && !curlOnly) {
            throw new CliException(REVEAL + " can only be used with " + CURL);
        }
        if (curlOnly && (bodyOnly || jsonOnly)) {
            throw new CliException(CURL + " cannot be used with " + BODY + " or " + JSON);
        }
        if (bodyOnly && (jsonOnly || reference != null)) {
            throw new CliException(BODY + " prints the body as saved, so it cannot be used with " + JSON + " or "
                    + ENV);
        }
        Project project = ProjectFiles.open(arguments.positionals().get(0)).project();
        ProjectLookup.Found found = ProjectLookup.request(project, arguments.positionals().get(1));
        if (bodyOnly) {
            SendOutput.body(out, textBody(found.request().body()));
            return 0;
        }
        Environment environment = reference == null ? null : ProjectLookup.environment(project, reference);
        if (curlOnly) {
            String envId = environment == null ? "" : environment.id();
            PreparedRequest prepared = RequestPreparer.prepare(project, envId, found.request().id());
            List<String> secrets = collectSecrets(project, environment);
            String command = CurlCodec.format(prepared, !reveal, secrets);
            SendOutput.body(out, command + System.lineSeparator());
            if (environment == null && !project.environments().isEmpty()) {
                err.println("Add -e <environment> to include environment values ("
                        + ProjectLookup.environmentNames(project) + ").");
            }
            return 0;
        }
        RequestDetails details = RequestDetails.of(project, found, environment);
        if (jsonOnly) {
            SendOutput.json(out, details);
            return 0;
        }
        SendOutput.body(out, RequestText.of(details));
        List<Environment> environments = project.environments();
        if (environment == null && !environments.isEmpty()) {
            err.println("Add -e <environment> to include environment values ("
                    + ProjectLookup.environmentNames(project) + ").");
        }
        return 0;
    }

    private static List<String> collectSecrets(Project project, Environment environment) {
        List<String> secrets = new ArrayList<>();
        addSecrets(project.variables(), secrets);
        if (environment != null) {
            addSecrets(environment.variables(), secrets);
        }
        addFolderSecrets(project.items(), secrets);
        return secrets;
    }

    private static void addFolderSecrets(List<ProjectItem> items, List<String> secrets) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                addSecrets(folder.variables(), secrets);
                addFolderSecrets(folder.items(), secrets);
            }
        }
    }

    private static void addSecrets(List<Variable> variables, List<String> secrets) {
        for (Variable variable : variables) {
            if (variable.enabled() && variable.secret() && !variable.value().isEmpty()) {
                secrets.add(variable.value());
            }
        }
    }

    private static String textBody(RequestBody body) {
        if (!body.type().isText()) {
            throw new CliException(switch (body.type()) {
                case NONE -> "This request has no body";
                default -> "This request has a " + body.type() + " body, which " + BODY + " cannot print";
            });
        }
        return body.text();
    }
}
