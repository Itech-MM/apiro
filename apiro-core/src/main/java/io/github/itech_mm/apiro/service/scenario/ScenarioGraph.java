package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ScenarioGraph {

    public record Plan(List<Step> steps, Map<String, Step> byId, Map<String, List<Edge>> outgoing,
                       Map<String, List<Edge>> incoming, Map<String, Set<String>> ancestors, String problem,
                       Set<String> loopEdges) {

        public Plan(List<Step> steps, Map<String, Step> byId, Map<String, List<Edge>> outgoing,
                    Map<String, List<Edge>> incoming, Map<String, Set<String>> ancestors, String problem) {
            this(steps, byId, outgoing, incoming, ancestors, problem, Set.of());
        }

        public Plan {
            steps = steps == null ? List.of() : List.copyOf(steps);
            byId = byId == null ? Map.of() : Map.copyOf(byId);
            outgoing = outgoing == null ? Map.of() : copyEdgeMap(outgoing);
            incoming = incoming == null ? Map.of() : copyEdgeMap(incoming);
            ancestors = ancestors == null ? Map.of() : copySetMap(ancestors);
            problem = problem == null ? "" : problem;
            loopEdges = loopEdges == null ? Set.of() : Set.copyOf(loopEdges);
        }

        public boolean valid() {
            return problem.isEmpty();
        }

        public Step root() {
            return steps.isEmpty() ? null : steps.get(0);
        }

        public List<Edge> outgoingOf(String stepId) {
            return outgoing.getOrDefault(stepId, List.of());
        }

        public List<Edge> incomingOf(String stepId) {
            return incoming.getOrDefault(stepId, List.of());
        }

        public Set<String> ancestorsOf(String stepId) {
            return ancestors.getOrDefault(stepId, Set.of());
        }

        public boolean isLoopEdge(Edge edge) {
            return edge != null && loopEdges.contains(edgeKey(edge));
        }

        public boolean isLoopEdge(String edgeId) {
            return edgeId != null && !edgeId.isBlank() && loopEdges.contains(edgeId);
        }

        public boolean hasLoops() {
            return !loopEdges.isEmpty();
        }

        public Set<String> reachableAfter(String stepId) {
            Set<String> visited = new LinkedHashSet<>();
            ArrayDeque<String> queue = new ArrayDeque<>();
            for (Edge edge : outgoingOf(stepId)) {
                if (!isLoopEdge(edge) && visited.add(edge.to())) {
                    queue.add(edge.to());
                }
            }
            while (!queue.isEmpty()) {
                String current = queue.poll();
                for (Edge edge : outgoingOf(current)) {
                    if (!isLoopEdge(edge) && visited.add(edge.to())) {
                        queue.add(edge.to());
                    }
                }
            }
            return visited;
        }

        public boolean isBranched() {
            if (!loopEdges.isEmpty()) {
                return true;
            }
            for (List<Edge> list : outgoing.values()) {
                if (list.size() > 1) {
                    return true;
                }
                for (Edge edge : list) {
                    if (edge.isConditional() || !edge.label().isBlank() || edge.isLoopConfigured()) {
                        return true;
                    }
                }
            }
            for (List<Edge> list : incoming.values()) {
                if (list.size() > 1) {
                    return true;
                }
            }
            return false;
        }

        private static Map<String, List<Edge>> copyEdgeMap(Map<String, List<Edge>> source) {
            Map<String, List<Edge>> copy = new LinkedHashMap<>();
            source.forEach((key, value) -> copy.put(key, List.copyOf(value)));
            return Collections.unmodifiableMap(copy);
        }

        private static Map<String, Set<String>> copySetMap(Map<String, Set<String>> source) {
            Map<String, Set<String>> copy = new LinkedHashMap<>();
            source.forEach((key, value) -> copy.put(key, Collections.unmodifiableSet(new LinkedHashSet<>(value))));
            return Collections.unmodifiableMap(copy);
        }
    }

    private ScenarioGraph() {
    }

    public static Plan plan(ScenarioItem scenario) {
        if (scenario == null || scenario.steps().isEmpty()) {
            return invalid("Scenario has no steps");
        }
        List<Step> steps = scenario.steps();
        Map<String, Step> byId = new LinkedHashMap<>();
        for (Step step : steps) {
            if (byId.put(step.id(), step) != null) {
                return invalid("Two steps share the id " + step.id());
            }
        }
        if (scenario.edges().isEmpty()) {
            return linearPlan(steps, byId);
        }
        return graphPlan(steps, byId, scenario.edges());
    }

    public static List<String> warnings(ScenarioItem scenario) {
        if (scenario == null || scenario.edges().isEmpty()) {
            return List.of();
        }
        Map<String, List<Edge>> outgoing = new LinkedHashMap<>();
        for (Edge edge : scenario.edges()) {
            outgoing.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
        }
        List<String> warnings = new ArrayList<>();
        for (Step step : scenario.steps()) {
            if (step.isEnd()) {
                continue;
            }
            List<Edge> out = outgoing.getOrDefault(step.id(), List.of());
            if (out.isEmpty()) {
                continue;
            }
            boolean hasElse = out.stream().anyMatch(edge -> edge.condition().isElse());
            boolean handlesFailure = out.stream().anyMatch(edge -> BranchEvaluator.usesStepOutcome(edge.condition()));
            boolean routesOnData = out.stream().anyMatch(edge -> {
                EdgeCondition.MatchMode mode = edge.condition().mode();
                return (mode == EdgeCondition.MatchMode.ALL || mode == EdgeCondition.MatchMode.ANY)
                        && edge.condition().rules().stream()
                        .anyMatch(rule -> rule.source() != BranchRule.Source.STEP_OUTCOME);
            });
            if (routesOnData && !hasElse) {
                warnings.add("Step " + RunLog.label(step) + " has conditional branches but no Else, "
                        + "the flow stops there if none match");
            }
            OnFailure policy = step.onFailure() == null ? scenario.onFailure() : step.onFailure();
            if (routesOnData && !handlesFailure && policy == OnFailure.STOP && !step.assertions().isEmpty()) {
                warnings.add("Step " + RunLog.label(step) + " stops the scenario when an assertion fails, so its "
                        + "branches never run for that response. Add a Step outcome branch or set On failure "
                        + "to Continue");
            }
        }
        return warnings;
    }

    public static List<String> assertionFailureWarningStepIds(ScenarioItem scenario) {
        if (scenario == null || scenario.edges().isEmpty()) {
            return List.of();
        }
        Map<String, List<Edge>> outgoing = new LinkedHashMap<>();
        for (Edge edge : scenario.edges()) {
            outgoing.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
        }
        List<String> stepIds = new ArrayList<>();
        for (Step step : scenario.steps()) {
            if (step.isEnd() || step.assertions().isEmpty()) {
                continue;
            }
            List<Edge> out = outgoing.getOrDefault(step.id(), List.of());
            if (out.isEmpty()) {
                continue;
            }
            boolean handlesFailure = out.stream().anyMatch(edge -> BranchEvaluator.usesStepOutcome(edge.condition()));
            boolean routesOnData = out.stream().anyMatch(edge -> {
                EdgeCondition.MatchMode mode = edge.condition().mode();
                return (mode == EdgeCondition.MatchMode.ALL || mode == EdgeCondition.MatchMode.ANY)
                        && edge.condition().rules().stream()
                        .anyMatch(rule -> rule.source() != BranchRule.Source.STEP_OUTCOME);
            });
            OnFailure policy = step.onFailure() == null ? scenario.onFailure() : step.onFailure();
            if (routesOnData && !handlesFailure && policy == OnFailure.STOP) {
                stepIds.add(step.id());
            }
        }
        return stepIds;
    }

    public static Set<String> bestEffortAncestors(ScenarioItem scenario, String stepId) {
        if (scenario == null || stepId == null || stepId.isBlank()) {
            return Set.of();
        }
        Plan planned = plan(scenario);
        if (planned.valid()) {
            return planned.ancestorsOf(stepId);
        }
        if (scenario.edges().isEmpty()) {
            Set<String> earlier = new LinkedHashSet<>();
            for (Step step : scenario.steps()) {
                if (step.id().equals(stepId)) {
                    break;
                }
                earlier.add(step.id());
            }
            return earlier;
        }
        Map<String, List<String>> parents = new HashMap<>();
        for (Edge edge : scenario.edges()) {
            if (!edge.from().isBlank() && !edge.to().isBlank() && !edge.from().equals(edge.to())
                    && !edge.isLoopConfigured()) {
                parents.computeIfAbsent(edge.to(), k -> new ArrayList<>()).add(edge.from());
            }
        }
        Set<String> visited = new LinkedHashSet<>();
        ArrayDeque<String> stack = new ArrayDeque<>();
        stack.push(stepId);
        while (!stack.isEmpty()) {
            String current = stack.pop();
            for (String parent : parents.getOrDefault(current, List.of())) {
                if (!parent.equals(stepId) && visited.add(parent)) {
                    stack.push(parent);
                }
            }
        }
        List<String> ordered = new ArrayList<>();
        for (Step step : scenario.steps()) {
            if (visited.contains(step.id())) {
                ordered.add(step.id());
            }
        }
        return new LinkedHashSet<>(ordered);
    }

    public static String edgeKey(Edge edge) {
        return edge.id().isBlank() ? edge.from() + "->" + edge.to() : edge.id();
    }

    private static Plan linearPlan(List<Step> steps, Map<String, Step> byId) {
        Map<String, List<Edge>> outgoing = new LinkedHashMap<>();
        Map<String, List<Edge>> incoming = new LinkedHashMap<>();
        Map<String, Set<String>> ancestors = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            ancestors.put(step.id(), new LinkedHashSet<>(seen));
            seen.add(step.id());
            if (i > 0) {
                Edge edge = new Edge(steps.get(i - 1).id(), step.id());
                outgoing.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
                incoming.computeIfAbsent(edge.to(), k -> new ArrayList<>()).add(edge);
            }
        }
        return new Plan(steps, byId, outgoing, incoming, ancestors, "", Set.of());
    }

    private static Plan graphPlan(List<Step> steps, Map<String, Step> byId, List<Edge> edges) {
        Set<String> edgeIds = new HashSet<>();
        Map<String, List<Edge>> outgoing = new LinkedHashMap<>();
        Map<String, List<Edge>> incoming = new LinkedHashMap<>();
        Map<String, Integer> forwardInDegree = new HashMap<>();
        for (Step step : steps) {
            forwardInDegree.put(step.id(), 0);
        }
        for (Edge edge : edges) {
            if (!edge.id().isBlank() && !edgeIds.add(edge.id())) {
                return invalid("Two connections share the id " + edge.id());
            }
            if (!byId.containsKey(edge.from()) || !byId.containsKey(edge.to())) {
                return invalid("A connection points to a step that does not exist");
            }
            if (byId.get(edge.from()).isEnd()) {
                return invalid("End step " + label(byId.get(edge.from())) + " cannot have outgoing connections");
            }
            if (edge.from().equals(edge.to()) && !edge.isLoopConfigured()) {
                return invalid("Step " + label(byId.get(edge.from())) + " forms a loop without max iterations");
            }
            outgoing.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
            incoming.computeIfAbsent(edge.to(), k -> new ArrayList<>()).add(edge);
            if (!edge.isLoopConfigured()) {
                forwardInDegree.merge(edge.to(), 1, Integer::sum);
            }
        }
        for (Map.Entry<String, List<Edge>> entry : outgoing.entrySet()) {
            List<Edge> out = entry.getValue();
            if (out.size() > 1) {
                long elseCount = out.stream().filter(e -> e.condition().isElse()).count();
                if (elseCount > 1) {
                    return invalid("Step " + label(byId.get(entry.getKey())) + " has more than one Else branch");
                }
                boolean hasAlways = out.stream().anyMatch(e -> e.condition().mode() == EdgeCondition.MatchMode.ALWAYS);
                if (hasAlways) {
                    return invalid("Step " + label(byId.get(entry.getKey()))
                            + " has an unconditional branch alongside other branches");
                }
            }
        }
        List<Step> roots = steps.stream().filter(step -> forwardInDegree.get(step.id()) == 0).toList();
        if (roots.isEmpty()) {
            return invalid("The steps form a loop without a max iterations limit");
        }
        if (roots.size() > 1) {
            return invalid("The steps are not connected in one flow");
        }
        Map<String, Integer> color = new HashMap<>();
        Set<String> loopEdgeKeys = new LinkedHashSet<>();
        String cycleProblem = findBackEdges(roots.get(0).id(), outgoing, color, loopEdgeKeys);
        if (cycleProblem != null) {
            return invalid(cycleProblem);
        }
        if (color.size() != steps.size()) {
            return invalid("The steps are not connected in one flow");
        }
        Map<String, Integer> dagInDegree = new HashMap<>();
        for (Step step : steps) {
            dagInDegree.put(step.id(), 0);
        }
        for (Edge edge : edges) {
            if (!loopEdgeKeys.contains(edgeKey(edge))) {
                dagInDegree.merge(edge.to(), 1, Integer::sum);
            }
        }
        ArrayDeque<String> ready = new ArrayDeque<>();
        for (Step step : steps) {
            if (dagInDegree.get(step.id()) == 0) {
                ready.add(step.id());
            }
        }
        List<Step> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String current = ready.poll();
            ordered.add(byId.get(current));
            for (Edge edge : outgoing.getOrDefault(current, List.of())) {
                if (loopEdgeKeys.contains(edgeKey(edge))) {
                    continue;
                }
                int remaining = dagInDegree.merge(edge.to(), -1, Integer::sum);
                if (remaining == 0) {
                    ready.add(edge.to());
                }
            }
        }
        if (ordered.size() != steps.size()) {
            return invalid("The steps form a loop without a max iterations limit");
        }
        Map<String, Set<String>> ancestors = new LinkedHashMap<>();
        for (Step step : ordered) {
            LinkedHashSet<String> anc = new LinkedHashSet<>();
            for (Edge edge : incoming.getOrDefault(step.id(), List.of())) {
                if (loopEdgeKeys.contains(edgeKey(edge))) {
                    continue;
                }
                anc.addAll(ancestors.getOrDefault(edge.from(), Set.of()));
                anc.add(edge.from());
            }
            ancestors.put(step.id(), anc);
        }
        return new Plan(ordered, byId, outgoing, incoming, ancestors, "", loopEdgeKeys);
    }

    private static String findBackEdges(String current, Map<String, List<Edge>> outgoing,
                                        Map<String, Integer> color, Set<String> loopEdgeKeys) {
        color.put(current, 1);
        for (Edge edge : outgoing.getOrDefault(current, List.of())) {
            String next = edge.to();
            int state = color.getOrDefault(next, 0);
            if (state == 1) {
                if (!edge.isLoopConfigured()) {
                    return "The steps form a loop without a max iterations limit";
                }
                loopEdgeKeys.add(edgeKey(edge));
            } else if (state == 0) {
                String problem = findBackEdges(next, outgoing, color, loopEdgeKeys);
                if (problem != null) {
                    return problem;
                }
            }
        }
        color.put(current, 2);
        return null;
    }

    private static Plan invalid(String problem) {
        return new Plan(List.of(), Map.of(), Map.of(), Map.of(), Map.of(), problem, Set.of());
    }

    private static String label(Step step) {
        return "\"" + (step.name().isBlank() ? step.id() : step.name()) + "\"";
    }
}
