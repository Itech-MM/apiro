package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import io.github.itech_mm.apiro.service.workspace.RequestDetails;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ShowRequestTool implements McpTool {

    @Override
    public String name() {
        return "apiro_show_request";
    }

    @Override
    public String title() {
        return "Show Request";
    }

    @Override
    public String description() {
        return "Show a request's method, URL template, headers, query, auth type, body, and referenced variables with secret values hidden.";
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
        props.add("requestId", Schemas.string("Stable request id from apiro_list_requests."));
        props.add("environment", Schemas.string("Optional environment name or id for variable lookup."));
        return Schemas.object(props, List.of("project", "requestId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Request id."));
        props.add("method", Schemas.string("HTTP method."));
        props.add("url", Schemas.string("URL template."));
        props.add("variables", Schemas.array("Referenced variables and sources."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        String requestId = Schemas.str(args, "requestId");
        String envRef = Schemas.str(args, "environment");

        ToolContext.OpenedProject opened = context.openProject(projectName);
        Project project = opened.opened().project();
        ProjectLookup.Found found = context.workspace().findRequest(project, requestId);
        Environment env = envRef == null ? null : context.workspace().findEnvironment(project, envRef);
        RequestDetails details = context.workspace().requestDetails(project, found, env);
        Redactor redactor = opened.redactor();

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("id", details.id());
        root.addProperty("path", details.request());
        root.addProperty("method", details.method());
        root.addProperty("url", redactor.redactText(details.url()));

        JsonArray query = new JsonArray();
        for (RequestDetails.Entry entry : details.query()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name());
            obj.addProperty("value", redactor.redactText(entry.value()));
            obj.addProperty("enabled", entry.enabled());
            query.add(obj);
        }
        root.add("query", query);

        JsonArray headers = new JsonArray();
        for (RequestDetails.Entry entry : details.headers()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name());
            obj.addProperty("value", redactor.redactHeader(entry.name(), entry.value()));
            obj.addProperty("enabled", entry.enabled());
            headers.add(obj);
        }
        root.add("headers", headers);

        JsonObject auth = new JsonObject();
        auth.addProperty("type", details.auth().type());
        auth.addProperty("from", details.auth().from());
        root.add("auth", auth);

        JsonObject body = new JsonObject();
        body.addProperty("type", details.body().type());
        if (details.body().contentType() != null) {
            body.addProperty("contentType", details.body().contentType());
        }
        if (details.body().text() != null) {
            String redacted = redactor.redactText(details.body().text());
            int cap = context.policyContext().outputBytes();
            boolean truncated = redacted.getBytes(StandardCharsets.UTF_8).length > cap;
            body.addProperty("text", truncated ? truncateUtf8(redacted, cap) : redacted);
            body.addProperty("truncated", truncated);
        }
        root.add("body", body);

        JsonArray vars = new JsonArray();
        for (RequestDetails.Used used : details.variables()) {
            JsonObject v = new JsonObject();
            v.addProperty("name", used.name());
            v.addProperty("from", used.from());
            v.addProperty("secret", used.secret());
            v.addProperty("missing", "missing".equals(used.from()));
            if (!used.secret() && used.value() != null) {
                v.addProperty("value", redactor.redactText(used.value()));
            }
            vars.add(v);
        }
        root.add("variables", vars);

        String text = details.method() + " " + details.url() + " (" + details.request() + ", "
                + details.variables().size() + " variable(s))";
        return ToolResult.ok(text, root);
    }

    private static String truncateUtf8(String text, int maxBytes) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) {
            return text;
        }
        int end = maxBytes;
        while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
            end--;
        }
        return new String(bytes, 0, end, StandardCharsets.UTF_8);
    }
}
