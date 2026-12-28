package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.service.scenario.DatasetListener;
import io.github.itech_mm.apiro.service.scenario.DatasetResult;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.scenario.RunReport;
import io.github.itech_mm.apiro.service.scenario.ScenarioListener;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.StepResult;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class RunScenarioTool implements McpTool {

    @Override
    public String name() {
        return "apiro_run_scenario";
    }

    @Override
    public String title() {
        return "Run Scenario";
    }

    @Override
    public String description() {
        return "Run a scenario against an allowed environment, report per-step results without leaking captured values, record the run as via MCP, and optionally write JUnit/HTML reports inside the project directory.";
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
        props.add("scenarioId", Schemas.string("Stable scenario id from apiro_list_scenarios."));
        props.add("environment", Schemas.string("Optional environment name or id."));
        JsonObject vars = new JsonObject();
        vars.addProperty("type", "object");
        vars.addProperty("description", "Optional temporary non-secret variable overrides.");
        props.add("vars", vars);
        props.add("dataset", Schemas.string("Optional CSV/TSV dataset path inside the project directory."));
        props.add("startRow", Schemas.integer("Optional 1-based starting dataset row."));
        props.add("endRow", Schemas.integer("Optional 1-based ending dataset row."));
        props.add("stopOnFail", Schemas.bool("Stop dataset execution on the first failed row."));
        props.add("reportDir", Schemas.string("Optional relative directory inside the project directory for JUnit XML and HTML reports."));
        return Schemas.object(props, List.of("project", "scenarioId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("scenarioId", Schemas.string("Scenario id."));
        props.add("state", Schemas.string("Run state: PASSED, FAILED, CANCELLED, or INVALID."));
        props.add("steps", Schemas.array("Per-step results without captured variable values."));
        props.add("runId", Schemas.string("Saved run history id."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ProjectLookup.FoundScenario found = context.workspace().findScenario(project, Schemas.str(args, "scenarioId"));
        ScenarioItem scenario = found.scenario();
        Environment env = ExecuteSupport.resolveEnvironment(context, project, Schemas.str(args, "environment"), opened);

        Map<String, String> varMap = OutputSupport.stringMap(args, "vars");
        ExecuteSupport.rejectSecretOverrides(project, env, varMap);
        List<Variable> runtimeVars = OutputSupport.toOverrides(varMap);

        String envBaseHost = ExecuteSupport.envBaseHost(project, env.id());
        ExecuteSupport.checkScenarioPolicy(
                context, name(), opened.name(), project, env, scenario, runtimeVars, envBaseHost);

        String datasetRaw = Schemas.str(args, "dataset");
        Path datasetPath = ExecuteSupport.resolveContainedPath(opened.file(), datasetRaw, "dataset");
        String reportDirRaw = Schemas.str(args, "reportDir");
        Path reportDir = ExecuteSupport.resolveContainedPath(opened.file(), reportDirRaw, "reportDir");

        CsvData.Table datasetTable = null;
        DatasetConfig datasetConfig = null;
        if (datasetPath != null) {
            if (!Files.isRegularFile(datasetPath)) {
                throw new McpException(McpError.notFound(
                        "Dataset file not found: " + datasetRaw,
                        "Provide a valid CSV or TSV path inside the project directory."));
            }
            String delimiter = datasetRaw.toLowerCase(Locale.ROOT).endsWith(".tsv") ? "\t" : ",";
            int startRow = Schemas.intArg(args, "startRow") == null ? 0 : Math.max(0, Schemas.intArg(args, "startRow"));
            int endRow = Schemas.intArg(args, "endRow") == null ? 0 : Math.max(0, Schemas.intArg(args, "endRow"));
            boolean stopOnFail = ExecuteSupport.boolArg(args, "stopOnFail", false);
            datasetConfig = new DatasetConfig(datasetPath.toString(), delimiter, true, startRow, endRow, stopOnFail);
            try {
                datasetTable = CsvData.read(datasetPath, datasetConfig);
            } catch (IOException error) {
                throw new McpException(McpError.validation(
                        "Failed to read dataset: " + error.getMessage(),
                        "Check file encoding and CSV formatting."));
            }
        }

        ExecutionGuard guard = context.execution().guard();
        StepSender sender = ExecuteSupport.guardedStepSender(context, project, env, name(), opened.name(), guard, envBaseHost);
        ScenarioRunner runner = new ScenarioRunner(sender);
        Map<String, String> labels = RunRecords.stepLabels(project, scenario);
        Redactor redactor = opened.redactor();
        long startedAt = System.currentTimeMillis();

        RunRecord record;
        boolean timedOut;
        try (ExecutionGuard.Permit ignored = guard.acquireConcurrency();
             ExecuteSupport.TimeoutHandle timeout = ExecuteSupport.withTimeout(context.cancelToken(), guard.timeoutMillis())) {
            if (datasetTable != null) {
                int totalRows = datasetTable.size();
                DatasetListener listener = new DatasetListener() {
                    @Override
                    public void onDatasetStarted(int total) {
                        context.progress().onProgress(0, (double) total, "Starting dataset run (" + total + " rows)");
                    }

                    @Override
                    public void onIterationFinished(DatasetResult.IterationResult iteration) {
                        context.progress().onProgress(
                                iteration.rowNumber(),
                                (double) totalRows,
                                "Completed row " + iteration.rowNumber() + "/" + totalRows);
                    }
                };
                DatasetResult datasetResult = runner.runDataset(
                        project, env.id(), scenario, runtimeVars, datasetTable, datasetConfig, timeout.token(), listener);
                record = ExecuteSupport.withMcpOrigin(
                        RunRecords.ofDataset(scenario, env.name(), startedAt, datasetResult, labels, env.mock(),
                                redactor));
            } else {
                AtomicInteger done = new AtomicInteger();
                AtomicInteger total = new AtomicInteger(Math.max(1, scenario.steps().size()));
                ScenarioListener listener = new ScenarioListener() {
                    @Override
                    public void onStarted(List<Step> steps) {
                        total.set(Math.max(1, steps.size()));
                        context.progress().onProgress(0, (double) total.get(), "Starting " + scenario.name());
                    }

                    @Override
                    public void onStepFinished(StepResult result) {
                        int count = done.incrementAndGet();
                        String stepName = labels.getOrDefault(result.step().id(), result.step().name());
                        context.progress().onProgress(
                                count, (double) total.get(), stepName + " -> " + result.state().name());
                    }
                };
                ScenarioResult result = runner.run(
                        project, env.id(), scenario, runtimeVars, List.of(), timeout.token(), listener);
                record = ExecuteSupport.withMcpOrigin(
                        RunRecords.of(scenario, env.name(), startedAt, result,
                                step -> labels.getOrDefault(step.id(), step.name()), env.mock(), redactor));
            }
            timedOut = timeout.timedOut().get();
        }

        long runWallMillis = Math.max(0L, System.currentTimeMillis() - startedAt);
        ExecuteSupport.saveRunRecord(opened.file(), project.id(), scenario.id(), record);

        JsonObject reports = writeReports(reportDir, opened.file(), record);
        JsonArray stepsJson = new JsonArray();
        Map<String, Integer> stepDelays = new HashMap<>();
        for (Step step : scenario.steps()) {
            if (step.delayMillis() > 0) {
                stepDelays.put(step.id(), step.delayMillis());
            }
        }
        int passed = 0;
        int failed = 0;
        int skipped = 0;
        long stepSumMillis = 0L;
        long configuredDelayMillis = 0L;
        for (RunStep step : record.steps()) {
            stepSumMillis += Math.max(0L, step.millis());
            switch (step.state()) {
                case "PASSED" -> {
                    passed++;
                    configuredDelayMillis += stepDelays.getOrDefault(step.stepId(), 0);
                }
                case "FAILED" -> {
                    failed++;
                    configuredDelayMillis += stepDelays.getOrDefault(step.stepId(), 0);
                }
                default -> skipped++;
            }
            JsonObject s = new JsonObject();
            s.addProperty("stepId", step.stepId());
            s.addProperty("name", step.name());
            s.addProperty("state", step.state());
            s.addProperty("status", step.status());
            s.addProperty("millis", step.millis());
            s.addProperty("message", redactor.redactText(step.message()));
            s.addProperty("detail", redactor.redactText(step.detail()));
            stepsJson.add(s);
        }

        long overheadMillis = Math.max(0L, record.millis() - stepSumMillis);
        long unattributedMillis = Math.max(0L, overheadMillis - configuredDelayMillis);
        JsonObject timing = new JsonObject();
        timing.addProperty("totalMillis", record.millis());
        timing.addProperty("stepSumMillis", stepSumMillis);
        timing.addProperty("overheadMillis", overheadMillis);
        timing.addProperty("configuredDelayMillis", configuredDelayMillis);
        timing.addProperty("wallMillis", runWallMillis);
        if (overheadMillis >= 200L) {
            timing.addProperty("note",
                    "Run overhead of " + overheadMillis + " ms includes configured step delays ("
                            + configuredDelayMillis + " ms) executed outside step timers and runner/loop/mock setup ("
                            + unattributedMillis + " ms).");
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("runId", record.id());
        root.addProperty("scenarioId", scenario.id());
        root.addProperty("scenarioName", scenario.name());
        root.addProperty("environment", env.name());
        root.addProperty("mocked", record.mocked());
        root.addProperty("origin", record.origin());
        root.addProperty("state", record.state());
        root.addProperty("timedOut", timedOut);
        root.addProperty("message", redactor.redactText(record.message()));
        root.addProperty("millis", record.millis());
        root.addProperty("passed", passed);
        root.addProperty("failed", failed);
        root.addProperty("skipped", skipped);
        root.add("timing", timing);
        root.add("steps", stepsJson);
        if (reports != null) {
            root.add("reports", reports);
        }

        String summary = "Scenario '" + scenario.name() + "' finished: " + record.state()
                + " (" + passed + " passed, " + failed + " failed, " + skipped + " skipped, "
                + record.millis() + " ms).";
        return ToolResult.ok(summary, root);
    }

    private static JsonObject writeReports(Path reportDir, Path projectFile, RunRecord record) {
        if (reportDir == null) {
            return null;
        }
        try {
            Files.createDirectories(reportDir);
            Path junit = reportDir.resolve(RunReport.fileName(record, "xml"));
            Path html = reportDir.resolve(RunReport.fileName(record, "html"));
            Files.writeString(junit, RunReport.junitXml(record), StandardCharsets.UTF_8);
            Files.writeString(html, RunReport.html(record, ZoneId.systemDefault()), StandardCharsets.UTF_8);
            Path root = projectFile.toAbsolutePath().normalize().getParent();
            JsonObject out = new JsonObject();
            out.addProperty("junit", root == null ? junit.toString() : root.relativize(junit.toAbsolutePath().normalize()).toString());
            out.addProperty("html", root == null ? html.toString() : root.relativize(html.toAbsolutePath().normalize()).toString());
            return out;
        } catch (IOException error) {
            throw new McpException(McpError.internal(
                    "Failed to write scenario reports: " + error.getMessage(),
                    "Check directory permissions inside the project folder."));
        }
    }
}
