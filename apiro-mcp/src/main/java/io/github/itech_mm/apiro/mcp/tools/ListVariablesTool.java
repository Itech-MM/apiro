package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.ArrayList;
import java.util.List;

public final class ListVariablesTool implements McpTool {

    private record Entry(String name, String scope, String value, boolean secret, boolean enabled) {
    }

    @Override
    public String name() {
        return "apiro_list_variables";
    }

    @Override
    public String title() {
        return "List Variables";
    }

    @Override
    public String description() {
        return "List project, environment, folder, and scenario variable names and scopes (with optional scenarioId filter). Secret values are never returned.";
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
        props.add("environment", Schemas.string("Optional environment name or id to scope results."));
        props.add("scenarioId", Schemas.string("Optional scenario id or path to include only that scenario's variables (plus project/env/folder)."));
        Schemas.addPaginationProps(props);
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("variables", Schemas.array("Variables with scope and secret flag."));
        props.add("total", Schemas.integer("Total matching variables."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        String envRef = Schemas.str(args, "environment");
        String scenarioRef = Schemas.str(args, "scenarioId");
        ToolContext.OpenedProject opened = context.openProject(projectName);
        Project project = opened.opened().project();
        Redactor redactor = opened.redactor();

        List<Entry> collected = new ArrayList<>();
        for (Variable v : project.variables()) {
            collected.add(new Entry(v.key(), "project", v.secret() ? null : redactor.redactText(v.value()),
                    v.secret(), v.enabled()));
        }
        if (envRef != null) {
            Environment env = context.workspace().findEnvironment(project, envRef);
            for (Variable v : env.variables()) {
                collected.add(new Entry(v.key(), "environment:" + env.name(),
                        v.secret() ? null : redactor.redactText(v.value()), v.secret(), v.enabled()));
            }
        } else {
            for (Environment env : project.environments()) {
                for (Variable v : env.variables()) {
                    collected.add(new Entry(v.key(), "environment:" + env.name(),
                            v.secret() ? null : redactor.redactText(v.value()), v.secret(), v.enabled()));
                }
            }
        }
        for (ProjectLookup.FolderPath folder : context.workspace().folders(project)) {
            for (Variable v : folder.folder().variables()) {
                collected.add(new Entry(v.key(), "folder:" + folder.path(),
                        v.secret() ? null : redactor.redactText(v.value()), v.secret(), v.enabled()));
            }
        }
        if (scenarioRef != null) {
            ProjectLookup.FoundScenario found = context.workspace().findScenario(project, scenarioRef);
            for (Variable v : found.scenario().variables()) {
                collected.add(new Entry(v.key(), "scenario:" + found.path(),
                        v.secret() ? null : redactor.redactText(v.value()), v.secret(), v.enabled()));
            }
        } else {
            for (ProjectLookup.FoundScenario found : context.workspace().scenarios(project)) {
                for (Variable v : found.scenario().variables()) {
                    collected.add(new Entry(v.key(), "scenario:" + found.path(),
                            v.secret() ? null : redactor.redactText(v.value()), v.secret(), v.enabled()));
                }
            }
        }

        Pagination.Page<Entry> page = Pagination.slice(
                collected, Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (Entry item : page.items()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", item.name());
            obj.addProperty("scope", item.scope());
            obj.addProperty("secret", item.secret());
            obj.addProperty("enabled", item.enabled());
            if (!item.secret() && item.value() != null) {
                obj.addProperty("value", item.value());
            }
            out.add(obj);
            text.append(item.scope()).append("  ").append(item.name())
                    .append(item.secret() ? " (secret)" : " = " + item.value()).append('\n');
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("variables", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No variables configured.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }
}
