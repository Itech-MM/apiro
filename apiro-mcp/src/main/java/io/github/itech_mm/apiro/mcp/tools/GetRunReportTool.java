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
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.Comparator;
import java.util.List;

public final class GetRunReportTool implements McpTool {

    @Override
    public String name() {
        return "apiro_get_run_report";
    }

    @Override
    public String title() {
        return "Get Run Report";
    }

    @Override
    public String description() {
        return "Return a stored scenario run report (defaults to the most recent run) with redacted step summaries.";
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
        props.add("scenarioId", Schemas.string("Scenario id or path from apiro_list_scenarios."));
        props.add("runId", Schemas.string("Optional run id (defaults to the latest stored run)."));
        return Schemas.object(props, List.of("project", "scenarioId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Run id."));
        props.add("state", Schemas.string("Overall run state."));
        props.add("steps", Schemas.array("Step summaries."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.FoundScenario found = context.workspace().findScenario(project, Schemas.str(args, "scenarioId"));
        String runId = Schemas.str(args, "runId");
        RunRecord run = findRun(opened.file(), project.id(), found.scenario().id(), runId);
        Redactor redactor = opened.redactor();

        JsonArray steps = new JsonArray();
        for (RunStep step : run.steps()) {
            JsonObject s = new JsonObject();
            s.addProperty("stepId", step.stepId());
            s.addProperty("name", step.name());
            s.addProperty("state", step.state());
            s.addProperty("status", step.status());
            s.addProperty("millis", step.millis());
            s.addProperty("message", redactor.redactText(step.message()));
            steps.add(s);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("id", run.id());
        root.addProperty("scenarioId", found.scenario().id());
        root.addProperty("scenario", run.scenarioName());
        root.addProperty("environment", run.environmentName());
        root.addProperty("state", run.state());
        root.addProperty("message", redactor.redactText(run.message()));
        root.addProperty("millis", run.millis());
        root.addProperty("startedAt", run.startedAt());
        root.addProperty("mocked", run.mocked());
        root.addProperty("passed", run.count("PASSED"));
        root.addProperty("failed", run.count("FAILED"));
        root.add("steps", steps);

        String summary = run.scenarioName() + " [" + run.state() + "] (" + run.steps().size()
                + " steps, " + run.millis() + " ms)";
        return ToolResult.ok(summary, root);
    }

    static RunRecord findRun(java.nio.file.Path projectFile, String projectId, String scenarioId, String runId) {
        List<RunRecord> runs = RunHistoryStore.load(projectFile, projectId, scenarioId);
        if (runs.isEmpty()) {
            throw new McpException(McpError.notFound(
                    "No stored runs found for scenario '" + scenarioId + "'.",
                    "Run the scenario first or check apiro_get_history."));
        }
        if (runId == null || runId.isBlank()) {
            return runs.stream().max(Comparator.comparingLong(RunRecord::startedAt)).orElse(runs.get(0));
        }
        return runs.stream()
                .filter(r -> r.id().equals(runId))
                .findFirst()
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "No run with id '" + runId + "' for scenario '" + scenarioId + "'.",
                        "Call apiro_get_history to see stored run ids.")));
    }
}
