package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.mock.MockHttpServer;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Presentation
public final class MockCommand implements Command {
    private static final String JSON = "--json";
    private static final String PORT = "--port";
    private static final String HOST = "--host";
    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String CORS = "--cors";
    private static final String WATCH = "--watch";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record MockResponseLine(int status, long delayMillis, String failure) {
    }

    record MockRuleLine(String id, String name, boolean enabled, int priority, String source, String method,
                        String path, List<MockResponseLine> responses, String endpointId, boolean edited,
                        String drift, List<String> absentHeaders, String caseKey) {
    }

    static final class ActiveServer implements AutoCloseable {
        private final MockHttpServer server;
        private final ScheduledExecutorService watcher;
        private final CountDownLatch stopLatch = new CountDownLatch(1);

        ActiveServer(MockHttpServer server, ScheduledExecutorService watcher) {
            this.server = server;
            this.watcher = watcher;
        }

        MockHttpServer server() {
            return server;
        }

        void await() throws InterruptedException {
            stopLatch.await();
        }

        @Override
        public void close() {
            if (watcher != null) {
                watcher.shutdownNow();
            }
            server.stop();
            stopLatch.countDown();
        }
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public String summary() {
        return "List, manage, and serve mock rules in a project";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro mock list <project> [--json]
                       apiro mock show <project> <rule-id>
                       apiro mock enable <project> <rule-id>
                       apiro mock disable <project> <rule-id>
                       apiro mock serve <project> [--port 9000] [--host 127.0.0.1] [-e <env>] [--cors] [--watch]

                list     Lists the mock rules of a project in priority order.
                show     Prints one rule, with its match conditions and responses, as JSON.
                enable   Turns a rule on and saves the project.
                disable  Turns a rule off and saves the project.
                serve    Starts a local HTTP mock server backed by the project's mock rules.

                <project> is a name shown by 'apiro projects', or the path of a project file.
                <rule-id> is an id from 'apiro mock list', or the start of one if it is unique.

                Options:
                  --json              Print the rules as JSON (list only)
                  --port <number>     Port to listen on (default: 9000, serve only)
                  --host <address>    Host address to bind (default: 127.0.0.1, serve only)
                  -e, --env <name>    Resolve variables using this environment (serve only)
                  --cors              Respond to CORS preflight and set Access-Control-Allow-* headers
                  --watch             Watch project file and hot-reload rules when it changes
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(PORT, HOST, ENV, ENV_SHORT);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON, CORS, WATCH);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        List<String> given = arguments.positionals();
        String action = given.isEmpty() ? "" : given.get(0);
        if (action.equals("list") && given.size() == 2) {
            list(ProjectFiles.open(given.get(1)).project(), arguments.flag(JSON), out);
            return 0;
        }
        if (action.equals("show") && given.size() == 3) {
            out.println(GSON.toJson(find(ProjectFiles.open(given.get(1)).project(), given.get(2))));
            return 0;
        }
        if ((action.equals("enable") || action.equals("disable")) && given.size() == 3) {
            setEnabled(given.get(1), given.get(2), action.equals("enable"), out);
            return 0;
        }
        if (action.equals("serve") && given.size() == 2) {
            serve(given.get(1), arguments, out, err);
            return 0;
        }
        throw new CliException("Expected 'list <project>', 'show <project> <rule-id>', "
                + "'enable <project> <rule-id>', 'disable <project> <rule-id>' or 'serve <project>'");
    }

