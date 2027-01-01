package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.mock.MockState;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;
import java.util.Map;

public final class SendRequestTool implements McpTool {

    @Override
    public String name() {
        return "apiro_send_request";
    }

    @Override
    public String title() {
        return "Send Request";
    }

    @Override
    public String description() {
        return "Send a saved request once with temporary overrides, record it in history as via MCP, and return the redacted response.";
    }

    @Override
    public Level level() {
        return Level.EXECUTE;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public boolean openWorld() {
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
        vars.addProperty("description", "Optional temporary non-secret variable overrides.");
        props.add("vars", vars);
        JsonObject query = new JsonObject();
        query.addProperty("type", "object");
        query.addProperty("description", "Optional query parameter overrides.");
        props.add("query", query);
        JsonObject headers = new JsonObject();
        headers.addProperty("type", "object");
        headers.addProperty("description", "Optional header overrides.");
        props.add("headers", headers);
        JsonObject set = new JsonObject();
        set.addProperty("type", "object");
        set.addProperty("description", "Optional JSON body field overrides by path.");
        props.add("set", set);
        props.add("remove", Schemas.array("Optional JSON body field paths to remove."));
        props.add("allowUnresolved", Schemas.bool("Allow sending even when some variables are unresolved."));
        props.add("select", Schemas.string("Optional JSON path to slice the response body."));
        return Schemas.object(props, List.of("project", "requestId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("status", Schemas.integer("HTTP status code."));
        props.add("durationMillis", Schemas.integer("Request duration in milliseconds."));
        props.add("body", Schemas.string("Redacted (and possibly truncated) response body."));
        props.add("historyEntryId", Schemas.string("Recorded history entry id."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.Found found = context.workspace().findRequest(project, Schemas.str(args, "requestId"));
        Environment env = ExecuteSupport.resolveEnvironment(context, project, Schemas.str(args, "environment"), opened);

        Map<String, String> varMap = OutputSupport.stringMap(args, "vars");
        ExecuteSupport.rejectSecretOverrides(project, env, varMap);
        List<Variable> runtimeVars = OutputSupport.toOverrides(varMap);
        List<KeyValue> queryOverrides = ExecuteSupport.parseKeyValues(args, "query");
        List<KeyValue> headerOverrides = ExecuteSupport.parseKeyValues(args, "headers");
        BodyOverride bodyOverride = ExecuteSupport.parseBodyOverride(args);

        PreparedRequest prepared = RequestPreparer.prepare(
                project, env.id(), found.request().id(), runtimeVars, List.of(),
                headerOverrides, bodyOverride, queryOverrides, "", null);

        boolean allowUnresolved = ExecuteSupport.boolArg(args, "allowUnresolved", false);
        if (!allowUnresolved && !prepared.unresolved().isEmpty()) {
            throw new McpException(McpError.validation(
                    "Unresolved variable(s): " + String.join(", ", prepared.unresolved()),
                    "Supply values in 'vars' (non-secret only), choose another environment, or set allowUnresolved=true."));
        }

        validateBody(prepared.body());

        String envBaseHost = ExecuteSupport.envBaseHost(project, env.id());
        ExecuteSupport.checkRequestPolicy(
                context, name(), opened.name(), env, prepared.method(), prepared.url(), envBaseHost);

        ExecutionGuard guard = context.execution().guard();
        ExecuteSupport.checkAndConsumeDailySend(context);
        guard.consumeSendBudget(1);
        RequestTransport transport = ExecuteSupport.selectTransport(context, project, env.id(), new MockState());
        Redactor redactor = opened.redactor();

        long sentAt = System.currentTimeMillis();
        long startNanos = System.nanoTime();
        SendOutcome outcome;
        boolean timedOut;
        try (ExecutionGuard.Permit ignored = guard.acquireConcurrency();
             ExecuteSupport.TimeoutHandle timeout = ExecuteSupport.withTimeout(context.cancelToken(), guard.timeoutMillis())) {
            outcome = transport.send(prepared, timeout.token(), true, true);
            timedOut = timeout.timedOut().get();
        }
        long elapsedMillis = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);

        String historyId = ExecuteSupport.saveRequestHistory(
                opened.file(), project.id(), found.request(), env.name(), sentAt, elapsedMillis,
                outcome, env.mock(), prepared, redactor);

        if (outcome instanceof SendOutcome.Cancelled) {
            if (timedOut) {
                throw new McpException(McpError.timeout(
                        "Request timed out after " + guard.timeoutMillis() + " ms.",
                        "Retry or check the target endpoint."));
            }
            throw new McpException(McpError.cancelled(
                    "Request cancelled.",
                    "Retry if you still need the response."));
        }
        if (outcome instanceof SendOutcome.Failed failed) {
            throw new McpException(McpError.sendFailed(
                    "Send failed (" + failed.kind().name() + "): " + redactor.redactText(failed.message()),
                    "Check host reachability, environment variables, and apiro_dry_run_request."));
        }

        ExchangeResult exchange = ((SendOutcome.Done) outcome).result();
        ResponseData response = exchange.response();
        JsonArray headers = new JsonArray();
        for (KeyValue header : response.headers()) {
            JsonObject h = new JsonObject();
            h.addProperty("name", header.key());
            h.addProperty("value", redactor.redactHeader(header.key(), header.value()));
            headers.add(h);
        }
        boolean suppressBodies = context.policyContext().suppressBodiesFor(opened.name());
        OutputSupport.SliceResult body = suppressBodies
                ? new OutputSupport.SliceResult("", false, (int) Math.min(Integer.MAX_VALUE, response.sizeBytes()), false)
                : OutputSupport.shape(
                        response.body(), Schemas.str(args, "select"), context.policyContext().outputBytes(), redactor);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("requestId", found.request().id());
        root.addProperty("environment", env.name());
        root.addProperty("method", prepared.method().name());
        root.addProperty("url", redactor.redactText(prepared.url()));
        root.addProperty("status", response.status());
        root.addProperty("statusText", response.statusText());
        root.addProperty("mocked", env.mock() || exchange.mocked());
        root.addProperty("mockRuleName", exchange.mockRuleName());
        root.addProperty("durationMillis", response.totalMillis());
        root.addProperty("sizeBytes", response.sizeBytes());
        root.add("headers", headers);
        root.addProperty("body", body.text());
        root.addProperty("bodyTruncated", body.truncated());
        root.addProperty("originalBodyBytes", body.originalBytes());
        if (suppressBodies) {
            root.addProperty("bodySuppressed", true);
            root.addProperty("hint", "Response bodies are suppressed by mcp-policy.json for this project.");
        } else if (body.truncated()) {
            root.addProperty("hint", "Response body was truncated. Re-call with 'select' JSON path to extract specific fields.");
        }
        root.addProperty("origin", "MCP");
        if (!historyId.isBlank()) {
            root.addProperty("historyEntryId", historyId);
        }
        String summary = prepared.method().name() + " " + redactor.redactText(prepared.url())
                + " -> " + response.status() + " (" + response.totalMillis() + " ms"
                + (env.mock() || exchange.mocked() ? ", mocked" : "") + ")";
        return ToolResult.ok(summary, root);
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
            throw new McpException(McpError.validation(
                    BodyValidator.formatIssue(language, body.text(), issues.get(0)),
                    "Fix the request body syntax before sending."));
        }
    }
}
