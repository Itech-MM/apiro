package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import java.io.PrintStream;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Presentation
public final class MockCommand implements Command {

    private static final String JSON = "--json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record MockResponseLine(int status, long delayMillis, String failure) {
    }

    record MockRuleLine(String id, String name, boolean enabled, int priority, String source, String method,
                        String path, List<MockResponseLine> responses, String endpointId, boolean edited) {
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public String summary() {
        return "List mock rules in a project";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro mock list <project> [--json]

                Lists the mock rules configured in a project in priority order.

                <project> is a name shown by 'apiro projects', or the path of a project file.

                Options:
                  --json   Print the rules as JSON
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of();
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(JSON);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) {
        List<String> given = arguments.positionals();
        String action = given.isEmpty() ? "" : given.get(0);
        if (action.equals("list") && given.size() == 2) {
            list(ProjectFiles.open(given.get(1)).project(), arguments.flag(JSON), out);
            return 0;
        }
        throw new CliException("Expected 'list <project>'");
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
            out.println(String.format("  %s  [%s]  prio=%d  %-6s %s -> %s%s [%s]",
                    line.id(), state, line.priority(), line.method(), line.path(),
                    describeResponses(line.responses()), label, line.source()));
        }
    }

    private static MockRuleLine toLine(MockRule rule) {
        String method = rule.match().method() == null ? "ANY" : rule.match().method().name();
        String source = rule.source().name().toLowerCase(Locale.ROOT);
        List<MockResponseLine> responses = rule.responses().stream()
                .map(MockCommand::toResponseLine)
                .toList();
        return new MockRuleLine(rule.id(), rule.name(), rule.enabled(), rule.priority(), source,
                method, rule.match().path(), responses, rule.endpointId(), rule.edited());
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
