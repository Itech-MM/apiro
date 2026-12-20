package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.scenario.HistoryScenarioBuilder;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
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
        if (draft.onFailure() != null) {
            payload.addProperty("onFailure", draft.onFailure().name());
        }
        if (!draft.variables().isEmpty()) {
            JsonArray vars = new JsonArray();
            for (Variable v : draft.variables()) {
                if (v.secret()) {
                    continue;
                }
                JsonObject vo = new JsonObject();
                vo.addProperty("key", v.key());
                vo.addProperty("value", v.value());
                vo.addProperty("enabled", v.enabled());
                vars.add(vo);
            }
            if (!vars.isEmpty()) {
                payload.add("variables", vars);
            }
        }
        JsonArray stepsArr = new JsonArray();
        for (Step step : draft.steps()) {
            JsonObject s = new JsonObject();
            s.addProperty("id", step.id());
            s.addProperty("requestId", step.requestId());
            s.addProperty("name", step.name());
            if (!step.urlOverride().isBlank()) {
                s.addProperty("urlOverride", step.urlOverride());
            }
            if (!step.query().isEmpty()) {
                s.add("query", serializeKeyValues(step.query()));
            }
            if (!step.headers().isEmpty()) {
                s.add("headers", serializeKeyValues(step.headers()));
            }
            if (step.delayMillis() > 0) {
                s.addProperty("delayMillis", step.delayMillis());
            }
            if (step.onFailure() != null) {
                s.addProperty("onFailure", step.onFailure().name());
            }
            if (step.bodyOverride() != null) {
                s.add("bodyOverride", serializeBodyOverride(step.bodyOverride()));
            }
            if (step.auth() != null) {
                JsonObject ao = serializeAuth(step.auth());
                if (ao != null) {
                    s.add("auth", ao);
                }
            }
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
        if (!draft.edges().isEmpty()) {
            JsonArray edgesArr = new JsonArray();
            for (Edge edge : draft.edges()) {
                JsonObject eo = new JsonObject();
                if (!edge.id().isBlank()) {
                    eo.addProperty("id", edge.id());
                }
                eo.addProperty("from", edge.from());
                eo.addProperty("to", edge.to());
                if (!edge.label().isBlank()) {
                    eo.addProperty("label", edge.label());
                }
                if (edge.maxIterations() > 0) {
                    eo.addProperty("maxIterations", edge.maxIterations());
                }
                if (edge.delayMillis() > 0) {
                    eo.addProperty("delayMillis", edge.delayMillis());
                }
                JsonObject cond = new JsonObject();
                cond.addProperty("mode", edge.condition().mode().name());
                JsonArray rules = new JsonArray();
                for (BranchRule rule : edge.condition().rules()) {
                    JsonObject ro = new JsonObject();
                    ro.addProperty("source", rule.source().name());
                    ro.addProperty("expression", rule.expression());
                    ro.addProperty("operator", rule.operator().name());
                    ro.addProperty("expected", rule.expected());
                    rules.add(ro);
                }
                cond.add("rules", rules);
                eo.add("condition", cond);
                edgesArr.add(eo);
            }
            payload.add("edges", edgesArr);
        }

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

    private static JsonArray serializeKeyValues(List<KeyValue> entries) {
        JsonArray arr = new JsonArray();
        for (KeyValue kv : entries) {
            JsonObject obj = new JsonObject();
            obj.addProperty("key", kv.key());
            obj.addProperty("value", kv.value());
            obj.addProperty("enabled", kv.enabled());
            arr.add(obj);
        }
        return arr;
    }

    private static JsonObject serializeBodyOverride(BodyOverride override) {
        JsonObject bo = new JsonObject();
        bo.addProperty("mode", override.mode().name());
        if (!override.text().isEmpty()) {
            bo.addProperty("text", override.text());
        }
        if (!override.fields().isEmpty()) {
            JsonArray fields = new JsonArray();
            for (FieldOverride field : override.fields()) {
                JsonObject fo = new JsonObject();
                fo.addProperty("path", field.path());
                fo.addProperty("type", field.type().name());
                fo.addProperty("value", field.value());
                fo.addProperty("enabled", field.enabled());
                fields.add(fo);
            }
            bo.add("fields", fields);
        }
        return bo;
    }

    private static JsonObject serializeAuth(AuthConfig auth) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", auth.type().name());
        switch (auth.type()) {
            case BASIC -> {
                if (!auth.username().isBlank()) {
                    obj.addProperty("username", auth.username());
                }
                if (isPlaceholder(auth.password())) {
                    obj.addProperty("password", auth.password());
                }
            }
            case BEARER -> {
                if (!isPlaceholder(auth.token())) {
                    return null;
                }
                obj.addProperty("token", auth.token());
            }
            case API_KEY -> {
                if (auth.keyName().isBlank() || !isPlaceholder(auth.keyValue())) {
                    return null;
                }
                obj.addProperty("keyName", auth.keyName());
                obj.addProperty("keyValue", auth.keyValue());
            }
            case NONE -> {
            }
            case INHERIT -> {
                return null;
            }
        }
        return obj;
    }

    private static boolean isPlaceholder(String value) {
        return value != null && VariableResolver.REFERENCE.matcher(value.trim()).matches();
    }
}
