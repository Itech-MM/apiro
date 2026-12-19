package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import java.util.List;

public final class GetProposalTool implements McpTool {

    @Override
    public String name() {
        return "apiro_get_proposal";
    }

    @Override
    public String title() {
        return "Get proposal set details";
    }

    @Override
    public String description() {
        return "Fetch a single ProposalSet with its changes, evidence, validation, verification, and staleness status.";
    }

    @Override
    public Level level() {
        return Level.AUTHOR;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("id", Schemas.string("Proposal set id."));
        return Schemas.object(props, List.of("project", "id"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Proposal set id."));
        props.add("status", Schemas.string("Proposal status."));
        props.add("changes", Schemas.array("Proposed changes."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String id = Schemas.str(args, "id");
        if (id == null) {
            throw new McpException(McpError.validation(
                    "Missing required parameter 'id'.",
                    "Call apiro_list_proposals to obtain a proposal id."));
        }
        ProposalSet found = ProposalSupport.store(context).find(opened.name(), id)
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "Proposal '" + id + "' was not found for project '" + opened.name() + "'.",
                        "Call apiro_list_proposals to inspect available proposal sets.")));
        ProposalSet effective = ProposalSupport.withStaleness(found, project);
        JsonObject root = ProposalSupport.toDetailJson(effective);
        root.addProperty("schemaVersion", 1);
        return ToolResult.ok("Proposal '" + effective.id() + "' (" + effective.status().name() + ").", root);
    }
}
