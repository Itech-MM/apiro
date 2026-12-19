package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.scenario.HistoryScenarioBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SuggestScenariosTool implements McpTool {

    @Override
    public String name() {
        return "apiro_suggest_scenarios";
    }

    @Override
    public String title() {
        return "Suggest scenarios from history";
    }

    @Override
    public String description() {
        return "Draft scenarios from recent real request history (no LLM required) and return a saved ProposalSet.";
    }

    @Override
    public Level level() {
        return Level.AUTHOR;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("name", Schemas.string("Optional scenario name for the draft."));
        props.add("limit", Schemas.integer("Maximum recent history entries to include (default 10, max 30)."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Saved proposal set id."));
        props.add("status", Schemas.string("Proposal status."));
        props.add("changes", Schemas.array("Proposed changes."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String scenarioName = Schemas.str(args, "name");
        if (scenarioName == null) {
            scenarioName = "Suggested Scenario from History";
        }
        Integer rawLimit = Schemas.intArg(args, "limit");
        int limit = rawLimit == null ? 10 : Math.max(1, Math.min(30, rawLimit));

        List<RequestHistoryEntry> history = RequestHistoryStore.load(opened.file(), project.id());
        if (history.size() > limit) {
            history = history.subList(history.size() - limit, history.size());
        }
        Map<String, HistoryPayload> payloads = RequestHistoryPayloadStore.load(opened.file(), project.id());
        HistoryScenarioBuilder.Result built = HistoryScenarioBuilder.analyze(scenarioName, project, history, payloads);
        ScenarioItem draft = built.scenario();

        JsonObject payload = new JsonObject();
        payload.addProperty("name", draft.name());
        JsonArray stepsArr = new JsonArray();
        for (Step step : draft.steps()) {
            JsonObject s = new JsonObject();
            s.addProperty("requestId", step.requestId());
            s.addProperty("name", step.name());
            JsonArray assertions = new JsonArray();
            for (Assertion a : step.assertions()) {
                JsonObject ao = new JsonObject();
                ao.addProperty("source", a.source().name());
                ao.addProperty("expression", a.expression());
                ao.addProperty("operator", a.operator().name());
                ao.addProperty("expected", a.expected());
                assertions.add(ao);
            }
            s.add("assertions", assertions);
            JsonArray extractors = new JsonArray();
            for (Extractor e : step.extractors()) {
                JsonObject eo = new JsonObject();
                eo.addProperty("variable", e.variable());
                eo.addProperty("source", e.source().name());
                eo.addProperty("expression", e.expression());
                extractors.add(eo);
            }
            s.add("extractors", extractors);
            stepsArr.add(s);
        }
        payload.add("steps", stepsArr);

        List<Evidence> evidence = new ArrayList<>();
        for (RequestHistoryEntry entry : history) {
            evidence.add(new Evidence("history", entry.id()));
        }

        List<ProposedChange> changes = draft.steps().isEmpty()
                ? List.of()
                : List.of(new ProposedChange(
                        null,
                        ProposedChange.CREATE_SCENARIO,
                        "Create scenario '" + draft.name() + "' (" + draft.steps().size() + " step(s), "
                                + built.bindings().size() + " inferred binding(s)).",
                        "",
                        payload));

        Validation validation = ProposalValidator.validate(project, changes);
        ProposalSet set = new ProposalSet(
                null,
                opened.name(),
                "Draft scenario: " + draft.name(),
                "Generated from " + history.size() + " recent request history entries.",
                changes,
                evidence,
                validation,
                Verification.notAttempted(),
                ProposalSet.Status.PENDING,
                ProposalValidator.projectHash(project),
                null,
                "",
                List.of());
        ProposalSupport.store(context).save(set);

        JsonObject root = ProposalSupport.toDetailJson(set);
        root.addProperty("schemaVersion", 1);
        String summary = draft.steps().isEmpty()
                ? "No matching history entries found to build a scenario."
                : "Created proposal '" + set.id() + "' with " + draft.steps().size() + " step(s).";
        return ToolResult.ok(summary, root);
    }
}
