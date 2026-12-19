package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;
import java.util.Map;

public final class DryRunRequestTool implements McpTool {

    @Override
    public String name() {
        return "apiro_dry_run_request";
    }

    @Override
    public String title() {
        return "Dry Run Request";
    }

    @Override
    public String description() {
        return "Render the fully resolved request with secrets masked and report unresolved variables and Before send values. Sends nothing.";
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
        props.add("requestId", Schemas.string("Stable request id from apiro_list_requests."));
        props.add("environment", Schemas.string("Optional environment name or id."));
        JsonObject vars = new JsonObject();
        vars.addProperty("type", "object");
        vars.addProperty("description", "Optional temporary variable overrides.");
        props.add("vars", vars);
        props.add("select", Schemas.string("Optional JSON path to slice the resolved body."));
        return Schemas.object(props, List.of("project", "requestId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("method", Schemas.string("HTTP method."));
        props.add("url", Schemas.string("Resolved URL (redacted)."));
        props.add("headers", Schemas.array("Resolved headers (redacted)."));
        props.add("unresolved", Schemas.array("Unresolved variable names."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String requestId = Schemas.str(args, "requestId");
        ProjectLookup.Found found = context.workspace().findRequest(project, requestId);
        String envRef = Schemas.str(args, "environment");
        String envId = envRef == null
                ? OutputSupport.defaultEnvId(project, opened.opened().state())
                : context.workspace().findEnvironment(project, envRef).id();
        List<Variable> overrides = OutputSupport.toOverrides(OutputSupport.stringMap(args, "vars"));

        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(
                project, envId, found.request().id(), List.of(), overrides);
        Map<String, String> computed = RequestPreparer.computedValues(project, envId, found.request().id());
        Redactor redactor = opened.redactor();

        JsonArray headers = new JsonArray();
        for (KeyValue header : prepared.headers()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", header.key());
            obj.addProperty("value", redactor.redactHeader(header.key(), header.value()));
            headers.add(obj);
        }

        JsonArray unresolved = new JsonArray();
        prepared.unresolved().forEach(unresolved::add);

        JsonObject computedJson = new JsonObject();
        computed.forEach((key, value) -> computedJson.addProperty(
                key, redactor.isSensitiveKey(key) ? "***" : redactor.redactText(value)));

        JsonObject bodyJson = new JsonObject();
        bodyJson.addProperty("type", prepared.body().type().name());
        if (prepared.body().contentType() != null && !prepared.body().contentType().isEmpty()) {
            bodyJson.addProperty("contentType", prepared.body().contentType());
        }
        if (prepared.body().text() != null && !prepared.body().text().isEmpty()) {
            OutputSupport.SliceResult sliced = OutputSupport.shape(
                    prepared.body().text(),
                    Schemas.str(args, "select"),
                    context.policyContext().outputBytes(),
                    redactor);
            bodyJson.addProperty("text", sliced.text());
            bodyJson.addProperty("truncated", sliced.truncated());
            bodyJson.addProperty("originalBytes", sliced.originalBytes());
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("requestId", found.request().id());
        root.addProperty("path", found.path());
        root.addProperty("method", prepared.method().name());
        root.addProperty("url", redactor.redactText(prepared.url()));
        root.add("headers", headers);
        root.add("body", bodyJson);
        root.add("unresolved", unresolved);
        root.add("computed", computedJson);

        String summary = prepared.method().name() + " " + redactor.redactText(prepared.url())
                + " (dry run, " + prepared.unresolved().size() + " unresolved)";
        return ToolResult.ok(summary, root);
    }
}
