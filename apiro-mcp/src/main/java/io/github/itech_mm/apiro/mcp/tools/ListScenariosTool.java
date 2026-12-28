package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;

public final class ListScenariosTool implements McpTool {

    @Override
    public String name() {
        return "apiro_list_scenarios";
    }

    @Override
    public String title() {
        return "List Scenarios";
    }

    @Override
    public String description() {
        return "List scenarios in an exposed project with ids, paths, step counts, and configured dataset files.";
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
        props.add("scenarios", Schemas.array("Project scenarios."));
        props.add("total", Schemas.integer("Total scenarios."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        List<ProjectLookup.FoundScenario> all = context.workspace().scenarios(project);
        Pagination.Page<ProjectLookup.FoundScenario> page = Pagination.slice(
                all, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (ProjectLookup.FoundScenario found : page.items()) {
            DatasetConfig dataset = found.scenario().dataset();
            JsonObject obj = new JsonObject();
            obj.addProperty("id", found.scenario().id());
            obj.addProperty("name", found.scenario().name());
            obj.addProperty("path", found.path());
            obj.addProperty("folderId", ProjectTree.parentOf(project, found.scenario().id()).orElse(""));
            obj.addProperty("stepCount", found.scenario().steps().size());
            if (dataset != null && dataset.isConfigured()) {
                obj.addProperty("dataset", dataset.filePath());
            }
            out.add(obj);
            text.append(found.scenario().id()).append("  ").append(found.path())
                    .append(" (").append(found.scenario().steps().size()).append(" steps)\n");
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("scenarios", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No scenarios found.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }
}
