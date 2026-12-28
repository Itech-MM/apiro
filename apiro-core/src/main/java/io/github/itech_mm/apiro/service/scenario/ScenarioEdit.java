package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.Inheritance;
import java.util.Optional;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class ScenarioEdit {

    public record RequestRef(String id, String label, HttpMethod method) {
    }

    private static final Pattern SENSITIVE = Pattern.compile("token|secret|password|passwd|key|auth|cookie|session",
            Pattern.CASE_INSENSITIVE);

    private ScenarioEdit() {
    }

    public static ScenarioItem withAppended(ScenarioItem scenario, String requestId, String name) {
        return withInserted(scenario, requestId, name, scenario.steps().size());
    }

    public static ScenarioItem withAppended(ScenarioItem scenario, Project project, String requestId, String name) {
        return withInserted(scenario, project, requestId, name, scenario.steps().size());
    }

    public static ScenarioItem withInserted(ScenarioItem scenario, String requestId, String name, int index) {
        List<Step> steps = new ArrayList<>(scenario.steps());
        steps.add(Math.max(0, Math.min(index, steps.size())), Step.of(requestId, name));
        return rebuilt(scenario, steps);
    }

    public static ScenarioItem withEndStep(ScenarioItem scenario, String name, Step.EndOutcome outcome,
                                           String message, double x, double y) {
        ScenarioItem base = withMaterializedEdges(scenario);
        List<Step> steps = new ArrayList<>(base.steps());
        steps.add(Step.end(null, name, outcome, message, x, y));
        return new ScenarioItem(base.id(), base.name(), base.variables(), steps, base.edges(),
                base.onFailure(), base.dataset());
    }

    public static ScenarioItem withEndOnFailureBranch(ScenarioItem scenario, String fromStepId) {
        return withEndBranch(scenario, fromStepId, Step.EndOutcome.FAIL);
    }

    public static ScenarioItem withEndBranch(ScenarioItem scenario, String fromStepId, Step.EndOutcome outcome) {
        ScenarioItem base = withMaterializedEdges(scenario);
        Step source = null;
        for (Step candidate : base.steps()) {
            if (candidate.id().equals(fromStepId)) {
                source = candidate;
                break;
            }
        }
        if (source == null || source.isEnd()) {
            return scenario;
        }
        Step.EndOutcome resolved = outcome == null ? Step.EndOutcome.FAIL : outcome;
        String label = RunLog.label(source);
        boolean hasElse = base.edges().stream()
                .anyMatch(edge -> edge.from().equals(fromStepId) && edge.condition().isElse());
        boolean useStepOutcome = resolved == Step.EndOutcome.FAIL && !source.assertions().isEmpty();
        EdgeCondition condition = !useStepOutcome && !hasElse
                ? EdgeCondition.ELSE
                : EdgeCondition.all(resolved == Step.EndOutcome.PASS
                        ? BranchRule.stepPassed()
                        : BranchRule.stepFailed());
        String edgeLabel = condition.isElse()
                ? "else"
                : resolved == Step.EndOutcome.PASS ? "On pass" : "On fail";
        String endLabel = resolved == Step.EndOutcome.PASS
                ? "Ground: " + label
                : "Ground: " + label + " failed";
        String endMessage = resolved == Step.EndOutcome.PASS
                ? label + " ended cleanly"
                : label + " failed";
        double endX = source.hasManualPosition() ? source.x() + 260 : 0;
        double endY = source.hasManualPosition() ? source.y() + 140 : 0;
        Step endStep = Step.end(null, endLabel, resolved, endMessage, endX, endY);
        List<Step> steps = new ArrayList<>(base.steps());
        steps.add(endStep);
        ScenarioItem withNode = new ScenarioItem(base.id(), base.name(), base.variables(), steps, base.edges(),
                base.onFailure(), base.dataset());
        Edge edge = Edge.of(source.id(), endStep.id(), condition, edgeLabel);
        ScenarioItem withEdge = withEdge(withNode, edge);
        return condition.isElse() ? withEdge : withMovedEdge(withEdge, source.id(), edge.id(), 0);
    }

    public static ScenarioItem withoutGroundOf(ScenarioItem scenario, String fromStepId) {
        if (scenario == null || fromStepId == null || fromStepId.isBlank()) {
            return scenario;
        }
        Map<String, Step> byId = new HashMap<>();
        for (Step step : scenario.steps()) {
            byId.put(step.id(), step);
        }
        Set<String> removedEdgeIds = new HashSet<>();
        Set<String> candidateEndIds = new HashSet<>();
        for (Edge edge : scenario.edges()) {
            Step target = byId.get(edge.to());
            if (edge.from().equals(fromStepId) && target != null && target.isEnd()) {
                removedEdgeIds.add(edge.id());
                candidateEndIds.add(target.id());
            }
        }
        if (removedEdgeIds.isEmpty()) {
            return scenario;
        }
        List<Edge> remainingEdges = new ArrayList<>();
        Set<String> stillTargeted = new HashSet<>();
        for (Edge edge : scenario.edges()) {
            if (!removedEdgeIds.contains(edge.id())) {
                remainingEdges.add(edge);
                stillTargeted.add(edge.to());
            }
        }
        List<Step> remainingSteps = new ArrayList<>();
        for (Step step : scenario.steps()) {
            if (candidateEndIds.contains(step.id()) && !stillTargeted.contains(step.id())) {
                continue;
            }
            remainingSteps.add(step);
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), remainingSteps, remainingEdges,
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withEndOutcome(ScenarioItem scenario, String stepId, Step.EndOutcome outcome) {
        if (scenario == null || stepId == null || outcome == null) {
            return scenario;
        }
        int index = indexOf(scenario.steps(), stepId);
        if (index < 0) {
            return scenario;
        }
        Step current = scenario.steps().get(index);
        if (!current.isEnd() || current.endOutcome() == outcome) {
            return scenario;
        }
        return withStep(scenario, current.withEnd(current.name(), outcome, current.endMessage()));
    }

    public static ScenarioItem withEndMessage(ScenarioItem scenario, String stepId, String message) {
        if (scenario == null || stepId == null) {
            return scenario;
        }
        int index = indexOf(scenario.steps(), stepId);
        if (index < 0) {
            return scenario;
        }
        Step current = scenario.steps().get(index);
        if (!current.isEnd()) {
            return scenario;
        }
        String normalized = message == null ? "" : message;
        if (current.endMessage().equals(normalized)) {
            return scenario;
        }
        return withStep(scenario, current.withEnd(current.name(), current.endOutcome(), normalized));
    }

    public static ScenarioItem withElseEdge(ScenarioItem scenario, String fromStepId, String toStepId) {
        if (scenario == null || fromStepId == null || toStepId == null || fromStepId.equals(toStepId)) {
            return scenario;
        }
        ScenarioItem base = withMaterializedEdges(scenario);
        boolean hasElse = base.edges().stream()
                .anyMatch(edge -> edge.from().equals(fromStepId) && edge.condition().isElse());
        if (hasElse) {
            return base;
        }
        return withEdge(base, Edge.of(fromStepId, toStepId, EdgeCondition.ELSE, "else"));
    }

    public static ScenarioItem withInserted(ScenarioItem scenario, Project project, String requestId, String name,
                                            int index) {
        List<Step> steps = new ArrayList<>(scenario.steps());
        steps.add(Math.max(0, Math.min(index, steps.size())), snapshotStep(project, requestId, name));
        return rebuilt(scenario, steps);
    }

    public static Step snapshotStep(Project project, String requestId, String name) {
        if (project == null || requestId == null || requestId.isBlank()) {
            return Step.of(requestId, name);
        }
        Optional<RequestItem> found = project.findItem(requestId)
                .filter(RequestItem.class::isInstance)
                .map(RequestItem.class::cast);
        if (found.isEmpty()) {
            return Step.of(requestId, name);
        }
        RequestItem request = found.get();
        Optional<Inheritance.Effective> effective = Inheritance.forItem(project, requestId);
        List<KeyValue> headers = new ArrayList<>();
        for (KeyValue entry : effective.map(Inheritance.Effective::headers).orElse(request.headers())) {
            headers.add(new KeyValue(entry.key(), entry.value(), entry.enabled()));
        }
        List<KeyValue> query = new ArrayList<>();
        for (KeyValue entry : request.query()) {
            query.add(new KeyValue(entry.key(), entry.value(), entry.enabled()));
        }
        String urlOverride = request.url() == null ? "" : request.url();
        RequestBody body = request.body();
        BodyOverride bodyOverride = body != null && body.type().isText() && !body.text().isBlank()
                ? BodyOverride.replace(body.text())
                : null;
        return new Step(null, requestId, name, null, null, headers, query, urlOverride, 0, null, 0, 0,
                bodyOverride, null);
    }

    public static ScenarioItem withoutStep(ScenarioItem scenario, String stepId) {
        List<Step> steps = new ArrayList<>(scenario.steps());
        if (!steps.removeIf(step -> step.id().equals(stepId))) {
            return scenario;
        }
        return rebuilt(scenario, steps);
    }

    public static ScenarioItem withMovedStep(ScenarioItem scenario, String stepId, int targetIndex) {
        List<Step> steps = new ArrayList<>(scenario.steps());
        int from = indexOf(steps, stepId);
        if (from < 0) {
            return scenario;
        }
        int to = Math.max(0, Math.min(targetIndex, steps.size() - 1));
        if (from == to) {
            return scenario;
        }
        steps.add(to, steps.remove(from));
        return rebuilt(scenario, steps);
    }

    public static ScenarioItem withStepPosition(ScenarioItem scenario, String stepId, double x, double y) {
        List<Step> steps = scenario.steps();
        int index = indexOf(steps, stepId);
        if (index < 0) {
            return scenario;
        }
        double safeY = x == 0 && y == 0 ? 0.01 : y;
        return withStep(scenario, steps.get(index).withPosition(x, safeY));
    }

    public static ScenarioItem withoutStepPositions(ScenarioItem scenario) {
        List<Step> steps = new ArrayList<>(scenario.steps().size());
        boolean changed = false;
        for (Step step : scenario.steps()) {
            if (step.hasManualPosition()) {
                steps.add(step.withPosition(0, 0));
                changed = true;
            } else {
                steps.add(step);
            }
        }
        if (!changed) {
            return scenario;
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), steps, scenario.edges(),
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withStep(ScenarioItem scenario, Step updated) {
        List<Step> steps = new ArrayList<>(scenario.steps());
        int index = indexOf(steps, updated.id());
        if (index < 0 || steps.get(index).equals(updated)) {
            return scenario;
        }
        steps.set(index, updated);
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), steps, scenario.edges(),
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withMaterializedEdges(ScenarioItem scenario) {
        if (!scenario.edges().isEmpty() || scenario.steps().size() < 2) {
            return scenario;
        }
        List<Edge> edges = new ArrayList<>();
        for (int i = 1; i < scenario.steps().size(); i++) {
            edges.add(Edge.of(scenario.steps().get(i - 1).id(), scenario.steps().get(i).id()));
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withEdge(ScenarioItem scenario, Edge edge) {
        Edge normalized = edge.id().isBlank()
                ? new Edge(UUID.randomUUID().toString(), edge.from(), edge.to(), edge.condition(), edge.label(),
                        edge.maxIterations(), edge.delayMillis())
                : edge;
        List<Edge> edges = new ArrayList<>(scenario.edges());
        for (int i = 0; i < edges.size(); i++) {
            if (edges.get(i).id().equals(normalized.id())) {
                if (edges.get(i).equals(normalized)) {
                    return scenario;
                }
                edges.set(i, normalized);
                return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                        scenario.onFailure(), scenario.dataset());
            }
        }
        edges.add(normalized);
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withoutEdge(ScenarioItem scenario, String edgeId) {
        if (edgeId == null || edgeId.isBlank()) {
            return scenario;
        }
        List<Edge> edges = new ArrayList<>(scenario.edges());
        if (!edges.removeIf(edge -> edge.id().equals(edgeId))) {
            return scenario;
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withMovedEdge(ScenarioItem scenario, String fromStepId, String edgeId,
                                             int targetRelativeIndex) {
        List<Edge> all = new ArrayList<>(scenario.edges());
        List<Integer> positions = new ArrayList<>();
        List<Edge> outgoing = new ArrayList<>();
        int fromIndex = -1;
        for (int i = 0; i < all.size(); i++) {
            Edge edge = all.get(i);
            if (edge.from().equals(fromStepId)) {
                if (edge.id().equals(edgeId)) {
                    fromIndex = outgoing.size();
                }
                positions.add(i);
                outgoing.add(edge);
            }
        }
        if (fromIndex < 0) {
            return scenario;
        }
        int toIndex = Math.max(0, Math.min(targetRelativeIndex, outgoing.size() - 1));
        if (fromIndex == toIndex) {
            return scenario;
        }
        outgoing.add(toIndex, outgoing.remove(fromIndex));
        for (int i = 0; i < positions.size(); i++) {
            all.set(positions.get(i), outgoing.get(i));
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), all,
                scenario.onFailure(), scenario.dataset());
    }

    public static ScenarioItem withContent(ScenarioItem scenario, ScenarioItem snapshot) {
        return new ScenarioItem(scenario.id(), scenario.name(), snapshot.variables(), snapshot.steps(),
                snapshot.edges(), snapshot.onFailure(), snapshot.dataset());
    }

    public static boolean sameContent(ScenarioItem first, ScenarioItem second) {
        return first.variables().equals(second.variables()) && first.steps().equals(second.steps())
                && first.edges().equals(second.edges()) && first.onFailure() == second.onFailure()
                && Objects.equals(first.dataset(), second.dataset());
    }

    public static ScenarioItem withOnFailure(ScenarioItem scenario, OnFailure policy) {
        if (scenario.onFailure() == policy) {
            return scenario;
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(),
                scenario.edges(), policy, scenario.dataset());
    }

    public static ScenarioItem withVariables(ScenarioItem scenario, List<Variable> variables) {
        ScenarioItem next = new ScenarioItem(scenario.id(), scenario.name(), variables, scenario.steps(),
                scenario.edges(), scenario.onFailure(), scenario.dataset());
        return next.equals(scenario) ? scenario : next;
    }

    public static ScenarioItem withDataset(ScenarioItem scenario, DatasetConfig dataset) {
        DatasetConfig normalized = dataset == null || !dataset.isConfigured() ? null : dataset;
        if (Objects.equals(scenario.dataset(), normalized)) {
            return scenario;
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), scenario.steps(),
                scenario.edges(), scenario.onFailure(), normalized);
    }

    public static List<RequestRef> requests(Project project) {
        List<RequestRef> found = new ArrayList<>();
        collect(project.items(), "", found);
        return found;
    }

    public static String maskedValue(String variable, String value) {
        if (value == null) {
            return "";
        }
        if (SENSITIVE.matcher(variable == null ? "" : variable.toLowerCase(Locale.ROOT)).find()) {
            return "••••";
        }
        return value.length() > 80 ? value.substring(0, 80) + "…" : value;
    }

    private static void collect(List<ProjectItem> items, String prefix, List<RequestRef> out) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                out.add(new RequestRef(request.id(), prefix + request.name(), request.method()));
            } else if (item instanceof Folder folder) {
                collect(folder.items(), prefix + folder.name() + " / ", out);
            }
        }
    }

    private static ScenarioItem rebuilt(ScenarioItem scenario, List<Step> steps) {
        List<Edge> edges = new ArrayList<>();
        if (!scenario.edges().isEmpty()) {
            if (isSimpleLinearEdges(scenario)) {
                for (int i = 1; i < steps.size(); i++) {
                    edges.add(new Edge(steps.get(i - 1).id(), steps.get(i).id()));
                }
            } else {
                Set<String> validIds = new HashSet<>();
                for (Step step : steps) {
                    validIds.add(step.id());
                }
                for (Edge edge : scenario.edges()) {
                    if (validIds.contains(edge.from()) && validIds.contains(edge.to())) {
                        edges.add(edge);
                    }
                }
            }
        }
        return new ScenarioItem(scenario.id(), scenario.name(), scenario.variables(), steps, edges,
                scenario.onFailure(), scenario.dataset());
    }

    private static boolean isSimpleLinearEdges(ScenarioItem scenario) {
        Map<String, Integer> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        for (Edge edge : scenario.edges()) {
            if (edge.isConditional() || !edge.label().isBlank() || !edge.id().isBlank() || edge.isLoopConfigured()) {
                return false;
            }
            if (outgoing.merge(edge.from(), 1, Integer::sum) > 1) {
                return false;
            }
            if (incoming.merge(edge.to(), 1, Integer::sum) > 1) {
                return false;
            }
        }
        return true;
    }

    private static int indexOf(List<Step> steps, String stepId) {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).id().equals(stepId)) {
                return i;
            }
        }
        return -1;
    }
}
