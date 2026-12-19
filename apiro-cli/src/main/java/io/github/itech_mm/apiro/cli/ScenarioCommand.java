package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_framework.core.annotations.components.levels.Presentation;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.service.scenario.CoreStepSender;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.service.scenario.DatasetListener;
import io.github.itech_mm.apiro.service.scenario.DatasetResult;
import io.github.itech_mm.apiro.service.scenario.RunLog;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.scenario.RunReport;
import io.github.itech_mm.apiro.service.scenario.ScenarioListener;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.StepResult;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.workspace.ProjectFiles;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Presentation
public final class ScenarioCommand implements Command {
    private static final String ENV = "--env";
    private static final String ENV_SHORT = "-e";
    private static final String VAR = "--var";
    private static final String DATASET = "--dataset";
    private static final String DELIMITER = "--delimiter";
    private static final String NO_HEADER = "--no-header";
    private static final String START_ROW = "--start-row";
    private static final String END_ROW = "--end-row";
    private static final String STOP_ON_FAIL = "--stop-on-fail";
    private static final String JUNIT = "--junit";
    private static final String HTML = "--html";
    private static final String JSON = "--json";
    private static final String FAIL = "--fail";
    private static final String QUIET = "--quiet";
    private static final String QUIET_SHORT = "-q";
    private static final int FAILURE_EXIT = 3;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    @Use
    private RequestExecutor executor;

    @Use
    private CliSession session;

    private RequestTransport overrideTransport;

    record ScenarioSummaryLine(String id, String name, String path, int steps, String dataset) {
    }

    record StepJson(String id, String name, String state, int status, long millis, String message) {
    }

    record IterationJson(int rowNumber, String state, long millis, String message, List<StepJson> steps) {
    }

    record RunJson(String scenarioId, String scenario, String environment, String state, boolean mocked,
                   long millis, String message, int passed, int failed, int skipped,
                   List<StepJson> steps, List<IterationJson> iterations) {
    }

    void transport(RequestTransport transport) {
        this.overrideTransport = transport;
    }

    @Override
    public String name() {
        return "scenario";
    }

    @Override
    public String summary() {
        return "List or run scenarios in a project";
    }

    @Override
    public String usage() {
        return """
                Usage: apiro scenario list <project> [--json]
                       apiro scenario run <project> <scenario-id-or-name> [options]

                list     Lists all scenarios in a project with step counts and datasets.
                run      Executes a scenario or dataset pass against a real or mock environment.

                <project> is a name shown by 'apiro projects', or the path of a project file.

                Options for 'run':
                  -e, --env <name>      Active environment name (supports mock environments)
                  --var <name=value>    Override a variable for this run (repeatable)
                  --dataset <file>      Run once per row of a CSV/TSV file
                  --delimiter <char>    Dataset delimiter (default: comma, or tab for .tsv)
                  --no-header           Treat first dataset row as data rather than headers
                  --start-row <n>       1-based start row for dataset
                  --end-row <n>         1-based end row for dataset
                  --stop-on-fail        Halt remaining dataset rows after first failure
                  --junit <file>        Write JUnit XML report to <file>
                  --html <file>         Write HTML report to <file>
                  --json                Print structured JSON run summary to stdout
                  --fail                Exit with code 3 if the scenario or any dataset pass fails
                  -q, --quiet           Suppress banner and verbose step progress
                """;
    }

    @Override
    public Set<String> valueOptions() {
        return Set.of(ENV, ENV_SHORT, VAR, DATASET, DELIMITER, START_ROW, END_ROW, JUNIT, HTML);
    }

    @Override
    public Set<String> flagOptions() {
        return Set.of(NO_HEADER, STOP_ON_FAIL, JSON, FAIL, QUIET, QUIET_SHORT);
    }

    @Override
    public int run(Arguments arguments, PrintStream out, PrintStream err) throws IOException {
        List<String> given = arguments.positionals();
        String action = given.isEmpty() ? "" : given.get(0);
        if (action.equals("list") && given.size() == 2) {
            list(ProjectFiles.open(given.get(1)).project(), arguments.flag(JSON), out);
            return 0;
        }
        if (action.equals("run") && given.size() == 3) {
            return executeRun(given.get(1), given.get(2), arguments, out);
        }
        throw new CliException("Expected 'list <project>' or 'run <project> <scenario-id-or-name>'");
    }

