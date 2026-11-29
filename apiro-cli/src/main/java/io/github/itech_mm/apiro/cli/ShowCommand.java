package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;

import java.io.PrintStream;
import java.util.List;
import java.util.Set;

@Presentation
public final class ShowCommand implements Command {

    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String BODY = "--body";
    private static final String JSON = "--json";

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
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(BODY, JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().size() != 2) {
            throw new CliException("Expected a project and a request id");
        }
        String reference = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        if (arguments.flag(BODY) && (arguments.flag(JSON) || reference != null)) {
            throw new CliException(BODY + " prints the body as saved, so it cannot be used with " + JSON + " or "
                    + ENV);
        }
        Project project = ProjectFiles.open(arguments.positionals().get(0)).project();
        ProjectLookup.Found found = ProjectLookup.request(project, arguments.positionals().get(1));
        if (arguments.flag(BODY)) {
            SendOutput.body(out, textBody(found.request().body()));
            return 0;
        }
        Environment environment = reference == null ? null : ProjectLookup.environment(project, reference);
        RequestDetails details = RequestDetails.of(project, found, environment);
        if (arguments.flag(JSON)) {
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
