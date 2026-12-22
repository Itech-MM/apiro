package io.github.itech_mm.apiro.cli;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.service.mock.MockState;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Presentation
public final class SendCommand implements Command {

    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String VAR = "--var";
    private static final String INCLUDE = "--include";
    private static final String INCLUDE_SHORT = "-i";
    private static final String JSON = "--json";
    private static final String FAIL = "--fail";
    private static final String ALLOW_UNRESOLVED = "--allow-unresolved";
    private static final String PRETTY = "--pretty";
    private static final String DRY_RUN = "--dry-run";
    private static final String MOCK = "--mock";
    private static final int SEND_FAILED = 1;
    private static final int HTTP_ERROR = 3;

    @Use
    private RequestExecutor executor;

    @Override
    public String name() {
        return "send";
    }

    @Override
    public String summary() {
        return "Send one request from a project";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro send <project> <request-id> [options]

                Sends a saved request and prints the response body.
                <project> is a name shown by 'apiro projects', or the path of a project file.
                'apiro list <project>' shows the id of every request.
                The status line and warnings go to the error stream, so the body can be piped.

                Options:
                  -e, --env <name>      Use the variables of this environment
                  --var <name=value>    Set a variable, overriding the project. Repeatable
                  -i, --include         Print the response status and headers before the body
                  --json                Print the result as JSON
                  --pretty              Indent a JSON response body
                  --fail                Exit with 3 when the status is 400 or higher
                  --allow-unresolved    Send even when some variables have no value
                  --dry-run             Print the final request without sending it. Secrets
                                        and authorization are shown as ***
                  --mock                Send against the mock engine instead of the network

                Changes for this send only, never saved:
                  --body <text>         Replace the body
                  --body-file <file>    Replace the body with the content of a UTF-8 file
                  --set <path=value>    Set a JSON body field to text. Repeatable
                  --set <path:=value>   Set it to a number, true, false, null, object or list
                  --remove <path>       Remove a JSON body field. Repeatable
                  --query <name=value>  Add or replace a query parameter. Repeatable
                  -H, --header <text>   Add or replace a header, as "Name: value". Repeatable

                A path names a field, such as customer.name or items[0].qty.
                Use --body-file when quoting JSON on the command line gets difficult.

                Exit codes:
                  0   A response was received
                  1   The request could not be sent
                  2   Wrong usage, unknown id or environment, or undefined variables
                  3   Status 400 or higher, with --fail
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT, VAR, SendChanges.BODY, SendChanges.BODY_FILE, SendChanges.SET,
                SendChanges.REMOVE, SendChanges.QUERY, SendChanges.HEADER, SendChanges.HEADER_SHORT);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(INCLUDE, INCLUDE_SHORT, JSON, PRETTY, FAIL, ALLOW_UNRESOLVED, DRY_RUN, MOCK);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        if (arguments.positionals().size() != 2) {
            throw new CliException("Expected a project and a request id");
        }
        Project project = ProjectFiles.open(arguments.positionals().get(0)).project();
        ProjectLookup.Found found = ProjectLookup.request(project, arguments.positionals().get(1));
        Environment environment = environment(project, arguments);
        List<Variable> overrides = variables(arguments.values(VAR));
        SendChanges changes = SendChanges.of(arguments, found.request().body());
        warnEmptySecrets(environment, overrides, err);

        boolean dryRun = arguments.flag(DRY_RUN);
        Project used = dryRun ? DryRun.masked(project) : project;
        String environmentId = environment == null ? "" : environment.id();
        PreparedRequest prepared = prepare(used, environmentId, found.request().id(), overrides, changes);
        checkUnresolved(project, environment, prepared.unresolved(),
                dryRun || arguments.flag(ALLOW_UNRESOLVED), err);
        if (dryRun) {
            DryRun.Result result = DryRun.result(used, found, environmentId, overrides, prepared,
                    withoutUserInfo(prepared.url()), arguments.flag(PRETTY));
            if (arguments.flag(JSON)) {
                SendOutput.json(out, result);
            } else {
                DryRun.print(out, result);
            }
            return 0;
        }

