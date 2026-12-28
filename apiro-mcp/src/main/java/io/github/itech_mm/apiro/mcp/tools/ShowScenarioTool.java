package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;

public final class ShowScenarioTool implements McpTool {

    @Override
    public String name() {
        return "apiro_show_scenario";
    }

    @Override
    public String title() {
        return "Show Scenario";
    }

    @Override
    public String description() {
        return "Show a scenario's variables, ordered steps (including urlOverride, query, headers, auth, delayMillis, onFailure, assertions, captures, and full body overrides), and branch edges.";
    }

    @Override
    public Level level() {
        return Level.INSPECT;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("scenarioId", Schemas.string("Scenario id or path from apiro_list_scenarios."));
        return Schemas.object(props, List.of("project", "scenarioId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Scenario id."));
        props.add("steps", Schemas.array("Ordered scenario steps."));
        props.add("edges", Schemas.array("Branch edges."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.FoundScenario found = context.workspace().findScenario(project, Schemas.str(args, "scenarioId"));
        ScenarioItem scenario = found.scenario();
        Redactor redactor = opened.redactor();

        JsonArray steps = new JsonArray();
        for (Step step : scenario.steps()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", step.id());
            obj.addProperty("name", step.name());
            obj.addProperty("kind", step.kind().name());
            if (step.isEnd()) {
                obj.addProperty("endOutcome", step.endOutcome().name());
                if (!step.endMessage().isEmpty()) {
                    obj.addProperty("endMessage", redactor.redactText(step.endMessage()));
                }
                steps.add(obj);
                continue;
            }
            obj.addProperty("requestId", step.requestId());
            if (!step.urlOverride().isEmpty()) {
                obj.addProperty("urlOverride", redactor.redactUrl(step.urlOverride()));
            }
            if (!step.query().isEmpty()) {
                JsonArray query = new JsonArray();
                for (KeyValue kv : step.query()) {
                    JsonObject q = new JsonObject();
                    q.addProperty("key", kv.key());
                    q.addProperty("value", redactor.redactValue(kv.key(), kv.value()));
                    q.addProperty("enabled", kv.enabled());
                    query.add(q);
                }
                obj.add("query", query);
            }
            if (!step.headers().isEmpty()) {
                JsonArray headers = new JsonArray();
                for (KeyValue kv : step.headers()) {
                    JsonObject h = new JsonObject();
                    h.addProperty("key", kv.key());
                    h.addProperty("value", redactor.redactHeader(kv.key(), kv.value()));
                    h.addProperty("enabled", kv.enabled());
                    headers.add(h);
                }
                obj.add("headers", headers);
            }
            if (step.delayMillis() > 0) {
                obj.addProperty("delayMillis", step.delayMillis());
            }
            if (step.onFailure() != null) {
                obj.addProperty("onFailure", step.onFailure().name());
            }
            if (step.auth() != null) {
                obj.add("auth", redactAuth(step.auth()));
            }
            JsonArray assertions = new JsonArray();
            for (Assertion assertion : step.assertions()) {
                JsonObject a = new JsonObject();
                a.addProperty("source", assertion.source().name());
                a.addProperty("expression", assertion.expression());
                a.addProperty("operator", assertion.operator().name());
                a.addProperty("expected", redactor.redactText(assertion.expected()));
                assertions.add(a);
            }
            obj.add("assertions", assertions);

            JsonArray captures = new JsonArray();
            for (Extractor extractor : step.extractors()) {
                JsonObject c = new JsonObject();
                c.addProperty("variable", extractor.variable());
                c.addProperty("source", extractor.source().name());
                c.addProperty("expression", extractor.expression());
                captures.add(c);
            }
            obj.add("captures", captures);

            if (step.bodyOverride() != null) {
                JsonObject override = new JsonObject();
                override.addProperty("mode", step.bodyOverride().mode().name());
                override.addProperty("fieldCount", step.bodyOverride().fields().size());
                if (!step.bodyOverride().text().isEmpty()) {
                    override.addProperty("text", redactor.redactBodyText(step.bodyOverride().text()));
                }
                if (!step.bodyOverride().fields().isEmpty()) {
                    JsonArray fields = new JsonArray();
                    for (FieldOverride field : step.bodyOverride().fields()) {
                        JsonObject fo = new JsonObject();
                        fo.addProperty("path", field.path());
                        fo.addProperty("type", field.type().name());
                        fo.addProperty("value", redactor.redactValue(leafKey(field.path()), field.value()));
                        fo.addProperty("enabled", field.enabled());
                        fields.add(fo);
                    }
                    override.add("fields", fields);
                }
                obj.add("bodyOverride", override);
            }
            steps.add(obj);
        }

        JsonArray edges = new JsonArray();
        for (Edge edge : scenario.edges()) {
            JsonObject e = new JsonObject();
            e.addProperty("id", edge.id());
            e.addProperty("from", edge.from());
            e.addProperty("to", edge.to());
            e.addProperty("mode", edge.condition().mode().name());
            e.addProperty("label", edge.label());
            e.addProperty("maxIterations", edge.maxIterations());
            e.addProperty("delayMillis", edge.delayMillis());
            JsonArray rules = new JsonArray();
            for (BranchRule rule : edge.condition().rules()) {
                JsonObject r = new JsonObject();
                r.addProperty("source", rule.source().name());
                r.addProperty("expression", rule.expression());
                r.addProperty("operator", rule.operator().name());
                r.addProperty("expected", redactor.redactText(rule.expected()));
                rules.add(r);
            }
            e.add("rules", rules);
            edges.add(e);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("id", scenario.id());
        root.addProperty("name", scenario.name());
        root.addProperty("path", found.path());
        root.addProperty("onFailure", scenario.onFailure().name());
        JsonArray variables = new JsonArray();
        for (Variable v : scenario.variables()) {
            JsonObject vo = new JsonObject();
            vo.addProperty("key", v.key());
            vo.addProperty("value", v.secret() ? "[REDACTED]" : redactor.redactText(v.value()));
            vo.addProperty("enabled", v.enabled());
            vo.addProperty("secret", v.secret());
            variables.add(vo);
        }
        root.add("variables", variables);
        root.add("steps", steps);
        root.add("edges", edges);
        if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
            root.addProperty("dataset", scenario.dataset().filePath());
            JsonObject ds = new JsonObject();
            ds.addProperty("filePath", scenario.dataset().filePath());
            ds.addProperty("delimiter", scenario.dataset().delimiter());
            ds.addProperty("hasHeader", scenario.dataset().hasHeader());
            ds.addProperty("startRow", scenario.dataset().startRow());
            ds.addProperty("endRow", scenario.dataset().endRow());
            ds.addProperty("stopOnFailure", scenario.dataset().stopOnFailure());
            root.add("datasetConfig", ds);
        }
        String text = found.path() + ": " + scenario.steps().size() + " steps, " + scenario.edges().size() + " edges";
        return ToolResult.ok(text, root);
    }

    private static JsonObject redactAuth(AuthConfig auth) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", auth.type().name());
        switch (auth.type()) {
            case BASIC -> {
                obj.addProperty("username", auth.username());
                obj.addProperty("password", maskSecret(auth.password()));
            }
            case BEARER -> obj.addProperty("token", maskSecret(auth.token()));
            case API_KEY -> {
                obj.addProperty("keyName", auth.keyName());
                obj.addProperty("keyValue", maskSecret(auth.keyValue()));
            }
            case NONE, INHERIT -> {
            }
        }
        return obj;
    }

    private static String maskSecret(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return VariableResolver.REFERENCE.matcher(value.trim()).matches() ? value.trim() : "[REDACTED]";
    }

    private static String leafKey(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String trimmed = path.trim();
        int dot = trimmed.lastIndexOf('.');
        String leaf = dot >= 0 ? trimmed.substring(dot + 1) : trimmed;
        int bracket = leaf.indexOf('[');
        return bracket >= 0 ? leaf.substring(0, bracket) : leaf;
    }
}
