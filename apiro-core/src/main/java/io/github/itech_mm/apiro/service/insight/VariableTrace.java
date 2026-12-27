package io.github.itech_mm.apiro.service.insight;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.variables.DynamicVariables;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class VariableTrace {

    private static final String MASK = "***";

    public record Step(String scope, String owner, String status, String value, boolean secret, boolean enabled) {
    }

    public record Result(
            String name,
            boolean found,
            String winnerScope,
            String winnerValue,
            boolean secret,
            String reason,
            List<Step> steps) {
    }

    private VariableTrace() {
    }

    public static Result explain(
            Project project,
            LocalState state,
            String environmentId,
            String requestId,
            String rawName,
            Map<String, String> overrides) {
        return explain(project, state, environmentId, requestId, null, rawName, overrides);
    }

    public static Result explain(
            Project project,
            LocalState state,
            String environmentId,
            String requestId,
            String scenarioId,
            String rawName,
            Map<String, String> overrides) {
        String name = normalize(rawName);
        List<Step> steps = new ArrayList<>();
        String winnerScope = "";
        String winnerValue = null;
        boolean winnerSecret = false;
        boolean sawDisabled = false;
        boolean sawEmptySecret = false;

        if (overrides != null && overrides.containsKey(name)) {
            String value = overrides.get(name);
            String shown = value == null ? "" : value;
            steps.add(new Step("override", "call", "FOUND", shown, false, true));
            winnerScope = "override";
            winnerValue = shown;
        } else {
            steps.add(new Step("override", "call", "ABSENT", null, false, false));
        }

        if (scenarioId != null && !scenarioId.isBlank()) {
            ScenarioItem scenario = findScenario(project.items(), scenarioId).orElse(null);
            if (scenario == null) {
                steps.add(new Step("scenario", scenarioId, "ABSENT", null, false, false));
            } else {
                Variable scenVar = findVar(scenario.variables(), name);
                if (scenVar == null) {
                    steps.add(new Step("scenario", scenario.name(), "ABSENT", null, false, false));
                } else if (!scenVar.enabled()) {
                    sawDisabled = true;
                    steps.add(new Step("scenario", scenario.name(), "DISABLED",
                            scenVar.secret() ? MASK : scenVar.value(), scenVar.secret(), false));
                } else if (scenVar.secret() && scenVar.value().isEmpty()) {
                    sawEmptySecret = true;
                    steps.add(new Step("scenario", scenario.name(), "EMPTY_SECRET", MASK, true, true));
                } else {
                    String shown = scenVar.secret() ? MASK : scenVar.value();
                    steps.add(new Step("scenario", scenario.name(), "FOUND", shown, scenVar.secret(), true));
                    if (winnerScope.isEmpty()) {
                        winnerScope = "scenario:" + scenario.name();
                        winnerValue = shown;
                        winnerSecret = scenVar.secret();
                    }
                }
                if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
                    steps.add(new Step("dataset", scenario.name(), "CONFIGURED",
                            scenario.dataset().filePath(), false, true));
                }
            }
        }

        List<Folder> folders = foldersAround(project.items(), requestId).orElse(List.of());
        for (int i = folders.size() - 1; i >= 0; i--) {
            Folder folder = folders.get(i);
            Variable found = findVar(folder.variables(), name);
            if (found == null) {
                steps.add(new Step("folder", folder.name(), "ABSENT", null, false, false));
            } else if (!found.enabled()) {
                sawDisabled = true;
                steps.add(new Step("folder", folder.name(), "DISABLED",
                        found.secret() ? MASK : found.value(), found.secret(), false));
            } else if (found.secret() && found.value().isEmpty()) {
                sawEmptySecret = true;
                steps.add(new Step("folder", folder.name(), "EMPTY_SECRET", MASK, true, true));
            } else {
                String shown = found.secret() ? MASK : found.value();
                steps.add(new Step("folder", folder.name(), "FOUND", shown, found.secret(), true));
                if (winnerScope.isEmpty()) {
                    winnerScope = "folder:" + folder.name();
                    winnerValue = shown;
                    winnerSecret = found.secret();
                }
            }
        }

        Map<String, String> captured = state == null || environmentId == null
                ? Map.of()
                : state.captured(environmentId);
        if (captured.containsKey(name)) {
            String val = captured.get(name);
            steps.add(new Step("captured", environmentId, "FOUND", val == null ? "" : val, false, true));
            if (winnerScope.isEmpty()) {
                winnerScope = "captured";
                winnerValue = val == null ? "" : val;
            }
        } else {
            steps.add(new Step("captured", environmentId == null ? "" : environmentId, "ABSENT", null, false, false));
        }

        Optional<Environment> env = environmentId == null ? Optional.empty() : project.findEnvironment(environmentId);
        if (env.isEmpty()) {
            steps.add(new Step("environment", "", "NO_ENV", null, false, false));
        } else {
            Variable found = findVar(env.get().variables(), name);
            if (found == null) {
                steps.add(new Step("environment", env.get().name(), "ABSENT", null, false, false));
            } else if (!found.enabled()) {
                sawDisabled = true;
                steps.add(new Step("environment", env.get().name(), "DISABLED",
                        found.secret() ? MASK : found.value(), found.secret(), false));
            } else if (found.secret()) {
                String secretVal = state == null ? "" : state.secret(env.get().id(), found.key());
                boolean hasVal = (secretVal != null && !secretVal.isEmpty()) || !found.value().isEmpty();
                if (!hasVal) {
                    sawEmptySecret = true;
                    steps.add(new Step("environment", env.get().name(), "EMPTY_SECRET", MASK, true, true));
                } else {
                    steps.add(new Step("environment", env.get().name(), "FOUND", MASK, true, true));
                    if (winnerScope.isEmpty()) {
                        winnerScope = "environment:" + env.get().name();
                        winnerValue = MASK;
                        winnerSecret = true;
                    }
                }
            } else {
                steps.add(new Step("environment", env.get().name(), "FOUND", found.value(), false, true));
                if (winnerScope.isEmpty()) {
                    winnerScope = "environment:" + env.get().name();
                    winnerValue = found.value();
                }
            }
        }

        Variable projVar = findVar(project.variables(), name);
        if (projVar == null) {
            steps.add(new Step("project", project.name(), "ABSENT", null, false, false));
        } else if (!projVar.enabled()) {
            sawDisabled = true;
            steps.add(new Step("project", project.name(), "DISABLED",
                    projVar.secret() ? MASK : projVar.value(), projVar.secret(), false));
        } else if (projVar.secret() && projVar.value().isEmpty()) {
            sawEmptySecret = true;
            steps.add(new Step("project", project.name(), "EMPTY_SECRET", MASK, true, true));
        } else {
            String shown = projVar.secret() ? MASK : projVar.value();
            steps.add(new Step("project", project.name(), "FOUND", shown, projVar.secret(), true));
            if (winnerScope.isEmpty()) {
                winnerScope = "project";
                winnerValue = shown;
                winnerSecret = projVar.secret();
            }
        }

        boolean foundComputed = false;
        for (Inheritance.ComputedLayer layer : Inheritance.computedLayers(project, requestId)) {
            for (ComputedVariable row : layer.rows()) {
                if (row.name().equals(name)) {
                    if (!row.enabled()) {
                        sawDisabled = true;
                        steps.add(new Step("computed", layer.ownerName(), "DISABLED", null, false, false));
                    } else {
                        foundComputed = true;
                        steps.add(new Step("computed", layer.ownerName(), "DECLARED",
                                "(" + row.function() + ")", false, true));
                        if (winnerScope.isEmpty()) {
                            winnerScope = "computed:" + layer.scope().name().toLowerCase();
                            winnerValue = "(" + row.function() + ")";
                        }
                    }
                }
            }
        }
        if (!foundComputed) {
            steps.add(new Step("computed", requestId == null ? "" : requestId, "ABSENT", null, false, false));
        }

        if (DynamicVariables.isKnown(name)) {
            steps.add(new Step("dynamic", "system", "DYNAMIC", "(generated at send time)", false, true));
            if (winnerScope.isEmpty()) {
                winnerScope = "dynamic";
                winnerValue = "(generated at send time)";
            }
        }

        boolean found = !winnerScope.isEmpty();
        String reason;
        if (found) {
            reason = "Resolved from " + winnerScope + ".";
        } else if (sawEmptySecret) {
            reason = "Variable '" + name + "' is marked secret but has no value in local state. Ask the user to set it via 'apiro var set <project> " + name + " --secret'.";
        } else if (sawDisabled) {
            reason = "Variable '" + name + "' exists but is disabled in every matching scope.";
        } else if (env.isEmpty()) {
            reason = "Variable '" + name + "' is not defined and no environment was selected.";
        } else {
            reason = "Variable '" + name + "' is not defined in override, scenario, folder, captured, environment, project, computed, or dynamic scopes.";
        }
        return new Result(name, found, winnerScope, winnerValue, winnerSecret, reason, Collections.unmodifiableList(steps));
    }

    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("${") && trimmed.endsWith("}") && trimmed.length() > 3) {
            return trimmed.substring(2, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private static Variable findVar(List<Variable> variables, String name) {
        if (variables == null) {
            return null;
        }
        for (Variable variable : variables) {
            if (variable.key().equals(name)) {
                return variable;
            }
        }
        return null;
    }

    private static Optional<List<Folder>> foldersAround(List<ProjectItem> items, String targetId) {
        if (targetId == null || targetId.isBlank() || items == null) {
            return Optional.empty();
        }
        for (ProjectItem item : items) {
            if (item.id().equals(targetId)) {
                return Optional.of(List.of());
            }
            if (item instanceof Folder folder) {
                Optional<List<Folder>> nested = foldersAround(folder.items(), targetId);
                if (nested.isPresent()) {
                    List<Folder> path = new ArrayList<>();
                    path.add(folder);
                    path.addAll(nested.get());
                    return Optional.of(path);
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<ScenarioItem> findScenario(List<ProjectItem> items, String targetId) {
        if (targetId == null || targetId.isBlank() || items == null) {
            return Optional.empty();
        }
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario
                    && (scenario.id().equals(targetId) || scenario.name().equalsIgnoreCase(targetId))) {
                return Optional.of(scenario);
            }
            if (item instanceof Folder folder) {
                Optional<ScenarioItem> nested = findScenario(folder.items(), targetId);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }
}