    private static void list(Project project, boolean json, PrintStream out) {
        List<ScenarioSummaryLine> lines = ProjectLookup.scenarios(project).stream()
                .map(found -> new ScenarioSummaryLine(
                        found.scenario().id(),
                        found.scenario().name(),
                        found.path(),
                        found.scenario().steps().size(),
                        found.scenario().dataset() != null && found.scenario().dataset().isConfigured()
                                ? found.scenario().dataset().filePath()
                                : ""))
                .toList();
        if (json) {
            out.println(GSON.toJson(lines));
            return;
        }
        if (lines.isEmpty()) {
            out.println("No scenarios.");
            return;
        }
        out.println("Project: " + project.name() + " (" + lines.size()
                + (lines.size() == 1 ? " scenario)" : " scenarios)"));
        out.println();
        for (ScenarioSummaryLine line : lines) {
            String ds = line.dataset().isEmpty() ? "" : "  [dataset: " + line.dataset() + "]";
            out.println("  " + line.id() + "  " + line.path() + "  (" + line.steps()
                    + (line.steps() == 1 ? " step)" : " steps)") + ds);
        }
    }

    private int executeRun(String projectRef, String scenarioRef, Arguments arguments, PrintStream out)
            throws IOException {
        String projectFile = ProjectFiles.resolve(projectRef);
        Project project = ProjectFiles.openFile(projectFile).project();
        ProjectLookup.FoundScenario found = ProjectLookup.scenario(project, scenarioRef);
        ScenarioItem scenario = found.scenario();
        Environment environment = environment(project, arguments);
        String environmentId = environment == null ? "" : environment.id();
        String environmentName = environment == null ? "" : environment.name();
        List<Variable> overrides = variables(arguments.values(VAR));
        boolean mocked = MockTransport.isMock(project, environmentId);
        boolean jsonOutput = arguments.flag(JSON);
        boolean quiet = isQuiet(arguments);
        boolean verbose = !jsonOutput && !quiet;

        Path projectPath = Path.of(projectFile);
        DatasetConfig datasetConfig = resolveDatasetConfig(arguments, scenario.dataset(), projectPath);
        Path junitPath = parseOutputPath(arguments.value(JUNIT), JUNIT);
        Path htmlPath = parseOutputPath(arguments.value(HTML), HTML);

        StepSender sender = CoreStepSender.forProject(project, environmentId, activeTransport());
        ScenarioRunner runner = new ScenarioRunner(sender);
        Map<String, String> labels = RunRecords.stepLabels(project, scenario);
        long startedAt = System.currentTimeMillis();
        CancelToken token = new CancelToken();

        if (datasetConfig != null) {
            return runDataset(project, environmentId, environmentName, scenario, found.path(), overrides,
                    datasetConfig, runner, labels, startedAt, mocked, junitPath, htmlPath, jsonOutput,
                    verbose, arguments.flag(FAIL), token, out);
        }
        return runSingle(project, environmentId, environmentName, scenario, found.path(), overrides,
                runner, labels, startedAt, mocked, junitPath, htmlPath, jsonOutput,
                verbose, arguments.flag(FAIL), token, out);
    }

    private int runSingle(Project project, String environmentId, String environmentName, ScenarioItem scenario,
                          String scenarioPath, List<Variable> overrides, ScenarioRunner runner,
                          Map<String, String> labels, long startedAt, boolean mocked,
                          Path junitPath, Path htmlPath, boolean jsonOutput, boolean verbose, boolean failFlag,
                          CancelToken token, PrintStream out) throws IOException {
        if (verbose) {
            out.println("Running scenario: " + scenarioPath
                    + (environmentName.isBlank() ? "" : "  [" + environmentName + (mocked ? ", mock" : "") + "]"));
        }
        ScenarioListener listener = verbose ? new ScenarioListener() {
            @Override
            public void onStepFinished(StepResult result) {
                String label = labels.getOrDefault(result.step().id(), RunLog.label(result.step()));
                RunLog.stepLines(result, label).forEach(out::println);
            }
        } : ScenarioListener.NONE;

        ScenarioResult result = runner.run(project, environmentId, scenario, overrides, List.of(), token, listener);
        RunRecord record = RunRecords.of(scenario, environmentName, startedAt, result,
                step -> labels.getOrDefault(step.id(), RunLog.label(step)), mocked);
        writeReports(record, junitPath, htmlPath);

        if (jsonOutput) {
            List<StepJson> stepJsons = record.steps().stream().map(ScenarioCommand::toStepJson).toList();
            int passed = (int) record.count("PASSED");
            int failed = (int) record.count("FAILED");
            int skipped = record.steps().size() - passed - failed;
            out.println(GSON.toJson(new RunJson(scenario.id(), scenarioPath, environmentName,
                    result.state().name(), mocked, result.millis(), result.message(),
                    passed, failed, skipped, stepJsons, List.of())));
        } else {
            out.println(RunLog.summary(result));
        }

        boolean bad = result.state() != ScenarioResult.State.PASSED;
        return failFlag && bad ? FAILURE_EXIT : 0;
    }

