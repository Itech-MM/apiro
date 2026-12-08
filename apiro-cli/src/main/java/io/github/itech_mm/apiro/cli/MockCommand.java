package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.mock.MockRules;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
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
                        String path, List<MockResponseLine> responses, String endpointId, boolean edited,
                        String drift, List<String> absentHeaders, String caseKey) {
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public String summary() {
        return "List and manage mock rules in a project";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro mock list <project> [--json]
                       apiro mock show <project> <rule-id>
                       apiro mock enable <project> <rule-id>
                       apiro mock disable <project> <rule-id>

                list     Lists the mock rules of a project in priority order.
                show     Prints one rule, with its match conditions and responses, as JSON.
                enable   Turns a rule on and saves the project.
                disable  Turns a rule off and saves the project.

                <project> is a name shown by 'apiro projects', or the path of a project file.
                <rule-id> is an id from 'apiro mock list', or the start of one if it is unique.

                Options:
                  --json   Print the rules as JSON (list only)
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
        throw new CliException("Expected 'list <project>', 'show <project> <rule-id>', "
                + "'enable <project> <rule-id>' or 'disable <project> <rule-id>'");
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