    static ActiveServer startServer(String projectReference, Arguments arguments, PrintStream out, PrintStream err)
            throws IOException {
        String file = ProjectFiles.resolve(projectReference);
        Path projectPath = Path.of(file);
        Project project = ProjectFiles.openFile(file).project();
        String envRef = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        Environment environment = envRef == null ? null : ProjectLookup.environment(project, envRef);
        String envId = environment == null ? "" : environment.id();
        String envName = environment == null ? "" : environment.name();
        int port = parsePort(arguments.value(PORT));
        String host = arguments.value(HOST) == null || arguments.value(HOST).isBlank()
                ? MockHttpServer.DEFAULT_HOST
                : arguments.value(HOST).trim();
        boolean cors = arguments.flag(CORS);
        boolean watch = arguments.flag(WATCH);

        MockHttpServer server = new MockHttpServer(host, port, cors);
        server.update(project, envId);
        server.addListener(log -> out.println(formatHit(log)));
        server.start();

        StringBuilder meta = new StringBuilder("Project: ")
                .append(project.name())
                .append(" (")
                .append(server.enabledRuleCount())
                .append(server.enabledRuleCount() == 1 ? " enabled rule" : " enabled rules");
        if (!envName.isBlank()) {
            meta.append(", env: ").append(envName);
        }
        if (cors) {
            meta.append(", CORS enabled");
        }
        if (watch) {
            meta.append(", watching for changes");
        }
        meta.append(')');

        out.println("Apiro mock server listening on " + server.baseUrl());
        out.println(meta);
        out.println("Press Ctrl+C to stop.");

        ScheduledExecutorService watcher = null;
        if (watch) {
            AtomicReference<FileTime> lastModified = new AtomicReference<>(lastModified(projectPath));
            watcher = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "apiro-mock-watch");
                thread.setDaemon(true);
                return thread;
            });
            watcher.scheduleWithFixedDelay(() -> {
                try {
                    if (!Files.isRegularFile(projectPath)) {
                        return;
                    }
                    FileTime current = Files.getLastModifiedTime(projectPath);
                    FileTime previous = lastModified.get();
                    if (previous == null || !current.equals(previous)) {
                        Project reloaded = ProjectStore.open(projectPath).project();
                        lastModified.set(current);
                        server.update(reloaded, envId);
                        out.println("Reloaded " + reloaded.name() + " (" + server.enabledRuleCount()
                                + (server.enabledRuleCount() == 1 ? " enabled rule)" : " enabled rules)"));
                    }
                } catch (Exception error) {
                    err.println("Watch reload skipped: " + Dispatcher.describe(error));
                }
            }, 1000L, 1000L, TimeUnit.MILLISECONDS);
        }
        return new ActiveServer(server, watcher);
    }

    private static void serve(String projectReference, Arguments arguments, PrintStream out, PrintStream err)
            throws IOException {
        ActiveServer active = startServer(projectReference, arguments, out, err);
        Thread shutdownHook = new Thread(active::close, "apiro-mock-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);
        try {
            active.await();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } finally {
            active.close();
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
            }
        }
    }

    static String formatHit(MockServerLog log) {
        StringBuilder line = new StringBuilder();
        line.append(log.method()).append(' ').append(log.path()).append(" -> ");
        if (!log.failure().isBlank()) {
            line.append("failed (").append(log.failure()).append(')');
        } else if (log.matched()) {
            line.append(log.status()).append(" (matched: ").append(log.ruleName())
                    .append(", ").append(log.millis()).append(" ms)");
        } else if (!log.ruleName().isBlank()) {
            line.append(log.status()).append(" (").append(log.ruleName())
                    .append(", ").append(log.millis()).append(" ms)");
        } else {
            line.append(log.status()).append(" (no rule matched, ").append(log.millis()).append(" ms)");
        }
        return line.toString();
    }

    private static FileTime lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path);
        } catch (IOException error) {
            return null;
        }
    }

    private static int parsePort(String raw) {
        if (raw == null || raw.isBlank()) {
            return MockHttpServer.DEFAULT_PORT;
        }
        try {
            int port = Integer.parseInt(raw.trim());
            if (port < 0 || port > 65535) {
                throw new CliException("Port must be between 0 and 65535");
            }
            return port;
        } catch (NumberFormatException error) {
            throw new CliException("Option --port expects an integer, got: " + raw);
        }
    }

    private static void setEnabled(String reference, String ruleReference, boolean enabled, PrintStream out)
            throws IOException {
        String file = ProjectFiles.resolve(reference);
        ProjectStore.Opened opened = ProjectFiles.openFile(file);
        Project project = opened.project();
        MockRule rule = find(project, ruleReference);
        if (rule.enabled() == enabled) {
            out.println("Rule " + rule.id() + " is already " + (enabled ? "enabled" : "disabled"));
            return;
        }
        List<MockRule> next = project.mocks().stream()
                .map(item -> item.id().equals(rule.id()) ? item.withEnabled(enabled) : item)
                .toList();
        ProjectStore.save(project.withMocks(next), opened.state(), Path.of(file));
        String method = rule.match().method() == null ? "ANY" : rule.match().method().name();
        out.println((enabled ? "Enabled " : "Disabled ") + rule.id() + "  " + method + " " + rule.match().path());
    }

    private static MockRule find(Project project, String reference) {
        String wanted = reference == null ? "" : reference.trim();
        if (wanted.isEmpty()) {
            throw new CliException("A rule id is required. Use 'apiro mock list <project>' to see the ids.");
        }
        List<MockRule> exact = project.mocks().stream()
                .filter(rule -> rule.id().equals(wanted))
                .toList();
        if (exact.size() == 1) {
            return exact.get(0);
        }
        List<MockRule> prefixed = project.mocks().stream()
                .filter(rule -> rule.id().startsWith(wanted))
                .toList();
        if (prefixed.size() == 1) {
            return prefixed.get(0);
        }
        if (prefixed.isEmpty()) {
            throw new CliException("No mock rule '" + wanted + "'. Use 'apiro mock list <project>' to see the ids.");
        }
        throw new CliException("'" + wanted + "' matches " + prefixed.size() + " rules. Use more of the id.");
    }

    private static void list(Project project, boolean json, PrintStream out) {
        List<MockRule> ordered = project.mocks().stream()
                .sorted(Comparator.comparingInt(MockRule::priority))
                .toList();
        List<MockRuleLine> lines = ordered.stream()
                .map(MockCommand::toLine)
                .toList();
        if (json) {
            out.println(GSON.toJson(lines));
            return;
        }
        if (lines.isEmpty()) {
            out.println("No mock rules.");
            return;
        }
        out.println("Project: " + project.name() + " (" + lines.size()
                + (lines.size() == 1 ? " mock rule)" : " mock rules)"));
        out.println();
        for (MockRuleLine line : lines) {
            String state = line.enabled() ? "on " : "off";
            String label = line.name().isBlank() ? "" : "  (" + line.name() + ")";
            String absent = line.absentHeaders().isEmpty() ? "" : "  absent=" + String.join(",", line.absentHeaders());
            String forced = line.caseKey().isEmpty() ? "" : "  case=" + line.caseKey();
            out.println(String.format("  %s  [%s]  prio=%d  %-6s %s%s%s -> %s%s [%s]",
                    line.id(), state, line.priority(), line.method(), line.path(), absent, forced,
                    describeResponses(line.responses()), label, describeStatus(line)));
        }
    }

    private static MockRuleLine toLine(MockRule rule) {
        String method = rule.match().method() == null ? "ANY" : rule.match().method().name();
        String source = rule.source().name().toLowerCase(Locale.ROOT);
        String drift = rule.drift().name().toLowerCase(Locale.ROOT);
        String caseKey = MockRules.caseHeaderValue(rule).orElse("");
        List<MockResponseLine> responses = rule.responses().stream()
                .map(MockCommand::toResponseLine)
                .toList();
        return new MockRuleLine(rule.id(), rule.name(), rule.enabled(), rule.priority(), source,
                method, rule.match().path(), responses, rule.endpointId(), rule.edited(), drift,
                rule.match().absentHeaders(), caseKey);
    }

    private static String describeStatus(MockRuleLine line) {
        if (!"manifest".equals(line.source())) {
            return line.source();
        }
        List<String> tags = new ArrayList<>();
        tags.add("generated");
        if (line.edited()) {
            tags.add("edited");
        }
        if ("out_of_date".equals(line.drift())) {
            tags.add("out of date");
        } else if ("endpoint_removed".equals(line.drift())) {
            tags.add("endpoint removed");
        }
        return String.join(", ", tags);
    }

    private static MockResponseLine toResponseLine(MockResponse response) {
        String failure = response.failure() == null ? null : response.failure().name().toLowerCase(Locale.ROOT);
        return new MockResponseLine(response.status(), response.delayMillis(), failure);
    }

    private static String describeResponses(List<MockResponseLine> responses) {
        if (responses.isEmpty()) {
            return "(none)";
        }
        return responses.stream()
                .map(response -> {
                    String base = response.failure() != null ? "fail:" + response.failure() : String.valueOf(response.status());
                    return response.delayMillis() > 0 ? base + "+" + response.delayMillis() + "ms" : base;
                })
                .collect(Collectors.joining(", "));
    }
}