    private int runDataset(Project project, String environmentId, String environmentName, ScenarioItem scenario,
                           String scenarioPath, List<Variable> overrides, DatasetConfig config,
                           ScenarioRunner runner, Map<String, String> labels, long startedAt, boolean mocked,
                           Path junitPath, Path htmlPath, boolean jsonOutput, boolean verbose, boolean failFlag,
                           CancelToken token, PrintStream out) throws IOException {
        Path csvPath = Path.of(config.filePath());
        CsvData.Table table = CsvData.read(csvPath, new DatasetConfig(config.filePath(), config.delimiter(),
                config.hasHeader(), 0, 0, config.stopOnFailure()));
        if (verbose) {
            out.println("Running dataset scenario: " + scenarioPath + " (" + csvPath.getFileName() + ")"
                    + (environmentName.isBlank() ? "" : "  [" + environmentName + (mocked ? ", mock" : "") + "]"));
        }
        DatasetListener listener = verbose ? new DatasetListener() {
            @Override
            public void onIterationStarted(int rowNumber, int totalRows, Map<String, String> rowData) {
                out.println();
                out.println("=== Row " + rowNumber + "/" + totalRows + " ===");
            }

            @Override
            public ScenarioListener iterationListener(int rowNumber, int totalRows, Map<String, String> rowData) {
                return new ScenarioListener() {
                    @Override
                    public void onStepFinished(StepResult result) {
                        String label = labels.getOrDefault(result.step().id(), RunLog.label(result.step()));
                        RunLog.stepLines(result, label).forEach(out::println);
                    }

                    @Override
                    public void onFinished(ScenarioResult result) {
                        out.println(RunLog.summary(result));
                    }
                };
            }
        } : DatasetListener.NONE;

        DatasetResult result = runner.runDataset(project, environmentId, scenario, overrides, table, config,
                token, listener);
        RunRecord record = RunRecords.ofDataset(scenario, environmentName, startedAt, result, labels, mocked);
        writeReports(record, junitPath, htmlPath);

        if (jsonOutput) {
            List<IterationJson> iterJsons = new ArrayList<>();
            for (DatasetResult.IterationResult iter : result.iterations()) {
                ScenarioResult rowRes = iter.result();
                List<StepJson> rowSteps = rowRes == null ? List.of() : rowRes.steps().stream()
                        .map(sr -> new StepJson(sr.step().id(),
                                labels.getOrDefault(sr.step().id(), RunLog.label(sr.step())),
                                sr.state().name(), sr.status(), sr.millis(), sr.message()))
                        .toList();
                iterJsons.add(new IterationJson(iter.rowNumber(),
                        rowRes == null ? "" : rowRes.state().name(),
                        rowRes == null ? 0 : rowRes.millis(),
                        rowRes == null ? "" : rowRes.message(),
                        rowSteps));
            }
            int passed = (int) result.count(ScenarioResult.State.PASSED);
            int failed = result.iterations().size() - passed;
            out.println(GSON.toJson(new RunJson(scenario.id(), scenarioPath, environmentName,
                    result.state().name(), mocked, result.millis(), result.message(),
                    passed, failed, 0, List.of(), iterJsons)));
        } else {
            if (verbose) {
                out.println();
            }
            out.println(RunLog.datasetSummary(result));
        }

        boolean bad = result.state() != ScenarioResult.State.PASSED;
        return failFlag && bad ? FAILURE_EXIT : 0;
    }

    private static StepJson toStepJson(RunStep step) {
        return new StepJson(step.stepId(), step.name(), step.state(), step.status(), step.millis(), step.message());
    }