        validateBody(prepared.body());
        String method = prepared.method().name();
        String url = printable(prepared.url());
        boolean mocked = arguments.flag(MOCK) || MockTransport.isMock(used, environmentId);
        SendOutcome outcome = mocked
                ? new MockTransport(used, environmentId, new MockState())
                        .send(prepared, new CancelToken(), true, false)
                : executor.send(prepared, new CancelToken());
        if (outcome instanceof SendOutcome.Done done) {
            ResponseData data = done.result().response();
            String body = arguments.flag(PRETTY) ? SendOutput.pretty(data.body()) : data.body();
            if (arguments.flag(JSON)) {
                SendOutput.json(out, SendOutput.response(found, method, url, data, body, mocked));
            } else {
                err.println(method + " " + url + " -> " + data.status() + " " + data.statusText() + " ("
                        + data.totalMillis() + " ms, " + data.sizeBytes() + " bytes)" + (mocked ? " [mock]" : ""));
                if (arguments.flag(INCLUDE) || arguments.flag(INCLUDE_SHORT)) {
                    SendOutput.headers(out, data);
                }
                SendOutput.body(out, body);
            }
            return arguments.flag(FAIL) && data.status() >= 400 ? HTTP_ERROR : 0;
        }
        String kind = "cancelled";
        String message = "The request was cancelled";
        if (outcome instanceof SendOutcome.Failed failed) {
            kind = failed.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ');
            message = failed.message();
        }
        if (arguments.flag(JSON)) {
            SendOutput.json(out,
                    new SendOutput.Failure(found.request().id(), found.path(), method, url, kind, message, mocked));
        } else {
            err.println("apiro: " + method + " " + url + " failed (" + kind + "): " + message);
        }
        return SEND_FAILED;
    }

    private static PreparedRequest prepare(Project project, String environmentId, String requestId,
                                           List<Variable> overrides, SendChanges changes) {
        try {
            return RequestPreparer.prepare(project, environmentId, requestId, List.of(), overrides,
                    changes.headers(), changes.body(), changes.query(), null);
        } catch (IllegalArgumentException error) {
            String message = error.getMessage();
            throw new CliException(message == null ? "The request cannot be prepared"
                    : message.replace("use Replace instead", "use --body or --body-file instead"));
        }
    }

    private static void validateBody(RequestBody body) {
        if (body == null || body.text().isBlank()) {
            return;
        }
        String language = switch (body.type()) {
            case JSON -> "json";
            case XML -> "xml";
            default -> null;
        };
        if (language == null) {
            return;
        }
        List<BodyValidator.Issue> issues = BodyValidator.validate(language, body.text());
        if (!issues.isEmpty()) {
            throw new CliException(BodyValidator.formatIssue(language, body.text(), issues.get(0)));
        }
    }

    private static Environment environment(Project project, Arguments arguments) {
        String reference = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        return reference == null ? null : ProjectLookup.environment(project, reference);
    }

    private static List<Variable> variables(List<String> assignments) {
        List<Variable> result = new ArrayList<>();
        for (String assignment : assignments) {
            int equals = assignment.indexOf('=');
            String name = equals < 0 ? "" : assignment.substring(0, equals).trim();
            if (name.isEmpty()) {
                throw new CliException("Expected --var name=value, got: " + assignment);
            }
            result.removeIf(variable -> variable.key().equals(name));
            result.add(new Variable(name, assignment.substring(equals + 1), true, false));
        }
        return result;
    }

    private static void warnEmptySecrets(Environment environment, List<Variable> overrides, PrintStream err) {
        if (environment == null) {
            return;
        }
        Set<String> given = overrides.stream().map(Variable::key).collect(Collectors.toSet());
        for (Variable variable : environment.variables()) {
            if (variable.secret() && variable.enabled() && variable.value().isEmpty()
                    && !given.contains(variable.key())) {
                err.println("apiro: warning: secret '" + variable.key() + "' has no value on this machine. "
                        + "Pass --var " + variable.key() + "=<value>.");
            }
        }
    }

    private static void checkUnresolved(Project project, Environment environment, List<String> unresolved,
                                        boolean allowed, PrintStream err) {
        if (unresolved.isEmpty()) {
            return;
        }
        String names = unresolved.stream().map(name -> "${" + name + "}").collect(Collectors.joining(", "));
        if (allowed) {
            err.println("apiro: warning: undefined variables: " + names);
            return;
        }
        String chooseEnvironment = environment == null && !project.environments().isEmpty()
                ? " choose an environment with --env (" + ProjectLookup.environmentNames(project) + "),"
                : "";
        throw new CliException("Undefined variables: " + names + ". Set them with --var name=value,"
                + chooseEnvironment + " or add --allow-unresolved.");
    }

    private static String printable(String url) {
        int query = url.indexOf('?');
        String bare = query < 0 ? url : url.substring(0, query);
        return withoutUserInfo(bare);
    }

    private static String withoutUserInfo(String url) {
        return url.replaceFirst("(?<=://)[^/?#@]*@", "");
    }
}
