package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.insight.ProjectCheck;
import java.util.List;

public final class CheckProjectTool implements McpTool {

    @Override
    public String name() {
        return "apiro_check_project";
    }

    @Override
    public String title() {
        return "Check Project";
    }

    @Override
    public String description() {
        return "Run ProjectDoctor plus checks for unresolved variables, missing step requests, duplicate names, and unused captures.";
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
        props.add("environment", Schemas.string("Optional environment name or id."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("errors", Schemas.integer("Total error findings."));
        props.add("warnings", Schemas.integer("Total warning findings."));
        props.add("findings", Schemas.array("Structured health findings with suggested tool."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String envRef = Schemas.str(args, "environment");
        String envId = envRef == null
                ? OutputSupport.defaultEnvId(project, opened.opened().state())
                : context.workspace().findEnvironment(project, envRef).id();
        ProjectCheck.Report report = ProjectCheck.check(project, opened.opened().state(), envId);
        Redactor redactor = opened.redactor();

        JsonArray findings = new JsonArray();
        for (ProjectCheck.Finding finding : report.findings()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("severity", finding.severity());
            obj.addProperty("category", finding.category());
            obj.addProperty("code", finding.code());
            obj.addProperty("title", redactor.redactText(finding.title()));
            obj.addProperty("detail", redactor.redactText(finding.detail()));
            if (!finding.itemId().isEmpty()) {
                obj.addProperty("itemId", finding.itemId());
            }
            if (!finding.suggestedFix().isEmpty()) {
                obj.addProperty("suggestedFix", redactor.redactText(finding.suggestedFix()));
            }
            obj.addProperty("suggestedTool", finding.suggestedTool());
            findings.add(obj);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", report.projectName());
        root.addProperty("environment", report.environmentName());
        root.addProperty("errors", report.errors());
        root.addProperty("warnings", report.warnings());
        root.add("findings", findings);

        String envSuffix = report.environmentName().isBlank() ? "" : " (" + report.environmentName() + ")";
        String text = report.projectName() + envSuffix + ": " + report.errors() + " error(s), "
                + report.warnings() + " warning(s), " + report.findings().size() + " finding(s).";
        return ToolResult.ok(text, root);
    }
}
