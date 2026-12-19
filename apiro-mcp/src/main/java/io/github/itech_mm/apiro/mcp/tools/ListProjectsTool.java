package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.util.List;

public final class ListProjectsTool implements McpTool {

    @Override
    public String name() {
        return "apiro_list_projects";
    }

    @Override
    public String title() {
        return "List Projects";
    }

    @Override
    public String description() {
        return "List exposed Apiro projects with request, scenario, and environment counts.";
    }

    @Override
    public Level level() {
        return Level.ORIENT;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        Schemas.addPaginationProps(props);
        return Schemas.object(props, List.of());
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("projects", Schemas.array("Exposed projects."));
        props.add("total", Schemas.integer("Total exposed projects."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        List<ProjectRegistry.Entry> entries = context.listExposedEntries();
        Pagination.Page<ProjectRegistry.Entry> page = Pagination.slice(
                entries, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray items = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (ProjectRegistry.Entry entry : page.items()) {
            ToolContext.OpenedProject opened = context.openProject(entry.name());
            Project project = opened.opened().project();
            int requests = countRequests(project);
            int scenarios = context.workspace().scenarios(project).size();
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name());
            obj.addProperty("version", project.version());
            obj.addProperty("requestCount", requests);
            obj.addProperty("scenarioCount", scenarios);
            obj.addProperty("environmentCount", project.environments().size());
            JsonArray envNames = new JsonArray();
            project.environments().forEach(e -> envNames.add(e.name()));
            obj.add("environments", envNames);
            items.add(obj);
            text.append(entry.name()).append(" (").append(requests).append(" requests, ")
                    .append(scenarios).append(" scenarios)\n");
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("projects", items);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No exposed projects found.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }

    private static int countRequests(Project project) {
        int count = 0;
        for (ProjectItem item : project.items()) {
            count += ProjectTree.requestCount(item);
        }
        return count;
    }
}
