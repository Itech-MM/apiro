package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.history.HistoryItems;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.ArrayList;
import java.util.List;

public final class GetHistoryTool implements McpTool {

    @Override
    public String name() {
        return "apiro_get_history";
    }

    @Override
    public String title() {
        return "Get History";
    }

    @Override
    public String description() {
        return "List recent request calls and scenario runs with status, duration, and origin (bodies omitted; redacted metadata).";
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
        props.add("query", Schemas.string("Optional text filter on name, method, or URL."));
        Schemas.addPaginationProps(props);
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("items", Schemas.array("Recent history entries."));
        props.add("total", Schemas.integer("Total matching entries."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        Redactor redactor = opened.redactor();
        List<HistoryItem> requestItems = new ArrayList<>();
        for (RequestHistoryEntry entry : RequestHistoryStore.load(opened.file(), project.id())) {
            requestItems.add(HistoryItems.ofRequest(entry));
        }
        List<HistoryItem> runItems = new ArrayList<>();
        for (ProjectLookup.FoundScenario found : context.workspace().scenarios(project)) {
            for (RunRecord run : RunHistoryStore.load(opened.file(), project.id(), found.scenario().id())) {
                runItems.add(HistoryItems.ofRun(found.scenario().id(), run));
            }
        }
        List<HistoryItem> merged = HistoryItems.merge(requestItems, runItems);
        String query = Schemas.str(args, "query");
        if (query != null) {
            merged = HistoryItems.matching(merged, query);
        }
        Pagination.Page<HistoryItem> page = Pagination.slice(
                merged, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        for (HistoryItem item : page.items()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("kind", item.kind().name());
            obj.addProperty("entryId", item.entryId());
            obj.addProperty("targetId", item.targetId());
            obj.addProperty("name", item.name());
            obj.addProperty("method", item.method());
            obj.addProperty("detail", redactor.redactText(item.detail()));
            obj.addProperty("environment", item.environmentName());
            obj.addProperty("sentAtMillis", item.sentAtMillis());
            obj.addProperty("status", item.status());
            obj.addProperty("state", item.state());
            obj.addProperty("failure", redactor.redactText(item.failure()));
            obj.addProperty("durationMillis", item.durationMillis());
            obj.addProperty("sizeBytes", item.sizeBytes());
            obj.addProperty("mocked", item.mocked());
            obj.addProperty("origin", item.origin());
            out.add(obj);
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("items", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        return ToolResult.ok("Returned " + page.items().size() + " of " + page.total() + " history item(s).", root);
    }
}
