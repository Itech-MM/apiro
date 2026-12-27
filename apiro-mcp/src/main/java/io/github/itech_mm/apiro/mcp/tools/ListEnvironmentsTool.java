package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.Pagination;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.EnvironmentAccess;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import java.util.ArrayList;
import java.util.List;

public final class ListEnvironmentsTool implements McpTool {

    @Override
    public String name() {
        return "apiro_list_environments";
    }

    @Override
    public String title() {
        return "List Environments";
    }

    @Override
    public String description() {
        return "List environments in an exposed project with their access level, mock flag, allowUnsafe flag, and allowed HTTP methods.";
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
        props.add("environments", Schemas.array("Project environments."));
        props.add("total", Schemas.integer("Total environments."));
        props.add("nextCursor", Schemas.string("Next page cursor if available."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        ToolContext.OpenedProject opened = context.openProject(projectName);
        Project project = opened.opened().project();
        Pagination.Page<Environment> page = Pagination.slice(
                project.environments(), Schemas.str(args, "cursor"), Schemas.intArg(args, "limit"));
        JsonArray out = new JsonArray();
        StringBuilder text = new StringBuilder();
        for (Environment env : page.items()) {
            EnvironmentAccess access = context.policyContext().accessFor(projectName, env.name(), env.mock(), env.access());
            boolean allowUnsafe = context.policyContext().allowUnsafeFor(projectName, env.name());
            List<String> allowedMethods = allowedMethods(access, allowUnsafe);
            JsonArray methodArray = new JsonArray();
            for (String method : allowedMethods) {
                methodArray.add(method);
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("id", env.id());
            obj.addProperty("name", env.name());
            obj.addProperty("mock", env.mock());
            obj.addProperty("access", access.name().toLowerCase());
            obj.addProperty("allowUnsafe", allowUnsafe);
            obj.add("allowedMethods", methodArray);
            out.add(obj);
            text.append(env.name()).append(" [").append(access.name().toLowerCase());
            if (access == EnvironmentAccess.EXECUTE) {
                text.append(": ").append(String.join(", ", allowedMethods));
            }
            text.append(']').append(env.mock() ? " (mock)" : "").append('\n');
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.add("environments", out);
        root.addProperty("total", page.total());
        if (page.nextCursor() != null) {
            root.addProperty("nextCursor", page.nextCursor());
        }
        if (page.items().isEmpty()) {
            text.append("No environments configured.");
        }
        return ToolResult.ok(text.toString().stripTrailing(), root);
    }

    private static List<String> allowedMethods(EnvironmentAccess access, boolean allowUnsafe) {
        if (access != EnvironmentAccess.EXECUTE) {
            return List.of();
        }
        List<String> methods = new ArrayList<>();
        for (HttpMethod method : HttpMethod.values()) {
            if (allowUnsafe || DefaultPolicyEngine.isSafeMethod(method)) {
                methods.add(method.name());
            }
        }
        return methods;
    }
}
