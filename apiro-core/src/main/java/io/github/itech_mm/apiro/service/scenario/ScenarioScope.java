package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ScenarioScope {

    private ScenarioScope() {
    }

    public static VariableResolver forStep(Project project, String environmentId, ScenarioItem scenario, Step step) {
        return forStep(project, environmentId, scenario, step, List.of());
    }

    public static VariableResolver forStep(Project project, String environmentId, ScenarioItem scenario, Step step,
                                           List<String> datasetColumns) {
        List<Variable> extracted = new ArrayList<>();
        Map<String, Step> byId = new LinkedHashMap<>();
        for (Step candidate : scenario.steps()) {
            byId.put(candidate.id(), candidate);
        }
        Set<String> ancestors = ScenarioGraph.bestEffortAncestors(scenario, step.id());
        for (String earlierId : ancestors) {
            Step earlier = byId.get(earlierId);
            if (earlier != null) {
                addExtracted(extracted, earlier);
            }
        }
        addDatasetPlaceholders(extracted, datasetColumns);
        return VariableResolver.forItem(project, environmentId, step.requestId(), scenario.variables(), extracted);
    }

    public static VariableResolver afterStep(Project project, String environmentId, ScenarioItem scenario, Step step) {
        return afterStep(project, environmentId, scenario, step, List.of());
    }

    public static VariableResolver afterStep(Project project, String environmentId, ScenarioItem scenario, Step step,
                                             List<String> datasetColumns) {
        List<Variable> extracted = new ArrayList<>();
        Map<String, Step> byId = new LinkedHashMap<>();
        for (Step candidate : scenario.steps()) {
            byId.put(candidate.id(), candidate);
        }
        Set<String> ancestors = ScenarioGraph.bestEffortAncestors(scenario, step.id());
        for (String earlierId : ancestors) {
            Step earlier = byId.get(earlierId);
            if (earlier != null) {
                addExtracted(extracted, earlier);
            }
        }
        addExtracted(extracted, step);
        addDatasetPlaceholders(extracted, datasetColumns);
        return VariableResolver.forItem(project, environmentId, step.requestId(), scenario.variables(), extracted);
    }

    public static List<Variable> datasetPlaceholders(List<String> datasetColumns) {
        List<Variable> vars = new ArrayList<>();
        addDatasetPlaceholders(vars, datasetColumns);
        return vars;
    }

    private static void addDatasetPlaceholders(List<Variable> out, List<String> datasetColumns) {
        if (datasetColumns == null || datasetColumns.isEmpty()) {
            return;
        }
        for (String name : CsvData.variableNames(datasetColumns)) {
            out.add(Variable.of(name, ""));
        }
    }

    private static void addExtracted(List<Variable> out, Step step) {
        for (Extractor extractor : step.extractors()) {
            if (!extractor.variable().isBlank()) {
                out.add(Variable.of(extractor.variable(), ""));
            }
        }
    }
}
