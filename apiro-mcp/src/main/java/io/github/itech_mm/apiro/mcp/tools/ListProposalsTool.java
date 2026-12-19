package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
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
import java.util.Locale;

public final class ListProposalsTool implements McpTool {

    @Override
    public String name() {
        return "apiro_list_proposals";
    }

    @Override
    public String title() {
        return "List proposal sets";
    }

    @Override
    public String description() {
        return "List pending, accepted, partial, rejected, and stale proposal sets for a project.";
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
        props.add("status", Schemas.string("Optional filter: PENDING, ACCEPTED, PARTIAL, REJECTED, STALE."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("total", Schemas.integer("Total matching proposals."));
        props.add("proposals", Schemas.array("Proposal summaries."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String statusRaw = Schemas.str(args, "status");
        ProposalSet.Status filter = null;
        if (statusRaw != null) {
            try {
                filter = ProposalSet.Status.valueOf(statusRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                throw new McpException(McpError.validation(
                        "Invalid status '" + statusRaw + "'.",
                        "Use one of: PENDING, ACCEPTED, PARTIAL, REJECTED, STALE."));
            }
        }

        List<ProposalSet> all = ProposalSupport.store(context).list(opened.name(), null);
        JsonArray arr = new JsonArray();
        for (ProposalSet raw : all) {
            ProposalSet effective = ProposalSupport.withStaleness(raw, project);
            if (filter != null && effective.status() != filter) {
                continue;
            }
            arr.add(ProposalSupport.toSummaryJson(effective));
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", opened.name());
        root.addProperty("total", arr.size());
        root.add("proposals", arr);
        return ToolResult.ok("Found " + arr.size() + " proposal set(s) for '" + opened.name() + "'.", root);
    }
}
