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
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;

public final class ListFoldersTool implements McpTool {

    @Override
    public String name() {
        return "apiro_list_folders";
    }

    @Override
    public String title() {
        return "List Folders";
    }

    @Override
    public String description() {
        return "List folders in an exposed project with ids, paths, parentId, and direct child counts.";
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
        Schemas.addPaginationProps(props);
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("folders", Schemas.array("Project folders."));
        props.add("total", Schemas.integer("Total folders."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        List<ProjectLookup.FolderPath> all = context.workspace().folders(project);
        Pagination.Page<ProjectLookup.FolderPath> page = Pagination.slice(
                all, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (ProjectLookup.FolderPath found : page.items()) {
            Folder folder = found.folder();
            String parentId = ProjectTree.parentOf(project, folder.id()).orElse("");
            int folderCount = 0;
            int requestCount = 0;
            int scenarioCount = 0;
            for (ProjectItem child : folder.items()) {
                if (child instanceof Folder) {
                    folderCount++;
                } else if (child instanceof RequestItem) {
                    requestCount++;
                } else if (child instanceof ScenarioItem) {
                    scenarioCount++;
                }
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("id", folder.id());
            obj.addProperty("name", folder.name());
            obj.addProperty("path", found.path());
            obj.addProperty("parentId", parentId);
            obj.addProperty("folderCount", folderCount);
            obj.addProperty("requestCount", requestCount);
            obj.addProperty("scenarioCount", scenarioCount);
            out.add(obj);
            text.append(folder.id()).append("  ").append(found.path())
                    .append(" (").append(requestCount).append(" requests, ")
                    .append(scenarioCount).append(" scenarios, ")
                    .append(folderCount).append(" folders)\n");
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("folders", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No folders found.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }
}
