package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.http.CurlCodec;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;
import java.util.Set;

public final class ExportCurlTool implements McpTool {

    @Override
    public String name() {
        return "apiro_export_curl";
    }

    @Override
    public String title() {
        return "Export cURL";
    }

    @Override
    public String description() {
        return "Export a request as a curl command with secret values replaced by variable placeholders.";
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
        return Schemas.object(props, List.of("project", "requestId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("curl", Schemas.string("Redacted curl command."));
        props.add("unresolved", Schemas.array("Unresolved variables."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.Found found = context.workspace().findRequest(project, Schemas.str(args, "requestId"));
        String envRef = Schemas.str(args, "environment");
        String envId = envRef == null
                ? OutputSupport.defaultEnvId(project, opened.opened().state())
                : context.workspace().findEnvironment(project, envRef).id();

        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, envId, found.request().id());
        Redactor redactor = opened.redactor();
        List<KeyValue> safeHeaders = prepared.headers().stream()
                .map(h -> new KeyValue(h.key(), redactor.redactHeader(h.key(), h.value()), h.enabled()))
                .toList();
        RequestBody safeBody = prepared.body().type().isText()
                ? new RequestBody(
                        prepared.body().type(),
                        redactor.redactBodyText(prepared.body().text()),
                        prepared.body().contentType(),
                        prepared.body().charset(),
                        prepared.body().form(),
                        prepared.body().parts(),
                        prepared.body().filePath())
                : prepared.body();
        RequestPreparer.PreparedRequest safePrepared = new RequestPreparer.PreparedRequest(
                prepared.method(),
                redactor.redactUrl(prepared.url()),
                safeHeaders,
                safeBody,
                prepared.settings(),
                prepared.unresolved());

        Set<String> secrets = OutputSupport.secretValues(project, opened.opened().state(), envId);
        String curl = CurlCodec.format(safePrepared, true, secrets);

        JsonArray unresolved = new JsonArray();
        prepared.unresolved().forEach(unresolved::add);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("requestId", found.request().id());
        root.addProperty("curl", curl);
        root.add("unresolved", unresolved);
        return ToolResult.ok(curl, root);
    }
}
