package io.github.itech_mm.apiro.service.insight;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.project.ProjectDoctor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ProjectCheck {

    public record Finding(
            String severity,
            String category,
            String code,
            String title,
            String detail,
            String itemId,
            String suggestedFix,
            String suggestedTool) {
    }

    public record Report(String projectName, String environmentName, int errors, int warnings, List<Finding> findings) {
    }

    private ProjectCheck() {
    }

    public static Report check(Project project, LocalState state, String environmentId) {
        ProjectDoctor.Report doctor = ProjectDoctor.diagnose(project, state, environmentId == null ? "" : environmentId);
        List<Finding> findings = new ArrayList<>();
        for (ProjectDoctor.Issue issue : doctor.issues()) {
            findings.add(new Finding(
                    issue.severity().name(),
                    issue.category().name(),
                    issue.code(),
                    issue.title(),
                    issue.detail(),
                    issue.itemId() == null ? "" : issue.itemId(),
                    issue.suggestedCommand() == null ? "" : issue.suggestedCommand(),
                    suggestTool(issue)));
        }

        Set<String> requestIds = new HashSet<>();
        collectRequestIds(project.items(), requestIds);
        checkDuplicates(project.items(), "", findings);
        checkScenarios(project, project.items(), requestIds, findings);
        checkUnresolvedAcrossEnvs(project, environmentId, findings);

        int errors = 0;
        int warnings = 0;
        for (Finding f : findings) {
            if ("ERROR".equals(f.severity())) {
                errors++;
            } else if ("WARNING".equals(f.severity())) {
                warnings++;
            }
        }
        return new Report(doctor.projectName(), doctor.environmentName(), errors, warnings, List.copyOf(findings));
    }

    private static String suggestTool(ProjectDoctor.Issue issue) {
        String code = issue.code() == null ? "" : issue.code();
        if (code.contains("SECRET") || code.contains("VAR")) {
            return issue.variableName() != null && !issue.variableName().isBlank()
                    ? "apiro_explain_variable"
                    : "apiro_list_variables";
        }
        if (code.contains("MOCK")) {
            return "apiro_list_environments";
        }
        return "apiro_list_requests";
    }

    private static void collectRequestIds(List<ProjectItem> items, Set<String> into) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                into.add(request.id());
            } else if (item instanceof Folder folder) {
                collectRequestIds(folder.items(), into);
            }
        }
    }

    private static void checkDuplicates(List<ProjectItem> items, String folderPath, List<Finding> findings) {
        Map<String, Integer> reqNames = new HashMap<>();
        Map<String, Integer> scenNames = new HashMap<>();
        for (ProjectItem item : items) {
            if (item instanceof RequestItem) {
                reqNames.merge(item.name(), 1, Integer::sum);
            } else if (item instanceof ScenarioItem) {
                scenNames.merge(item.name(), 1, Integer::sum);
            } else if (item instanceof Folder folder) {
                String next = folderPath.isEmpty() ? folder.name() : folderPath + " / " + folder.name();
                checkDuplicates(folder.items(), next, findings);
            }
        }
        String where = folderPath.isEmpty() ? "root" : folderPath;
        reqNames.forEach((name, count) -> {
            if (count > 1) {
                findings.add(new Finding(
                        "WARNING",
                        "STRUCTURE",
                        "DUPLICATE_REQUEST_NAME",
                        "Duplicate request name '" + name + "' in " + where,
                        count + " requests share this name; reference them by id.",
                        "",
                        "Rename duplicate requests or pass stable ids from apiro_list_requests.",
                        "apiro_list_requests"));
            }
        });
        scenNames.forEach((name, count) -> {
            if (count > 1) {
                findings.add(new Finding(
                        "WARNING",
                        "STRUCTURE",
                        "DUPLICATE_SCENARIO_NAME",
                        "Duplicate scenario name '" + name + "' in " + where,
                        count + " scenarios share this name; reference them by id.",
                        "",
                        "Rename duplicate scenarios or pass stable ids from apiro_list_scenarios.",
                        "apiro_list_scenarios"));
            }
        });
    }

    private static void checkScenarios(
            Project project, List<ProjectItem> items, Set<String> requestIds, List<Finding> findings) {
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario) {
                for (Step step : scenario.steps()) {
                    if (step.isEnd()) {
                        continue;
                    }
                    if (!requestIds.contains(step.requestId())) {
                        findings.add(new Finding(
                                "ERROR",
                                "SCENARIO",
                                "MISSING_STEP_REQUEST",
                                "Scenario '" + scenario.name() + "' step '" + step.name() + "' references missing request",
                                "Request id '" + step.requestId() + "' does not exist in this project.",
                                scenario.id(),
                                "Point the step at a valid request id from apiro_list_requests.",
                                "apiro_show_scenario"));
                    }
                }
                checkUnusedCaptures(project, scenario, findings);
            } else if (item instanceof Folder folder) {
                checkScenarios(project, folder.items(), requestIds, findings);
            }
        }
    }

    private static void checkUnusedCaptures(Project project, ScenarioItem scenario, List<Finding> findings) {
        List<Step> steps = scenario.steps();
        for (int i = 0; i < steps.size(); i++) {
            Step source = steps.get(i);
            if (source.isEnd()) {
                continue;
            }
            for (Extractor extractor : source.extractors()) {
                String varName = extractor.variable();
                if (varName.isBlank()) {
                    continue;
                }
                String ref = "${" + varName + "}";
                boolean used = edgesReference(scenario.edges(), varName, ref);
                if (!used) {
                    AuthConfig carriedAuth = null;
                    for (int k = 0; k <= i; k++) {
                        Step earlier = steps.get(k);
                        if (!earlier.isEnd() && earlier.auth() != null) {
                            carriedAuth = earlier.auth();
                        }
                    }
                    for (int j = i + 1; j < steps.size(); j++) {
                        Step later = steps.get(j);
                        if (later.isEnd()) {
                            continue;
                        }
                        if (later.auth() != null) {
                            carriedAuth = later.auth();
                        }
                        if (stepReferences(project, later, carriedAuth, ref)) {
                            used = true;
                            break;
                        }
                    }
                }
                if (!used) {
                    findings.add(new Finding(
                            "INFO",
                            "SCENARIO",
                            "UNUSED_CAPTURE",
                            "Capture '" + varName + "' in '" + scenario.name() + "' is never referenced in later steps",
                            "Extracted by step '" + source.name() + "'.",
                            scenario.id(),
                            "Reference ${" + varName + "} in a later step or remove the unused capture.",
                            "apiro_show_scenario"));
                }
            }
        }
    }

    private static boolean edgesReference(List<Edge> edges, String varName, String ref) {
        for (Edge edge : edges) {
            for (BranchRule rule : edge.condition().rules()) {
                if (rule.source() == BranchRule.Source.VARIABLE && varName.equals(rule.expression().trim())) {
                    return true;
                }
                if (rule.expression().contains(ref) || rule.expected().contains(ref)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean stepReferences(Project project, Step step, AuthConfig carriedAuth, String ref) {
        if (step.urlOverride() != null && step.urlOverride().contains(ref)) {
            return true;
        }
        if (step.bodyOverride() != null) {
            if (step.bodyOverride().text().contains(ref)) {
                return true;
            }
            for (FieldOverride field : step.bodyOverride().fields()) {
                if (field.enabled() && field.value().contains(ref)) {
                    return true;
                }
            }
        }
        if (step.headers().stream().anyMatch(h -> h.enabled() && (h.value().contains(ref) || h.key().contains(ref)))) {
            return true;
        }
        if (step.query().stream().anyMatch(q -> q.enabled() && (q.value().contains(ref) || q.key().contains(ref)))) {
            return true;
        }
        if (authReferences(step.auth(), ref) || authReferences(carriedAuth, ref)) {
            return true;
        }
        for (Assertion a : step.assertions()) {
            if (a.expected().contains(ref) || a.expression().contains(ref)) {
                return true;
            }
        }
        if (project != null && !step.requestId().isBlank()) {
            AuthConfig inherited = Inheritance.forItem(project, step.requestId())
                    .map(Inheritance.Effective::auth)
                    .orElse(null);
            if (authReferences(inherited, ref)) {
                return true;
            }
            RequestItem request = project.findItem(step.requestId())
                    .filter(RequestItem.class::isInstance)
                    .map(RequestItem.class::cast)
                    .orElse(null);
            if (request != null && requestReferences(request, ref)) {
                return true;
            }
        }
        return false;
    }

    private static boolean authReferences(AuthConfig auth, String ref) {
        if (auth == null) {
            return false;
        }
        return auth.username().contains(ref)
                || auth.password().contains(ref)
                || auth.token().contains(ref)
                || auth.keyName().contains(ref)
                || auth.keyValue().contains(ref);
    }

    private static boolean requestReferences(RequestItem request, String ref) {
        if (request.url().contains(ref)) {
            return true;
        }
        if (request.headers().stream().anyMatch(h -> h.enabled() && (h.key().contains(ref) || h.value().contains(ref)))) {
            return true;
        }
        if (request.query().stream().anyMatch(q -> q.enabled() && (q.key().contains(ref) || q.value().contains(ref)))) {
            return true;
        }
        if (request.body().text().contains(ref) || request.body().filePath().contains(ref)) {
            return true;
        }
        if (request.body().form().stream().anyMatch(f -> f.enabled() && (f.key().contains(ref) || f.value().contains(ref)))) {
            return true;
        }
        for (FormPart part : request.body().parts()) {
            if (part.enabled() && (part.name().contains(ref) || part.value().contains(ref) || part.filePath().contains(ref))) {
                return true;
            }
        }
        return false;
    }

    private static void checkUnresolvedAcrossEnvs(Project project, String selectedEnvId, List<Finding> findings) {
        List<RequestItem> requests = new ArrayList<>();
        collectRequests(project.items(), requests);
        List<Environment> envs = project.environments();
        if (selectedEnvId != null && !selectedEnvId.isBlank()) {
            envs = project.findEnvironment(selectedEnvId).map(List::of).orElse(envs);
        }
        for (Environment env : envs) {
            for (RequestItem request : requests) {
                try {
                    RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, env.id(), request.id());
                    if (!prepared.unresolved().isEmpty()) {
                        findings.add(new Finding(
                                "WARNING",
                                "VARIABLES",
                                "UNRESOLVED_VARIABLE",
                                "Request '" + request.name() + "' has unresolved variables in '" + env.name() + "'",
                                "Unresolved: " + String.join(", ", prepared.unresolved()),
                                request.id(),
                                "Inspect each missing variable with apiro_explain_variable.",
                                "apiro_explain_variable"));
                    }
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private static void collectRequests(List<ProjectItem> items, List<RequestItem> into) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                into.add(request);
            } else if (item instanceof Folder folder) {
                collectRequests(folder.items(), into);
            }
        }
    }
}
