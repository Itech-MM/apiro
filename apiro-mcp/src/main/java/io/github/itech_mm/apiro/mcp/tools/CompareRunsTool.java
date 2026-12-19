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
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.insight.RunComparison;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.ArrayList;
import java.util.List;

public final class CompareRunsTool implements McpTool {

    @Override
    public String name() {
        return "apiro_compare_runs";
    }

    @Override
    public String title() {
        return "Compare Runs";
    }

    @Override
    public String description() {
        return "Compare two stored runs of a scenario (defaults to previous vs latest) to find newly failing, newly passing, slower, and flaky steps.";
    }

    @Override
    public Level level() {
        return Level.EXECUTE;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("scenarioId", Schemas.string("Stable scenario id from apiro_list_scenarios."));
        props.add("baselineRunId", Schemas.string("Optional older run id (defaults to second-latest run)."));
        props.add("currentRunId", Schemas.string("Optional newer run id (defaults to latest run)."));
        return Schemas.object(props, List.of("project", "scenarioId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("newlyFailing", Schemas.array("Steps that passed previously and fail now."));
        props.add("newlyPassing", Schemas.array("Steps that failed previously and pass now."));
        props.add("slowerSteps", Schemas.array("Steps slower than baseline."));
        props.add("flakyCandidates", Schemas.array("Steps that flipped state across stored runs."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.FoundScenario found = context.workspace().findScenario(project, Schemas.str(args, "scenarioId"));
        List<RunRecord> runs = RunHistoryStore.load(opened.file(), project.id(), found.scenario().id());
        if (runs.size() < 2) {
            throw new McpException(McpError.notFound(
                    "Need at least 2 stored runs for scenario '" + found.scenario().name() + "' to compare.",
                    "Run apiro_run_scenario twice first."));
        }

        String currentId = Schemas.str(args, "currentRunId");
        String baselineId = Schemas.str(args, "baselineRunId");
        RunRecord current = currentId == null ? runs.get(0) : findRun(runs, currentId, "currentRunId");
        RunRecord baseline = baselineId == null ? runs.get(1) : findRun(runs, baselineId, "baselineRunId");

        List<RunRecord> chronological = new ArrayList<>();
        for (int i = runs.size() - 1; i >= 0; i--) {
            chronological.add(runs.get(i));
        }
        RunComparison.Result diff = RunComparison.compare(baseline, current, chronological);
        Redactor redactor = opened.redactor();

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("scenarioId", found.scenario().id());
        root.addProperty("scenarioName", found.scenario().name());
        root.addProperty("baselineRunId", diff.baselineRunId());
        root.addProperty("currentRunId", diff.currentRunId());
        root.addProperty("baselineState", diff.baselineState());
        root.addProperty("currentState", diff.currentState());
        root.addProperty("baselineMillis", diff.baselineMillis());
        root.addProperty("currentMillis", diff.currentMillis());
        root.add("newlyFailing", toDeltaArray(diff.newlyFailing(), redactor));
        root.add("newlyPassing", toDeltaArray(diff.newlyPassing(), redactor));
        root.add("changedStatuses", toDeltaArray(diff.changedStatuses(), redactor));
        root.add("slowerSteps", toDeltaArray(diff.slowerSteps(), redactor));
        JsonArray flaky = new JsonArray();
        diff.flakyCandidates().forEach(flaky::add);
        root.add("flakyCandidates", flaky);

        String summary = "Compared runs for '" + found.scenario().name() + "': "
                + diff.newlyFailing().size() + " newly failing, "
                + diff.newlyPassing().size() + " newly passing, "
                + diff.slowerSteps().size() + " slower, "
                + diff.flakyCandidates().size() + " flaky candidate(s).";
        return ToolResult.ok(summary, root);
    }

    private static RunRecord findRun(List<RunRecord> runs, String runId, String label) {
        return runs.stream()
                .filter(run -> run.id().equals(runId))
                .findFirst()
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "Run '" + runId + "' (" + label + ") not found.",
                        "Use apiro_get_history to inspect available run ids.")));
    }

    private static JsonArray toDeltaArray(List<RunComparison.StepDelta> deltas, Redactor redactor) {
        JsonArray array = new JsonArray();
        for (RunComparison.StepDelta delta : deltas) {
            JsonObject obj = new JsonObject();
            obj.addProperty("key", delta.key());
            obj.addProperty("name", delta.name());
            obj.addProperty("baselineState", delta.baselineState());
            obj.addProperty("currentState", delta.currentState());
            obj.addProperty("baselineStatus", delta.baselineStatus());
            obj.addProperty("currentStatus", delta.currentStatus());
            obj.addProperty("baselineMillis", delta.baselineMillis());
            obj.addProperty("currentMillis", delta.currentMillis());
            obj.addProperty("currentMessage", redactor.redactText(delta.currentMessage()));
            array.add(obj);
        }
        return array;
    }
}
