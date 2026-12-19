package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ListRequestsTool implements McpTool {

    private record Entry(String id, String method, String url, String name, String folder) {
    }

    @Override
    public String name() {
        return "apiro_list_requests";
    }

    @Override
    public String title() {
        return "List Requests";
    }

    @Override
    public String description() {
        return "List requests in an exposed project with optional folder, query, and HTTP method filters.";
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
        props.add("folder", Schemas.string("Filter by folder name or path substring."));
        props.add("query", Schemas.string("Filter by name, path, or URL substring."));
        props.add("method", Schemas.string("Filter by HTTP method (GET, POST, PUT, PATCH, DELETE)."));
        Schemas.addPaginationProps(props);
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("requests", Schemas.array("Matching requests."));
        props.add("total", Schemas.integer("Total matching requests."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        String folderFilter = lower(Schemas.str(args, "folder"));
        String queryFilter = lower(Schemas.str(args, "query"));
        String methodFilter = lower(Schemas.str(args, "method"));

        ToolContext.OpenedProject opened = context.openProject(projectName);
        Project project = opened.opened().project();
        List<Entry> collected = new ArrayList<>();
        collect(project.items(), "", collected);

        List<Entry> filtered = collected.stream()
                .filter(e -> folderFilter == null || e.folder().toLowerCase(Locale.ROOT).contains(folderFilter))
                .filter(e -> methodFilter == null || e.method().toLowerCase(Locale.ROOT).equals(methodFilter))
                .filter(e -> queryFilter == null
                        || e.name().toLowerCase(Locale.ROOT).contains(queryFilter)
                        || e.url().toLowerCase(Locale.ROOT).contains(queryFilter)
                        || e.folder().toLowerCase(Locale.ROOT).contains(queryFilter))
                .toList();

        Pagination.Page<Entry> page = Pagination.slice(
                filtered, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (Entry item : page.items()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", item.id());
            obj.addProperty("method", item.method());
            obj.addProperty("url", item.url());
            obj.addProperty("name", item.name());
            obj.addProperty("folder", item.folder());
            out.add(obj);
            text.append(item.id()).append("  ").append(item.method()).append("  ")
                    .append(item.folder().isEmpty() ? item.name() : item.folder() + " / " + item.name())
                    .append("  ").append(item.url()).append('\n');
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("requests", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No matching requests.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }

    private static void collect(List<ProjectItem> items, String folderPath, List<Entry> into) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                String method = request.method() == null ? "" : request.method().name();
                into.add(new Entry(request.id(), method, request.url(), request.name(), folderPath));
            } else if (item instanceof Folder folder) {
                String next = folderPath.isEmpty() ? folder.name() : folderPath + " / " + folder.name();
                collect(folder.items(), next, into);
            }
        }
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }
}
