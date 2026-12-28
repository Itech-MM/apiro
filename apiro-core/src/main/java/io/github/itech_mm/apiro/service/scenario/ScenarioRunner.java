package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ScenarioRunner {

    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private record Route(Step next, StepResult.BranchDecision decision, boolean recovered, int delayMillis) {
    }

    private static final long SLICE_MILLIS = 50;
    private static final int MAX_TOTAL_STEPS = 10000;
    private static final String AFTER_FAILURE = "Skipped after an earlier failure";
    private static final String BRANCH_NOT_TAKEN = "Branch not taken";
    private static final String CANCELLED = "Run cancelled";

    private final StepSender sender;
    private final Sleeper sleeper;
    private final RequestSettings defaultSettings;

    public ScenarioRunner(StepSender sender) {
        this(sender, Thread::sleep, null);
    }

    public ScenarioRunner(StepSender sender, RequestSettings defaultSettings) {
        this(sender, Thread::sleep, defaultSettings);
    }

    public ScenarioRunner(StepSender sender, Sleeper sleeper) {
        this(sender, sleeper, null);
    }

    public ScenarioRunner(StepSender sender, Sleeper sleeper, RequestSettings defaultSettings) {
        this.sender = Objects.requireNonNull(sender);
        this.sleeper = Objects.requireNonNull(sleeper);
        this.defaultSettings = defaultSettings == null
                ? RequestSettings.defaults().withDefaults()
                : defaultSettings.withDefaults();
    }

    public ScenarioResult run(Project project, String environmentId, ScenarioItem scenario, CancelToken token) {
        return run(project, environmentId, scenario, List.of(), token, ScenarioListener.NONE);
    }

    public ScenarioResult run(Project project, String environmentId, ScenarioItem scenario, CancelToken token,
                              ScenarioListener listener) {
        return run(project, environmentId, scenario, List.of(), token, listener);
    }

    public ScenarioResult run(Project project, String environmentId, ScenarioItem scenario,
                              List<Variable> datasetRow, CancelToken token, ScenarioListener listener) {
        return run(project, environmentId, scenario, List.of(), datasetRow, token, listener);
    }

    public ScenarioResult run(Project project, String environmentId, ScenarioItem scenario,
                              List<Variable> variableOverrides, List<Variable> datasetRow,
                              CancelToken token, ScenarioListener listener) {
        Objects.requireNonNull(project);
        Objects.requireNonNull(scenario);
        Objects.requireNonNull(token);
        Objects.requireNonNull(listener);
        List<Variable> runtimeVars = mergeRuntime(variableOverrides, scenario.variables());
        List<Variable> rowVars = datasetRow == null ? List.of() : List.copyOf(datasetRow);
        long started = System.nanoTime();
        ScenarioGraph.Plan plan = ScenarioGraph.plan(scenario);
        if (!plan.valid()) {
            return finish(listener, new ScenarioResult(scenario.id(), ScenarioResult.State.INVALID, plan.problem(),
                    List.of(), elapsed(started)));
        }
        listener.onStarted(plan.steps());
        sender.reset();
        Map<String, String> extracted = new LinkedHashMap<>();
        List<StepResult> results = new ArrayList<>();
        Set<String> executed = new LinkedHashSet<>();
        Map<String, Integer> edgeTraversals = new HashMap<>();
        Map<String, Integer> stepPasses = new HashMap<>();
        String stopReason = null;
        Set<String> stopReachable = Set.of();
        boolean cancelled = false;
        boolean safetyLimitHit = false;
        StepResult firstFailure = null;
        List<String> warnings = new ArrayList<>();
        int totalExecuted = 0;
        AuthConfig inherited = null;
        Step current = plan.root();
        while (current != null) {
            if (totalExecuted >= MAX_TOTAL_STEPS) {
                safetyLimitHit = true;
                break;
            }
            totalExecuted++;
            int pass = stepPasses.merge(current.id(), 1, Integer::sum);
            executed.add(current.id());
            listener.onStepStarted(current);
            if (current.isEnd()) {
                String endMessage = current.endMessage().isBlank() ? RunLog.label(current) : current.endMessage();
                StepResult.State endState = current.endOutcome() == Step.EndOutcome.PASS
                        ? StepResult.State.PASSED
                        : StepResult.State.FAILED;
                StepResult endResult = StepResult.of(current, endState, endMessage).withPass(pass);
                results.add(endResult);
                listener.onStepFinished(endResult);
                if (endState == StepResult.State.FAILED && firstFailure == null) {
                    firstFailure = endResult;
                }
                stopReason = endState == StepResult.State.FAILED ? AFTER_FAILURE : "ended by " + RunLog.label(current);
                stopReachable = plan.reachableAfter(current.id());
                break;
            }
            if (current.auth() != null) {
                inherited = current.auth();
            }
            StepResult raw = execute(project, environmentId, scenario, plan, runtimeVars, current, inherited,
                    extracted, rowVars, edgeTraversals, token).withPass(pass);
            Route route = selectRoute(project, environmentId, scenario, runtimeVars, current, raw, plan, extracted,
                    rowVars, edgeTraversals);
            List<String> missingExtractions = missingExtractionVars(raw);
            boolean extractionHandledByBranch = route.next() != null
                    && !route.recovered()
                    && !missingExtractions.isEmpty()
                    && onlyExtractionFailures(raw)
                    && hasConditionalBranches(plan.outgoingOf(current.id()))
                    && !branchUsesAnyVariable(project, plan, route.next(), missingExtractions);
            StepResult effectiveRaw = extractionHandledByBranch
                    ? new StepResult(raw.step(), StepResult.State.PASSED,
                            "Missing extraction(s) skipped for branch: " + String.join(", ", missingExtractions),
                            raw.millis(), raw.exchange(), raw.extractions(), raw.assertions()).withPass(pass)
                    : raw;
            boolean unmatchedBranch = route.decision() != null
                    && !route.decision().taken()
                    && !route.decision().reason().startsWith("loop limit reached");
            int responseStatus = responseStatusOf(effectiveRaw);
            boolean stopOnErrorResponse = unmatchedBranch
                    && responseStatus >= 400
                    && effectiveRaw.state() != StepResult.State.CANCELLED;
            if (stopOnErrorResponse && effectiveRaw.state() != StepResult.State.FAILED) {
                effectiveRaw = new StepResult(effectiveRaw.step(), StepResult.State.FAILED,
                        "No branch condition matched response " + responseStatus + " after step "
                                + RunLog.label(current),
                        effectiveRaw.millis(), effectiveRaw.exchange(), effectiveRaw.extractions(),
                        effectiveRaw.assertions()).withPass(pass);
            }
            boolean willStopOnFailure = effectiveRaw.state() == StepResult.State.FAILED
                    && !route.recovered()
                    && (stopOnErrorResponse || policyOf(scenario, current) == OnFailure.STOP);
            StepResult.BranchDecision decision = willStopOnFailure
                    && route.decision() != null
                    && route.decision().taken()
                    ? new StepResult.BranchDecision(current.id(), "", "", "", "",
                            !missingExtractions.isEmpty() && onlyExtractionFailures(raw)
                                    ? "missing required extraction: " + String.join(", ", missingExtractions)
                                    : "step failed")
                    : route.decision();
            StepResult result = decision == null ? effectiveRaw : effectiveRaw.withBranch(decision);
            results.add(result);
            listener.onStepFinished(result);
            if (extractionHandledByBranch) {
                warnings.add("Note: step " + RunLog.label(current) + " took branch to "
                        + route.decision().targetName() + " without missing extraction(s): "
                        + String.join(", ", missingExtractions));
            }
            if (decision != null) {
                listener.onBranchTaken(decision);
                if (route.recovered()) {
                    warnings.add("Note: step " + RunLog.label(current) + " failed and was handled by a branch to "
                            + decision.targetName());
                }
                if (!decision.taken()) {
                    if (decision.reason().startsWith("loop limit reached")) {
                        warnings.add("Note: step " + RunLog.label(current) + " stopped looping ("
                                + decision.reason() + ")");
                    } else if (!stopOnErrorResponse && !willStopOnFailure) {
                        warnings.add("Warning: no branch condition matched after step " + RunLog.label(current)
                                + ", the flow ended there");
                    }
                }
            }
            if (effectiveRaw.state() == StepResult.State.CANCELLED) {
                cancelled = true;
                stopReason = CANCELLED;
                stopReachable = plan.reachableAfter(current.id());
                break;
            }
            if (effectiveRaw.state() == StepResult.State.FAILED && !route.recovered()) {
                if (firstFailure == null) {
                    firstFailure = result;
                }
                if (willStopOnFailure) {
                    stopReason = AFTER_FAILURE;
                    stopReachable = plan.reachableAfter(current.id());
                    break;
                }
            }
            if (route.next() != null && route.delayMillis() > 0 && !pause(route.delayMillis(), token)) {
                cancelled = true;
                stopReason = CANCELLED;
                stopReachable = plan.reachableAfter(current.id());
                break;
            }
            current = route.next();
        }
        for (Step step : plan.steps()) {
            if (!executed.contains(step.id())) {
                String reason = stopReason != null && stopReachable.contains(step.id())
                        ? stopReason
                        : BRANCH_NOT_TAKEN;
                StepResult skipped = StepResult.of(step, StepResult.State.SKIPPED, reason);
                results.add(skipped);
                listener.onStepFinished(skipped);
            }
        }
        ScenarioResult.State state;
        String message;
        if (cancelled) {
            state = ScenarioResult.State.CANCELLED;
            message = CANCELLED;
        } else if (safetyLimitHit) {
            state = ScenarioResult.State.FAILED;
            message = "Loop safety limit reached (" + MAX_TOTAL_STEPS + " step executions)";
        } else if (firstFailure != null) {
            state = ScenarioResult.State.FAILED;
            message = describe(firstFailure);
        } else {
            state = ScenarioResult.State.PASSED;
            message = String.join("; ", warnings);
        }
        return finish(listener, new ScenarioResult(scenario.id(), state, message, results, elapsed(started)));
    }

    public DatasetResult runDataset(Project project, String environmentId, ScenarioItem scenario,
                                    CsvData.Table table, CancelToken token, DatasetListener listener) {
        return runDataset(project, environmentId, scenario, List.of(), table, scenario.dataset(), token, listener);
    }

    public DatasetResult runDataset(Project project, String environmentId, ScenarioItem scenario,
                                    List<Variable> variableOverrides, CsvData.Table table,
                                    DatasetConfig overrideConfig, CancelToken token, DatasetListener listener) {
        Objects.requireNonNull(project);
        Objects.requireNonNull(scenario);
        Objects.requireNonNull(token);
        Objects.requireNonNull(listener);
        long started = System.nanoTime();
        DatasetConfig config = overrideConfig != null ? overrideConfig : scenario.dataset();
        CsvData.Table selected = config == null ? table : CsvData.slice(table, config.startRow(), config.endRow());
        if (selected == null || selected.isEmpty()) {
            DatasetResult empty = new DatasetResult(scenario.id(), ScenarioResult.State.INVALID,
                    "Dataset has no rows to run", List.of(), elapsed(started));
            listener.onDatasetFinished(empty);
            return empty;
        }
        List<Map<String, String>> rows = selected.rows();
        int total = rows.size();
        listener.onDatasetStarted(total);
        List<DatasetResult.IterationResult> iterations = new ArrayList<>(total);
        boolean cancelled = false;
        boolean stopOnFailure = config != null && config.stopOnFailure();
        String firstFailureMessage = "";
        for (int i = 0; i < total; i++) {
            if (token.isCancelled()) {
                cancelled = true;
                break;
            }
            int startOffset = config != null && config.startRow() > 0 ? config.startRow() : 1;
            int rowNumber = startOffset + i;
            Map<String, String> rowData = rows.get(i);
            listener.onIterationStarted(rowNumber, total, rowData);
            ScenarioListener rowListener = listener.iterationListener(rowNumber, total, rowData);
            List<Variable> rowVars = CsvData.rowVariables(i, total, rowData);
            ScenarioResult result = run(project, environmentId, scenario, variableOverrides, rowVars, token,
                    rowListener == null ? ScenarioListener.NONE : rowListener);
            DatasetResult.IterationResult iteration = new DatasetResult.IterationResult(rowNumber, rowData, result);
            iterations.add(iteration);
            listener.onIterationFinished(iteration);
            if (result.state() == ScenarioResult.State.CANCELLED || token.isCancelled()) {
                cancelled = true;
                break;
            }
            if ((result.state() == ScenarioResult.State.FAILED || result.state() == ScenarioResult.State.INVALID)
                    && firstFailureMessage.isEmpty()) {
                firstFailureMessage = "Row " + rowNumber + ": " + result.message();
            }
            if ((result.state() == ScenarioResult.State.FAILED || result.state() == ScenarioResult.State.INVALID)
                    && stopOnFailure) {
                break;
            }
        }
        ScenarioResult.State finalState;
        String message;
        if (cancelled) {
            finalState = ScenarioResult.State.CANCELLED;
            message = CANCELLED;
        } else if (!firstFailureMessage.isEmpty()) {
            finalState = ScenarioResult.State.FAILED;
            long failedCount = iterations.stream()
                    .filter(it -> it.result().state() != ScenarioResult.State.PASSED).count();
            message = failedCount + "/" + iterations.size() + " rows failed (" + firstFailureMessage + ")";
        } else {
            finalState = ScenarioResult.State.PASSED;
            message = iterations.size() + "/" + iterations.size() + " rows passed";
        }
        DatasetResult datasetResult = new DatasetResult(scenario.id(), finalState, message, iterations,
                elapsed(started));
        listener.onDatasetFinished(datasetResult);
        return datasetResult;
    }

    private static Route selectRoute(Project project, String environmentId, ScenarioItem scenario,
                                     List<Variable> runtimeVars, Step current, StepResult stepResult,
                                     ScenarioGraph.Plan plan, Map<String, String> extracted,
                                     List<Variable> datasetRow, Map<String, Integer> edgeTraversals) {
        if (stepResult.state() == StepResult.State.CANCELLED) {
            return new Route(null, null, false, 0);
        }
        List<Edge> outgoing = plan.outgoingOf(current.id());
        if (outgoing.isEmpty()) {
            return new Route(null, null, false, 0);
        }
        VariableResolver resolver = VariableResolver.forItem(project, environmentId, current.requestId(),
                runtimeVars, literalLayer(extracted, datasetRow));
        int exhaustedMax = 0;
        if (stepResult.state() == StepResult.State.FAILED) {
            for (Edge edge : outgoing) {
                if (BranchEvaluator.usesStepOutcome(edge.condition())
                        && BranchEvaluator.evaluate(edge.condition(), stepResult, resolver).matched()) {
                    if (canTake(edge, plan, edgeTraversals)) {
                        Step next = plan.byId().get(edge.to());
                        return new Route(next, takeDecision(current, edge, next, "recovered failure",
                                plan, edgeTraversals), true, loopDelay(edge, plan));
                    }
                    exhaustedMax = Math.max(exhaustedMax, edge.maxIterations());
                }
            }
            boolean allowExtractionBranch = onlyExtractionFailures(stepResult) && hasConditionalBranches(outgoing);
            if (!allowExtractionBranch && policyOf(scenario, current) == OnFailure.STOP) {
                return new Route(null, null, false, 0);
            }
        }
        if (outgoing.size() == 1 && outgoing.get(0).condition().isUnconditional()) {
            Edge edge = outgoing.get(0);
            if (!canTake(edge, plan, edgeTraversals)) {
                return new Route(null, new StepResult.BranchDecision(current.id(), "", "", "", "",
                        "loop limit reached (" + edge.maxIterations() + "/" + edge.maxIterations() + ")"), false, 0);
            }
            Step next = plan.byId().get(edge.to());
            StepResult.BranchDecision info = edge.label().isBlank() && !plan.isLoopEdge(edge)
                    ? null
                    : takeDecision(current, edge, next, "matched", plan, edgeTraversals);
            return new Route(next, info, false, loopDelay(edge, plan));
        }
        for (Edge edge : outgoing) {
            EdgeCondition.MatchMode mode = edge.condition().mode();
            if (mode == EdgeCondition.MatchMode.ALL || mode == EdgeCondition.MatchMode.ANY) {
                BranchEvaluator.Evaluation evaluation = BranchEvaluator.evaluate(edge.condition(), stepResult, resolver);
                if (evaluation.matched()) {
                    if (canTake(edge, plan, edgeTraversals)) {
                        Step next = plan.byId().get(edge.to());
                        return new Route(next, takeDecision(current, edge, next, evaluation.reason(),
                                plan, edgeTraversals), false, loopDelay(edge, plan));
                    }
                    exhaustedMax = Math.max(exhaustedMax, edge.maxIterations());
                }
            }
        }
        for (Edge edge : outgoing) {
            if (edge.condition().isElse()) {
                if (canTake(edge, plan, edgeTraversals)) {
                    Step next = plan.byId().get(edge.to());
                    return new Route(next, takeDecision(current, edge, next, "else", plan, edgeTraversals),
                            false, loopDelay(edge, plan));
                }
                exhaustedMax = Math.max(exhaustedMax, edge.maxIterations());
            }
        }
        String reason = exhaustedMax > 0
                ? "loop limit reached (" + exhaustedMax + "/" + exhaustedMax + ")"
                : "no condition matched";
        return new Route(null, new StepResult.BranchDecision(current.id(), "", "", "", "", reason), false, 0);
    }

    private static boolean canTake(Edge edge, ScenarioGraph.Plan plan, Map<String, Integer> traversals) {
        if (!plan.isLoopEdge(edge)) {
            return true;
        }
        return traversals.getOrDefault(ScenarioGraph.edgeKey(edge), 0) < edge.maxIterations();
    }

    private static int loopDelay(Edge edge, ScenarioGraph.Plan plan) {
        return plan.isLoopEdge(edge) ? edge.delayMillis() : 0;
    }

    private static StepResult.BranchDecision takeDecision(Step from, Edge edge, Step next, String baseReason,
                                                           ScenarioGraph.Plan plan, Map<String, Integer> traversals) {
        String reason = baseReason == null ? "" : baseReason;
        if (plan.isLoopEdge(edge)) {
            int count = traversals.merge(ScenarioGraph.edgeKey(edge), 1, Integer::sum);
            String loopNote = "loop " + count + "/" + edge.maxIterations();
            reason = reason.isEmpty() ? loopNote : reason + " · " + loopNote;
        }
        return decision(from, edge, next, reason);
    }

    private static StepResult.BranchDecision decision(Step from, Edge edge, Step next, String reason) {
        return new StepResult.BranchDecision(from.id(), edge.id(), next.id(), RunLog.label(next),
                edge.displayLabel(), reason);
    }

    private StepResult execute(Project project, String environmentId, ScenarioItem scenario, ScenarioGraph.Plan plan,
                               List<Variable> runtimeVars, Step step, AuthConfig auth, Map<String, String> extracted,
                               List<Variable> datasetRow, Map<String, Integer> edgeTraversals, CancelToken token) {
        if (!pause(step.delayMillis(), token)) {
            return StepResult.of(step, StepResult.State.CANCELLED, CANCELLED);
        }
        long started = System.nanoTime();
        if (step.requestId().isBlank()) {
            return failed(step, "Step has no request", started);
        }
        PreparedRequest prepared;
        try {
            prepared = RequestPreparer.prepareStep(project, environmentId, step, auth,
                    runtimeVars, literalLayer(extracted, datasetRow), defaultSettings);
        } catch (RuntimeException error) {
            return failed(step, messageOf(error), started);
        }
        if (!prepared.unresolved().isEmpty()) {
            return failed(step, "Unresolved variables: " + String.join(", ", prepared.unresolved()), started);
        }
        String bodyIssue = validateBody(prepared.body());
        if (bodyIssue != null) {
            return failed(step, bodyIssue, started);
        }
        SendOutcome outcome;
        try {
            outcome = sender.send(prepared, token);
        } catch (RuntimeException error) {
            return failed(step, messageOf(error), started);
        }
        if (outcome instanceof SendOutcome.Cancelled) {
            return StepResult.of(step, StepResult.State.CANCELLED, CANCELLED);
        }
        if (outcome instanceof SendOutcome.Failed failure) {
            return failed(step, failure.message(), started);
        }
        return evaluate(project, environmentId, scenario, plan, runtimeVars, step, extracted, datasetRow,
                edgeTraversals, ((SendOutcome.Done) outcome).result().withPrepared(prepared), started);
    }

    private static StepResult evaluate(Project project, String environmentId, ScenarioItem scenario,
                                       ScenarioGraph.Plan plan, List<Variable> runtimeVars, Step step,
                                       Map<String, String> extracted, List<Variable> datasetRow,
                                       Map<String, Integer> edgeTraversals, ExchangeResult exchange, long started) {
        ResponseContext context = ResponseContext.of(exchange.response());
        List<Edge> outgoing = plan == null ? List.of() : plan.outgoingOf(step.id());
        if (hasConditionalBranches(outgoing) && !step.extractors().isEmpty()) {
            Set<String> referenced = referencedExtractedVars(step, outgoing);
            List<io.github.itech_mm.apiro.model.Extractor> preExtract = new ArrayList<>();
            List<io.github.itech_mm.apiro.model.Extractor> deferredExtract = new ArrayList<>();
            for (io.github.itech_mm.apiro.model.Extractor extractor : step.extractors()) {
                if (!extractor.variable().isBlank() && referenced.contains(extractor.variable())) {
                    preExtract.add(extractor);
                } else {
                    deferredExtract.add(extractor);
                }
            }
            if (preExtract.isEmpty()) {
                VariableResolver baseResolver = VariableResolver.forItem(project, environmentId, step.requestId(),
                        runtimeVars, literalLayer(extracted, datasetRow));
                List<Assertions.Result> assertions = Assertions.checkAll(step.assertions(), context,
                        baseResolver::resolve);
                List<String> assertionProblems = new ArrayList<>();
                for (Assertions.Result assertion : assertions) {
                    if (!assertion.passed()) {
                        assertionProblems.add(assertion.message());
                    }
                }
                StepResult.State tentativeState = assertionProblems.isEmpty()
                        ? StepResult.State.PASSED
                        : StepResult.State.FAILED;
                StepResult tentative = new StepResult(step, tentativeState, String.join("; ", assertionProblems),
                        elapsed(started), exchange, List.of(), assertions);
                Route peek = selectRoute(project, environmentId, scenario, runtimeVars, step, tentative,
                        plan, extracted, datasetRow, new HashMap<>(edgeTraversals));
                if (peek.next() == null || peek.next().isEnd()) {
                    return tentative;
                }
                List<io.github.itech_mm.apiro.model.Extractor> needed = filterNeededExtractors(project, plan,
                        peek.next(), deferredExtract);
                if (needed.isEmpty()) {
                    return tentative;
                }
                List<Extractors.Result> extractions = Extractors.extractAll(needed, context);
                applyExtractions(extractions, extracted);
                List<String> problems = new ArrayList<>();
                for (Extractors.Result extraction : extractions) {
                    if (!extraction.success()) {
                        problems.add("Extract " + extraction.extractor().variable() + ": " + extraction.error());
                    }
                }
                problems.addAll(assertionProblems);
                StepResult.State state = problems.isEmpty() ? StepResult.State.PASSED : StepResult.State.FAILED;
                return new StepResult(step, state, String.join("; ", problems), elapsed(started), exchange,
                        extractions, assertions);
            } else {
                Map<String, String> candidate = new LinkedHashMap<>(extracted);
                List<Extractors.Result> preExtractions = Extractors.extractAll(preExtract, context);
                applyExtractions(preExtractions, candidate);
                VariableResolver resolver = VariableResolver.forItem(project, environmentId, step.requestId(),
                        runtimeVars, literalLayer(candidate, datasetRow));
                List<Assertions.Result> assertions = Assertions.checkAll(step.assertions(), context, resolver::resolve);
                List<String> assertionProblems = new ArrayList<>();
                for (Assertions.Result assertion : assertions) {
                    if (!assertion.passed()) {
                        assertionProblems.add(assertion.message());
                    }
                }
                List<String> problems = new ArrayList<>();
                for (Extractors.Result extraction : preExtractions) {
                    if (!extraction.success()) {
                        problems.add("Extract " + extraction.extractor().variable() + ": " + extraction.error());
                    }
                }
                problems.addAll(assertionProblems);
                StepResult.State tentativeState = problems.isEmpty()
                        ? StepResult.State.PASSED
                        : StepResult.State.FAILED;
                StepResult tentative = new StepResult(step, tentativeState, String.join("; ", problems),
                        elapsed(started), exchange, preExtractions, assertions);
                Route peek = selectRoute(project, environmentId, scenario, runtimeVars, step, tentative,
                        plan, candidate, datasetRow, new HashMap<>(edgeTraversals));
                if (peek.next() == null || peek.next().isEnd()) {
                    StepResult.State groundedState = assertionProblems.isEmpty()
                            ? StepResult.State.PASSED
                            : StepResult.State.FAILED;
                    return new StepResult(step, groundedState, String.join("; ", assertionProblems), elapsed(started),
                            exchange, List.of(), assertions);
                }
                List<io.github.itech_mm.apiro.model.Extractor> needed = filterNeededExtractors(project, plan,
                        peek.next(), deferredExtract);
                List<Extractors.Result> allExtractions = new ArrayList<>(preExtractions);
                if (!needed.isEmpty()) {
                    List<Extractors.Result> extraExtractions = Extractors.extractAll(needed, context);
                    applyExtractions(extraExtractions, candidate);
                    allExtractions.addAll(extraExtractions);
                    for (Extractors.Result extraction : extraExtractions) {
                        if (!extraction.success()) {
                            problems.add("Extract " + extraction.extractor().variable() + ": " + extraction.error());
                        }
                    }
                }
                extracted.clear();
                extracted.putAll(candidate);
                StepResult.State state = problems.isEmpty() ? StepResult.State.PASSED : StepResult.State.FAILED;
                return new StepResult(step, state, String.join("; ", problems), elapsed(started), exchange,
                        allExtractions, assertions);
            }
        }
        List<Extractors.Result> extractions = Extractors.extractAll(step.extractors(), context);
        applyExtractions(extractions, extracted);
        VariableResolver resolver = VariableResolver.forItem(project, environmentId, step.requestId(),
                runtimeVars, literalLayer(extracted, datasetRow));
        List<Assertions.Result> assertions = Assertions.checkAll(step.assertions(), context, resolver::resolve);
        List<String> problems = new ArrayList<>();
        for (Extractors.Result extraction : extractions) {
            if (!extraction.success()) {
                problems.add("Extract " + extraction.extractor().variable() + ": " + extraction.error());
            }
        }
        for (Assertions.Result assertion : assertions) {
            if (!assertion.passed()) {
                problems.add(assertion.message());
            }
        }
        StepResult.State state = problems.isEmpty() ? StepResult.State.PASSED : StepResult.State.FAILED;
        return new StepResult(step, state, String.join("; ", problems), elapsed(started), exchange, extractions,
                assertions);
    }

    private static void applyExtractions(List<Extractors.Result> extractions, Map<String, String> target) {
        for (Extractors.Result extraction : extractions) {
            String name = extraction.extractor().variable();
            if (name.isEmpty()) {
                continue;
            }
            if (extraction.success()) {
                target.put(name, extraction.value());
            } else {
                target.remove(name);
            }
        }
    }

    private static List<io.github.itech_mm.apiro.model.Extractor> filterNeededExtractors(
            Project project, ScenarioGraph.Plan plan, Step branchStart,
            List<io.github.itech_mm.apiro.model.Extractor> extractors) {
        List<io.github.itech_mm.apiro.model.Extractor> needed = new ArrayList<>();
        for (io.github.itech_mm.apiro.model.Extractor extractor : extractors) {
            String name = extractor.variable();
            if (name.isBlank() || branchUsesVariable(project, plan, branchStart, name)) {
                needed.add(extractor);
            }
        }
        return needed;
    }

    private static boolean branchUsesAnyVariable(Project project, ScenarioGraph.Plan plan, Step start,
                                                 List<String> names) {
        if (start == null || names == null || names.isEmpty()) {
            return false;
        }
        for (String name : names) {
            if (branchUsesVariable(project, plan, start, name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean branchUsesVariable(Project project, ScenarioGraph.Plan plan, Step start, String name) {
        if (start == null || start.isEnd() || name == null || name.isBlank()) {
            return false;
        }
        List<String> single = List.of(name);
        Set<String> singleSet = Set.of(name);
        Set<String> visited = new LinkedHashSet<>();
        ArrayDeque<Step> queue = new ArrayDeque<>();
        visited.add(start.id());
        queue.add(start);
        while (!queue.isEmpty()) {
            Step node = queue.poll();
            if (usesAnyVariable(project, node, single)) {
                return true;
            }
            if (extractsVariable(node, name)) {
                continue;
            }
            if (plan == null) {
                continue;
            }
            for (Edge edge : plan.outgoingOf(node.id())) {
                if (edgeReferencesAny(edge, singleSet)) {
                    return true;
                }
                Step next = plan.byId().get(edge.to());
                if (next != null && !next.isEnd() && visited.add(next.id())) {
                    queue.add(next);
                }
            }
        }
        return false;
    }

    private static boolean extractsVariable(Step step, String name) {
        for (io.github.itech_mm.apiro.model.Extractor extractor : step.extractors()) {
            if (name.equals(extractor.variable())) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> referencedExtractedVars(Step step, List<Edge> outgoing) {
        Set<String> names = new LinkedHashSet<>();
        for (io.github.itech_mm.apiro.model.Extractor extractor : step.extractors()) {
            if (!extractor.variable().isBlank()) {
                names.add(extractor.variable());
            }
        }
        if (names.isEmpty()) {
            return Set.of();
        }
        Set<String> referenced = new LinkedHashSet<>();
        for (io.github.itech_mm.apiro.model.Assertion assertion : step.assertions()) {
            collectMentioned(assertion.expression(), names, referenced);
            collectMentioned(assertion.expected(), names, referenced);
        }
        for (Edge edge : outgoing) {
            for (io.github.itech_mm.apiro.model.BranchRule rule : edge.condition().rules()) {
                if (rule.source() == io.github.itech_mm.apiro.model.BranchRule.Source.VARIABLE
                        && names.contains(rule.expression().trim())) {
                    referenced.add(rule.expression().trim());
                }
                collectMentioned(rule.expression(), names, referenced);
                collectMentioned(rule.expected(), names, referenced);
            }
        }
        return referenced;
    }

    private static boolean edgeReferencesAny(Edge edge, Set<String> names) {
        for (io.github.itech_mm.apiro.model.BranchRule rule : edge.condition().rules()) {
            if (rule.source() == io.github.itech_mm.apiro.model.BranchRule.Source.VARIABLE
                    && names.contains(rule.expression().trim())) {
                return true;
            }
            if (mentionsAny(rule.expression(), names) || mentionsAny(rule.expected(), names)) {
                return true;
            }
        }
        return false;
    }

    private static void collectMentioned(String text, Set<String> names, Set<String> target) {
        if (text == null || text.isEmpty() || !text.contains("${")) {
            return;
        }
        for (String name : names) {
            if (text.contains("${" + name + "}")) {
                target.add(name);
            }
        }
    }

    private static boolean mentionsAny(String text, Set<String> names) {
        if (text == null || text.isEmpty() || !text.contains("${")) {
            return false;
        }
        for (String name : names) {
            if (text.contains("${" + name + "}")) {
                return true;
            }
        }
        return false;
    }

    private static List<Variable> mergeRuntime(List<Variable> overrides, List<Variable> scenarioVars) {
        List<Variable> merged = new ArrayList<>();
        if (overrides != null && !overrides.isEmpty()) {
            merged.addAll(overrides);
        }
        if (scenarioVars != null && !scenarioVars.isEmpty()) {
            merged.addAll(scenarioVars);
        }
        return merged;
    }

    private static List<Variable> literalLayer(Map<String, String> extracted, List<Variable> datasetRow) {
        List<Variable> layer = new ArrayList<>();
        extracted.forEach((name, value) -> layer.add(Variable.of(name, value)));
        if (datasetRow != null && !datasetRow.isEmpty()) {
            layer.addAll(datasetRow);
        }
        return layer;
    }

    private boolean pause(long millis, CancelToken token) {
        long remaining = millis;
        while (remaining > 0) {
            if (token.isCancelled()) {
                return false;
            }
            long slice = Math.min(remaining, SLICE_MILLIS);
            try {
                sleeper.sleep(slice);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
            remaining -= slice;
        }
        return !token.isCancelled();
    }

    private static OnFailure policyOf(ScenarioItem scenario, Step step) {
        return step.onFailure() == null ? scenario.onFailure() : step.onFailure();
    }

    private static StepResult failed(Step step, String message, long started) {
        return new StepResult(step, StepResult.State.FAILED, message, elapsed(started), null, null, null);
    }

    private static String describe(StepResult failure) {
        String name = failure.step().name().isBlank() ? failure.step().id() : failure.step().name();
        return "Step \"" + name + "\" failed: " + failure.message();
    }

    private static ScenarioResult finish(ScenarioListener listener, ScenarioResult result) {
        listener.onFinished(result);
        return result;
    }

    private static long elapsed(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000L);
    }

    private static int responseStatusOf(StepResult result) {
        if (result == null || result.exchange() == null || result.exchange().response() == null) {
            return 0;
        }
        return result.exchange().response().status();
    }

    private static boolean onlyExtractionFailures(StepResult result) {
        if (result == null || result.state() != StepResult.State.FAILED || result.exchange() == null) {
            return false;
        }
        if (result.extractions().isEmpty()) {
            return false;
        }
        boolean hasFailedExtraction = result.extractions().stream().anyMatch(extraction -> !extraction.success());
        boolean allAssertionsPassed = result.assertions().stream().allMatch(Assertions.Result::passed);
        return hasFailedExtraction && allAssertionsPassed;
    }

    private static boolean hasConditionalBranches(List<Edge> outgoing) {
        for (Edge edge : outgoing) {
            EdgeCondition.MatchMode mode = edge.condition().mode();
            if (mode == EdgeCondition.MatchMode.ALL
                    || mode == EdgeCondition.MatchMode.ANY
                    || mode == EdgeCondition.MatchMode.ELSE) {
                return true;
            }
        }
        return false;
    }

    private static List<String> missingExtractionVars(StepResult result) {
        List<String> missing = new ArrayList<>();
        if (result == null) {
            return missing;
        }
        for (Extractors.Result extraction : result.extractions()) {
            if (!extraction.success() && !extraction.extractor().variable().isBlank()) {
                missing.add(extraction.extractor().variable());
            }
        }
        return missing;
    }

    private static boolean usesAnyVariable(Project project, Step step, List<String> names) {
        if (step == null || names == null || names.isEmpty()) {
            return false;
        }
        List<String> texts = new ArrayList<>();
        texts.add(step.urlOverride());
        addKeyValues(texts, step.headers());
        addKeyValues(texts, step.query());
        if (step.bodyOverride() != null) {
            texts.add(step.bodyOverride().text());
            for (FieldOverride field : step.bodyOverride().fields()) {
                if (field.enabled()) {
                    texts.add(field.value());
                }
            }
        }
        addAuthTexts(texts, step.auth());
        for (io.github.itech_mm.apiro.model.Assertion assertion : step.assertions()) {
            texts.add(assertion.expected());
        }
        project.findItem(step.requestId())
                .filter(RequestItem.class::isInstance)
                .map(RequestItem.class::cast)
                .ifPresent(request -> {
                    texts.add(request.url());
                    addKeyValues(texts, request.headers());
                    addKeyValues(texts, request.query());
                    addAuthTexts(texts, request.auth());
                    texts.add(request.body().text());
                    texts.add(request.body().filePath());
                    addKeyValues(texts, request.body().form());
                    for (FormPart part : request.body().parts()) {
                        if (part.enabled()) {
                            texts.add(part.name());
                            texts.add(part.value());
                            texts.add(part.filePath());
                        }
                    }
                });
        for (String name : names) {
            String token = "${" + name + "}";
            for (String text : texts) {
                if (text != null && text.contains(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addKeyValues(List<String> target, List<KeyValue> entries) {
        if (entries == null) {
            return;
        }
        for (KeyValue entry : entries) {
            if (entry.enabled()) {
                target.add(entry.key());
                target.add(entry.value());
            }
        }
    }

    private static void addAuthTexts(List<String> target, AuthConfig auth) {
        if (auth == null) {
            return;
        }
        target.add(auth.username());
        target.add(auth.password());
        target.add(auth.token());
        target.add(auth.keyName());
        target.add(auth.keyValue());
    }

    private static String validateBody(RequestBody body) {
        if (body == null || body.text().isBlank()) {
            return null;
        }
        String language = switch (body.type()) {
            case JSON -> "json";
            case XML -> "xml";
            default -> null;
        };
        if (language == null) {
            return null;
        }
        List<BodyValidator.Issue> issues = BodyValidator.validate(language, body.text());
        return issues.isEmpty() ? null : BodyValidator.formatIssue(language, body.text(), issues.get(0));
    }

    private static String messageOf(Throwable error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName()
                : error.getMessage();
    }
}
