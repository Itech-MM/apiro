package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.List;

public final class GetStepDetailTool implements McpTool {

    @Override
    public String name() {
        return "apiro_get_step_detail";
    }

    @Override
    public String title() {
        return "Get Step Detail";
    }

    @Override
    public String description() {
        return "Return redacted detail, status, message, and optional JSON path slice for one step of a stored scenario run.";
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
        props.add("scenarioId", Schemas.string("Scenario id or path."));
        props.add("stepId", Schemas.string("Step id or step name from apiro_get_run_report."));
        props.add("runId", Schemas.string("Optional run id (defaults to latest)."));
        props.add("select", Schemas.string("Optional JSON path to slice JSON step detail."));
        return Schemas.object(props, List.of("project", "scenarioId", "stepId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("stepId", Schemas.string("Step id."));
        props.add("state", Schemas.string("Step state."));
        props.add("detail", Schemas.string("Redacted, truncated step detail."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.FoundScenario found = context.workspace().findScenario(project, Schemas.str(args, "scenarioId"));
        RunRecord run = GetRunReportTool.findRun(
                opened.file(), project.id(), found.scenario().id(), Schemas.str(args, "runId"));
        String stepRef = Schemas.str(args, "stepId");
        RunStep step = run.steps().stream()
                .filter(s -> s.stepId().equals(stepRef) || s.name().equalsIgnoreCase(stepRef))
                .findFirst()
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "Step '" + stepRef + "' not found in run '" + run.id() + "'.",
                        "Call apiro_get_run_report to see step ids.")));

        Redactor redactor = opened.redactor();
        OutputSupport.SliceResult detail = OutputSupport.shape(
                step.detail(),
                Schemas.str(args, "select"),
                context.policyContext().outputBytes(),
                redactor);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("runId", run.id());
        root.addProperty("scenarioId", found.scenario().id());
        root.addProperty("stepId", step.stepId());
        root.addProperty("name", step.name());
        root.addProperty("state", step.state());
        root.addProperty("status", step.status());
        root.addProperty("millis", step.millis());
        root.addProperty("message", redactor.redactText(step.message()));
        root.addProperty("detail", detail.text());
        root.addProperty("truncated", detail.truncated());
        root.addProperty("originalBytes", detail.originalBytes());
        if (detail.truncated()) {
            root.addProperty("hint", "Output truncated. Pass select with a JSON path to read a slice.");
        }

        String summary = step.name() + " [" + step.state() + "] status=" + step.status()
                + " (" + step.millis() + " ms)";
        return ToolResult.ok(summary, root);
    }
}
