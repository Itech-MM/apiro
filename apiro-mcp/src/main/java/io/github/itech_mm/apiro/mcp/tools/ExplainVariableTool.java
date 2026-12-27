package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.insight.VariableTrace;
import java.util.List;
import java.util.Map;

public final class ExplainVariableTool implements McpTool {

    @Override
    public String name() {
        return "apiro_explain_variable";
    }

    @Override
    public String title() {
        return "Explain Variable";
    }

    @Override
    public String description() {
        return "Trace how a variable resolves across override, scenario, folder, captured, environment, project, computed, and dynamic scopes.";
    }

    @Override
    public Level level() {
        return Level.DEBUG;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("name", Schemas.string("Variable name (with or without ${...})."));
        props.add("requestId", Schemas.string("Optional request id to include folder and computed layers."));
        props.add("scenarioId", Schemas.string("Optional scenario id or path to include scenario variables and dataset notice."));
        props.add("environment", Schemas.string("Optional environment name or id."));
        JsonObject overrides = new JsonObject();
        overrides.addProperty("type", "object");
        overrides.addProperty("description", "Optional temporary call-time overrides.");
        props.add("vars", overrides);
        return Schemas.object(props, List.of("project", "name"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("name", Schemas.string("Normalized variable name."));
        props.add("found", Schemas.bool("Whether the variable resolved."));
        props.add("winnerScope", Schemas.string("Winning scope when resolved."));
        props.add("trace", Schemas.array("Checked scopes in precedence order."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String name = Schemas.str(args, "name");
        String requestId = Schemas.str(args, "requestId");
        String scenarioRef = Schemas.str(args, "scenarioId");
        String scenarioId = scenarioRef == null
                ? null
                : context.workspace().findScenario(project, scenarioRef).scenario().id();
        String envRef = Schemas.str(args, "environment");
        String envId = envRef == null
                ? OutputSupport.defaultEnvId(project, opened.opened().state())
                : context.workspace().findEnvironment(project, envRef).id();
        Map<String, String> overrides = OutputSupport.stringMap(args, "vars");

        VariableTrace.Result result = VariableTrace.explain(
                project, opened.opened().state(), envId, requestId, scenarioId, name, overrides);
        Redactor redactor = opened.redactor();

        JsonArray trace = new JsonArray();
        for (VariableTrace.Step step : result.steps()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("scope", step.scope());
            obj.addProperty("owner", step.owner());
            obj.addProperty("status", step.status());
            obj.addProperty("secret", step.secret());
            obj.addProperty("enabled", step.enabled());
            if (step.value() != null) {
                obj.addProperty("value", step.secret() ? "***" : redactor.redactText(step.value()));
            }
            trace.add(obj);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("name", result.name());
        root.addProperty("found", result.found());
        root.addProperty("winnerScope", result.winnerScope());
        root.addProperty("secret", result.secret());
        if (result.winnerValue() != null) {
            root.addProperty("winnerValue", result.secret() ? "***" : redactor.redactText(result.winnerValue()));
        }
        root.addProperty("reason", result.reason());
        root.add("trace", trace);

        String summary = result.found()
                ? "${" + result.name() + "} resolved from " + result.winnerScope()
                : "${" + result.name() + "} is unresolved. " + result.reason();
        return ToolResult.ok(summary, root);
    }
}