    private static void writeReports(RunRecord record, Path junitPath, Path htmlPath) throws IOException {
        if (junitPath != null) {
            writeFile(junitPath, RunReport.junitXml(record));
        }
        if (htmlPath != null) {
            writeFile(htmlPath, RunReport.html(record, ZoneId.systemDefault()));
        }
    }

    private static void writeFile(Path path, String content) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private RequestTransport activeTransport() {
        return overrideTransport != null ? overrideTransport : executor;
    }

    private boolean isQuiet(Arguments arguments) {
        if (arguments.flag(QUIET) || arguments.flag(QUIET_SHORT)) {
            return true;
        }
        if (session == null || session.arguments() == null) {
            return false;
        }
        for (String arg : session.arguments()) {
            if ("--".equals(arg)) {
                break;
            }
            if (QUIET.equals(arg) || QUIET_SHORT.equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static DatasetConfig resolveDatasetConfig(Arguments arguments, DatasetConfig saved, Path projectPath) {
        String cliDataset = arguments.value(DATASET);
        boolean useDataset = cliDataset != null || (saved != null && saved.isConfigured());
        if (!useDataset) {
            return null;
        }
        String rawPath = cliDataset != null ? cliDataset : saved.filePath();
        Path resolvedPath = resolveDatasetPath(rawPath, projectPath);
        if (!Files.isRegularFile(resolvedPath)) {
            throw new CliException("Dataset file not found: " + rawPath);
        }
        String delimiter = arguments.value(DELIMITER);
        if (delimiter == null) {
            if (cliDataset == null && saved != null && !saved.delimiter().isEmpty()) {
                delimiter = saved.delimiter();
            } else {
                delimiter = rawPath.toLowerCase(Locale.ROOT).endsWith(".tsv") ? "\t" : ",";
            }
        }
        boolean hasHeader = !arguments.flag(NO_HEADER)
                && (cliDataset != null || saved == null || saved.hasHeader());
        int startRow = parseOptionalPositiveInt(arguments.value(START_ROW), START_ROW,
                cliDataset == null && saved != null ? saved.startRow() : 0);
        int endRow = parseOptionalPositiveInt(arguments.value(END_ROW), END_ROW,
                cliDataset == null && saved != null ? saved.endRow() : 0);
        boolean stopOnFail = arguments.flag(STOP_ON_FAIL)
                || (cliDataset == null && saved != null && saved.stopOnFailure());
        return new DatasetConfig(resolvedPath.toString(), delimiter, hasHeader, startRow, endRow, stopOnFail);
    }

    private static Path resolveDatasetPath(String rawPath, Path projectPath) {
        Path direct;
        try {
            direct = Path.of(rawPath);
        } catch (InvalidPathException error) {
            throw new CliException("Invalid dataset path: " + rawPath);
        }
        if (direct.isAbsolute() || Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = projectPath.toAbsolutePath().getParent();
        if (parent != null) {
            Path relative = parent.resolve(direct).normalize();
            if (Files.isRegularFile(relative)) {
                return relative;
            }
        }
        return direct;
    }

    private static int parseOptionalPositiveInt(String value, String option, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed <= 0) {
                throw new CliException("Option " + option + " must be greater than 0");
            }
            return parsed;
        } catch (NumberFormatException error) {
            throw new CliException("Option " + option + " expects an integer, got: " + value);
        }
    }

    private static Path parseOutputPath(String raw, String option) {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank()) {
            throw new CliException("Option " + option + " needs a file path");
        }
        try {
            return Path.of(raw);
        } catch (InvalidPathException error) {
            throw new CliException("Invalid path for " + option + ": " + raw);
        }
    }

    private static Environment environment(Project project, Arguments arguments) {
        String reference = arguments.value(ENV) != null ? arguments.value(ENV) : arguments.value(ENV_SHORT);
        return reference == null ? null : ProjectLookup.environment(project, reference);
    }

    private static List<Variable> variables(List<String> assignments) {
        List<Variable> result = new ArrayList<>();
        for (String assignment : assignments) {
            int equals = assignment.indexOf('=');
            String name = equals < 0 ? "" : assignment.substring(0, equals).trim();
            if (name.isEmpty()) {
                throw new CliException("Expected --var name=value, got: " + assignment);
            }
            result.removeIf(variable -> variable.key().equals(name));
            result.add(new Variable(name, assignment.substring(equals + 1), true, false));
        }
        return result;
    }
}
