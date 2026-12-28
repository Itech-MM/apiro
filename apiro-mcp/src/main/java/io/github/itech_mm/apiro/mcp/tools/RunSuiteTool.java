package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.insight.RunComparison;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.scenario.ScenarioListener;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RunSuiteTool implements McpTool {

    @Override
    public String name() {
        return "apiro_run_suite";
    }

    @Override
    public String title() {
        return "Run Suite";
    }

    @Override
    public String description() {
        return "Run multiple scenarios (by ids, folder, all, or affectedBy request/path filter), return aggregate pass/fail counts and flaky candidates, and save each run as via MCP.";
    }

    @Override
    public Level level() {
        return Level.EXECUTE;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public boolean openWorld() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("environment", Schemas.string("Optional environment name or id."));
        props.add("scenarioIds", Schemas.array("Optional list of scenario ids to run."));
        props.add("folderId", Schemas.string("Optional folder id or name to select scenarios."));
        props.add("affectedBy", Schemas.array("Optional request ids or URL/name substrings to select affected scenarios."));
        props.add("stopOnFail", Schemas.bool("Stop running remaining scenarios after the first failure."));
        JsonObject vars = new JsonObject();
        vars.addProperty("type", "object");
        vars.addProperty("description", "Optional temporary non-secret variable overrides.");
        props.add("vars", vars);
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("total", Schemas.integer("Total scenarios selected."));
        props.add("passed", Schemas.integer("Passed scenarios."));
        props.add("failed", Schemas.integer("Failed scenarios."));
        props.add("results", Schemas.array("Per-scenario outcomes."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        Environment env = ExecuteSupport.resolveEnvironment(context, project, Schemas.str(args, "environment"), opened);

        Map<String, String> varMap = OutputSupport.stringMap(args, "vars");
        ExecuteSupport.rejectSecretOverrides(project, env, varMap);
        List<Variable> runtimeVars = OutputSupport.toOverrides(varMap);
        boolean stopOnFail = ExecuteSupport.boolArg(args, "stopOnFail", false);

        List<ProjectLookup.FoundScenario> selected = ExecuteSupport.selectScenarios(context, project, args);
        String envBaseHost = ExecuteSupport.envBaseHost(project, env.id());
        for (ProjectLookup.FoundScenario found : selected) {
            ExecuteSupport.checkScenarioPolicy(
                    context, name(), opened.name(), project, env, found.scenario(), runtimeVars, envBaseHost);
        }

        if (selected.isEmpty()) {
            JsonObject empty = new JsonObject();
            empty.addProperty("schemaVersion", 1);
            empty.addProperty("environment", env.name());
            empty.addProperty("total", 0);
            empty.addProperty("passed", 0);
            empty.addProperty("failed", 0);
            empty.addProperty("cancelled", 0);
            empty.addProperty("invalid", 0);
            empty.addProperty("durationMillis", 0L);
            empty.add("flakyCandidates", new JsonArray());
            empty.add("results", new JsonArray());
            return ToolResult.ok("No matching scenarios to run.", empty);
        }

        ExecutionGuard guard = context.execution().guard();
        Redactor redactor = opened.redactor();
        int passed = 0;
        int failed = 0;
        int cancelled = 0;
        int invalid = 0;
        long totalMillis = 0L;
        Set<String> flakyAll = new LinkedHashSet<>();
        JsonArray resultsJson = new JsonArray();

        try (ExecutionGuard.Permit ignored = guard.acquireConcurrency();
             ExecuteSupport.TimeoutHandle timeout = ExecuteSupport.withTimeout(context.cancelToken(), guard.timeoutMillis())) {
            int total = selected.size();
            for (int i = 0; i < total; i++) {
                ProjectLookup.FoundScenario found = selected.get(i);
                ScenarioItem scenario = found.scenario();
                context.progress().onProgress(i, (double) total, "Running " + scenario.name());

                StepSender sender = ExecuteSupport.guardedStepSender(
                        context, project, env, name(), opened.name(), guard, envBaseHost);
                ScenarioRunner runner = new ScenarioRunner(sender);
                Map<String, String> labels = RunRecords.stepLabels(project, scenario);
                long startedAt = System.currentTimeMillis();
                ScenarioResult result = runner.run(
                        project, env.id(), scenario, runtimeVars, List.of(), timeout.token(), ScenarioListener.NONE);
                RunRecord record = ExecuteSupport.withMcpOrigin(
                        RunRecords.of(scenario, env.name(), startedAt, result,
                                step -> labels.getOrDefault(step.id(), step.name()), env.mock(), redactor));
                ExecuteSupport.saveRunRecord(opened.file(), project.id(), scenario.id(), record);

                List<RunRecord> recent = RunHistoryStore.load(opened.file(), project.id(), scenario.id());
                List<RunRecord> chronological = new ArrayList<>();
                for (int r = recent.size() - 1; r >= 0; r--) {
                    chronological.add(recent.get(r));
                }
                for (String flaky : RunComparison.detectFlaky(chronological, env.name())) {
                    flakyAll.add(scenario.name() + ": " + flaky);
                }

                totalMillis += record.millis();
                switch (record.state()) {
                    case "PASSED" -> passed++;
                    case "CANCELLED" -> cancelled++;
                    case "INVALID" -> invalid++;
                    default -> failed++;
                }

                JsonObject item = new JsonObject();
                item.addProperty("scenarioId", scenario.id());
                item.addProperty("name", scenario.name());
                item.addProperty("path", found.path());
                item.addProperty("runId", record.id());
                item.addProperty("state", record.state());
                item.addProperty("millis", record.millis());
                item.addProperty("passedSteps", record.count("PASSED"));
                item.addProperty("failedSteps", record.count("FAILED"));
                item.addProperty("message", redactor.redactText(record.message()));
                resultsJson.add(item);

                context.progress().onProgress(i + 1, (double) total,
                        scenario.name() + " -> " + record.state());
                if (timeout.token().isCancelled()) {
                    break;
                }
                if (stopOnFail && !"PASSED".equals(record.state())) {
                    break;
                }
            }
        }

        JsonArray flakyJson = new JsonArray();
        flakyAll.forEach(flakyJson::add);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("environment", env.name());
        root.addProperty("mocked", env.mock());
        root.addProperty("origin", "MCP");
        root.addProperty("total", selected.size());
        root.addProperty("passed", passed);
        root.addProperty("failed", failed);
        root.addProperty("cancelled", cancelled);
        root.addProperty("invalid", invalid);
        root.addProperty("durationMillis", totalMillis);
        root.add("flakyCandidates", flakyJson);
        root.add("results", resultsJson);

        String summary = "Suite finished: " + passed + " passed, " + failed + " failed, "
                + cancelled + " cancelled, " + invalid + " invalid (" + totalMillis + " ms).";
        return ToolResult.ok(summary, root);
    }
}
