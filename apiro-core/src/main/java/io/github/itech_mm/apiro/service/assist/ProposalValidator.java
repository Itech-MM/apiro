package io.github.itech_mm.apiro.service.assist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.service.variables.DynamicVariables;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates non-destructive ProposalSet changes against an Apiro Project and computes staleness hashes.
 */
public final class ProposalValidator {

    private ProposalValidator() {
    }

    public static String projectHash(Project project) {
        if (project == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(ProjectJson.toJson(project).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable.", error);
        }
    }

    public static boolean isStale(ProposalSet set, Project currentProject) {
        if (set == null || currentProject == null) {
            return false;
        }
        if (set.status() != ProposalSet.Status.PENDING || set.baseHash().isBlank()) {
            return set.status() == ProposalSet.Status.STALE;
        }
        return !set.baseHash().equals(projectHash(currentProject));
    }

    public static Validation validate(Project project, List<ProposedChange> changes) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (changes == null || changes.isEmpty()) {
            errors.add("Proposal set must include at least one change.");
            return Validation.invalid(errors, warnings);
        }

        Set<String> pendingFolderIds = new HashSet<>();
        Set<String> pendingRequestIds = new HashSet<>();
        Set<String> pendingScenarioIds = new HashSet<>();
        Map<String, Set<String>> pendingScenarioStepIds = new HashMap<>();
        Map<String, Set<String>> pendingScenarioEndStepIds = new HashMap<>();
        Map<String, Set<String>> pendingDeletedEdgeIds = new HashMap<>();
        Map<String, Set<String>> pendingDeletedEdgePairs = new HashMap<>();
        Map<String, Set<String>> pendingAddedEdgeSources = new HashMap<>();
        Set<String> pendingVars = new LinkedHashSet<>();
        Map<String, Set<String>> pendingScenarioVars = new HashMap<>();
        Map<String, Set<String>> pendingScenarioStepsWithExtractors = new HashMap<>();

        for (int i = 0; i < changes.size(); i++) {
            ProposedChange change = changes.get(i);
            String prefix = "Change #" + (i + 1) + " (" + change.type() + "): ";
            if (change.type().isBlank()) {
                errors.add(prefix + "missing change type.");
                continue;
            }
            if (!ProposedChange.ALLOWED_TYPES.contains(change.type())) {
                if (change.type().toLowerCase(Locale.ROOT).contains("delete")
                        || change.type().toLowerCase(Locale.ROOT).contains("remove")) {
                    errors.add(prefix + "delete operations are not permitted in proposals. Ask a human to delete in Apiro.");
                } else {
                    errors.add(prefix + "unsupported proposal change type.");
                }
                continue;
            }

            JsonObject payload = change.payload();
            switch (change.type()) {
                case ProposedChange.CREATE_FOLDER -> {
                    requireText(payload, "name", prefix, errors);
                    validateKeyValues(payload, "headers", prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                    validateAuth(payload, prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingFolderIds.add(id);
                    }
                }
                case ProposedChange.UPDATE_FOLDER -> {
                    String folderId = firstNonBlank(change.targetId(), optText(payload, "folderId"));
                    if (folderId.isBlank()) {
                        errors.add(prefix + "missing target folderId.");
                    } else if (!hasFolder(project, folderId) && !pendingFolderIds.contains(folderId)) {
                        errors.add(prefix + "folder '" + folderId + "' does not exist.");
                    }
                    if (payload.has("name") && !payload.get("name").isJsonNull() && optText(payload, "name") == null) {
                        errors.add(prefix + "field 'name' cannot be blank.");
                    }
                    validateKeyValues(payload, "headers", prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                    validateAuth(payload, prefix, errors);
                    String nextParent = optText(payload, "parentId");
                    if (nextParent != null && !nextParent.isBlank()
                            && isInvalidFolderMove(project, folderId, nextParent)) {
                        errors.add(prefix + "cannot move folder '" + folderId + "' into '" + nextParent + "'.");
                    }
                }
                case ProposedChange.MOVE_ITEM -> {
                    String itemId = firstNonBlank(change.targetId(), optText(payload, "itemId"));
                    if (itemId.isBlank()) {
                        errors.add(prefix + "missing target itemId.");
                    } else if (project.findItem(itemId).isEmpty()
                            && !pendingFolderIds.contains(itemId)
                            && !pendingRequestIds.contains(itemId)
                            && !pendingScenarioIds.contains(itemId)) {
                        errors.add(prefix + "item '" + itemId + "' does not exist.");
                    }
                    String nextParent = optText(payload, "parentId");
                    if (nextParent != null && !nextParent.isBlank()
                            && isInvalidFolderMove(project, itemId, nextParent)) {
                        errors.add(prefix + "cannot move folder '" + itemId + "' into '" + nextParent + "'.");
                    }
                }
                case ProposedChange.CREATE_REQUEST -> {
                    requireText(payload, "name", prefix, errors);
                    requireText(payload, "url", prefix, errors);
                    validateMethod(optText(payload, "method"), prefix, errors);
                    validateKeyValues(payload, "query", prefix, errors);
                    validateKeyValues(payload, "headers", prefix, errors);
                    rejectSecretPayload(payload, prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingRequestIds.add(id);
                    }
                }
                case ProposedChange.UPDATE_REQUEST -> {
                    String reqId = firstNonBlank(change.targetId(), optText(payload, "requestId"));
                    if (reqId.isBlank()) {
                        errors.add(prefix + "missing target requestId.");
                    } else if (!hasRequest(project, reqId) && !pendingRequestIds.contains(reqId)) {
                        errors.add(prefix + "request '" + reqId + "' does not exist.");
                    }
                    String method = optText(payload, "method");
                    if (method != null) {
                        validateMethod(method, prefix, errors);
                    }
                    validateKeyValues(payload, "query", prefix, errors);
                    validateKeyValues(payload, "headers", prefix, errors);
                    rejectSecretPayload(payload, prefix, errors);
                }
                case ProposedChange.CREATE_ENVIRONMENT -> {
                    requireText(payload, "name", prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                }
                case ProposedChange.SET_VARIABLE -> {
                    String varName = normalizeVarName(firstNonBlank(optText(payload, "key"), optText(payload, "name")));
                    if (varName.isBlank()) {
                        errors.add(prefix + "missing required field 'key' (or 'name').");
                    }
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (!scenarioId.isBlank() && !hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId)) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    if (isTrue(payload, "secret")) {
                        errors.add(prefix + "secret variables cannot be set by MCP proposals. Ask the human to run 'apiro var set --secret' or edit in the desktop app.");
                    } else if (!varName.isBlank()) {
                        if (!scenarioId.isBlank()) {
                            pendingScenarioVars.computeIfAbsent(scenarioId, key -> new LinkedHashSet<>()).add(varName);
                        } else {
                            pendingVars.add(varName);
                        }
                    }
                }
                case ProposedChange.CREATE_SCENARIO -> {
                    requireText(payload, "name", prefix, errors);
                    validateOnFailure(optText(payload, "onFailure"), prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                    validateScenarioVariables(payload, prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingScenarioIds.add(id);
                    }
                    Set<String> scenarioPendingVars = id == null ? Set.of() : pendingScenarioVars.computeIfAbsent(id, key -> new LinkedHashSet<>());
                    Set<String> scenarioExtractorSteps = id == null ? new HashSet<>() : pendingScenarioStepsWithExtractors.computeIfAbsent(id, key -> new HashSet<>());
                    validateScenarioFlow(project, payload, pendingVars, scenarioPendingVars, scenarioExtractorSteps, prefix, warnings);
                    Set<String> declaredStepIds = new HashSet<>();
                    Set<String> declaredEndStepIds = new HashSet<>();
                    if (payload.has("steps") && payload.get("steps").isJsonArray()) {
                        JsonArray steps = payload.getAsJsonArray("steps");
                        if (steps.isEmpty()) {
                            warnings.add(prefix + "scenario has no steps yet.");
                        }
                        for (JsonElement elem : steps) {
                            if (!elem.isJsonObject()) {
                                errors.add(prefix + "each step must be an object.");
                                continue;
                            }
                            JsonObject step = elem.getAsJsonObject();
                            String stepId = optText(step, "id");
                            if (stepId != null) {
                                declaredStepIds.add(stepId);
                            }
                            boolean isEnd = isEndStep(step);
                            validateStepKind(step, prefix, errors);
                            if (isEnd) {
                                if (stepId != null) {
                                    declaredEndStepIds.add(stepId);
                                }
                            } else {
                                String stepReq = optText(step, "requestId");
                                if (stepReq == null || (!hasRequest(project, stepReq) && !pendingRequestIds.contains(stepReq))) {
                                    errors.add(prefix + "step references unknown requestId '" + (stepReq == null ? "" : stepReq) + "'.");
                                }
                            }
                            validateStepOptions(step, prefix, errors, warnings);
                        }
                    }
                    if (id != null) {
                        pendingScenarioStepIds.computeIfAbsent(id, key -> new HashSet<>()).addAll(declaredStepIds);
                        pendingScenarioEndStepIds.computeIfAbsent(id, key -> new HashSet<>()).addAll(declaredEndStepIds);
                    }
                    if (payload.has("edges") && payload.get("edges").isJsonArray()) {
                        JsonArray edges = payload.getAsJsonArray("edges");
                        for (JsonElement elem : edges) {
                            if (!elem.isJsonObject()) {
                                errors.add(prefix + "each edge must be an object.");
                                continue;
                            }
                            validateEdge(elem.getAsJsonObject(), declaredStepIds, declaredEndStepIds, true, prefix, errors, warnings);
                        }
                    }
                }
                case ProposedChange.ADD_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    boolean isEnd = isEndStep(payload);
                    validateStepKind(payload, prefix, errors);
                    if (!isEnd) {
                        String reqId = optText(payload, "requestId");
                        if (reqId == null || (!hasRequest(project, reqId) && !pendingRequestIds.contains(reqId))) {
                            errors.add(prefix + "unknown requestId '" + (reqId == null ? "" : reqId) + "'.");
                        }
                    }
                    String stepId = optText(payload, "id");
                    if (stepId != null && !scenarioId.isBlank()) {
                        pendingScenarioStepIds.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(stepId);
                        if (isEnd) {
                            pendingScenarioEndStepIds.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(stepId);
                        }
                    }
                    validateStepOptions(payload, prefix, errors, warnings);
                    Set<String> addedVars = new LinkedHashSet<>();
                    collectExtractorNames(payload, "extractors", addedVars);
                    collectExtractorNames(payload, "captures", addedVars);
                    if (!scenarioId.isBlank() && !addedVars.isEmpty()) {
                        pendingScenarioVars.computeIfAbsent(scenarioId, key -> new LinkedHashSet<>()).addAll(addedVars);
                        if (stepId != null) {
                            pendingScenarioStepsWithExtractors.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(stepId);
                        }
                    }
                    validateStepVariables(project, scenarioId, payload, pendingVars, pendingScenarioVars, prefix, warnings);
                }
                case ProposedChange.UPDATE_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    requireText(payload, "stepId", prefix, errors);
                    validateStepKind(payload, prefix, errors);
                    validateStepOptions(payload, prefix, errors, warnings);
                    String updatedStepId = optText(payload, "stepId");
                    String kindRaw = optText(payload, "kind");
                    if (updatedStepId != null && !scenarioId.isBlank()) {
                        if (isEndStep(payload)) {
                            pendingScenarioEndStepIds.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(updatedStepId);
                            if (hasOutgoingEdge(project, scenarioId, updatedStepId,
                                    pendingDeletedEdgeIds.getOrDefault(scenarioId, Set.of()),
                                    pendingDeletedEdgePairs.getOrDefault(scenarioId, Set.of()),
                                    pendingAddedEdgeSources.getOrDefault(scenarioId, Set.of()))) {
                                errors.add(prefix + "end step '" + updatedStepId + "' cannot have outgoing edges.");
                            }
                        } else if (kindRaw != null && "REQUEST".equalsIgnoreCase(kindRaw.trim())) {
                            Set<String> ends = pendingScenarioEndStepIds.get(scenarioId);
                            if (ends != null) {
                                ends.remove(updatedStepId);
                            }
                        }
                    }
                    Set<String> addedVars = new LinkedHashSet<>();
                    collectExtractorNames(payload, "extractors", addedVars);
                    collectExtractorNames(payload, "captures", addedVars);
                    if (!scenarioId.isBlank() && !addedVars.isEmpty()) {
                        pendingScenarioVars.computeIfAbsent(scenarioId, key -> new LinkedHashSet<>()).addAll(addedVars);
                        if (updatedStepId != null) {
                            pendingScenarioStepsWithExtractors.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(updatedStepId);
                        }
                    }
                    validateStepVariables(project, scenarioId, payload, pendingVars, pendingScenarioVars, prefix, warnings);
                }
                case ProposedChange.ADD_EDGE -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    Set<String> knownSteps = knownStepIds(project, scenarioId, pendingScenarioStepIds);
                    Set<String> endSteps = knownEndStepIds(project, scenarioId, pendingScenarioEndStepIds);
                    validateEdge(payload, knownSteps, endSteps, true, prefix, errors, warnings);
                    validateEdgeFlowWarnings(project, scenarioId, payload, pendingVars, pendingScenarioVars, pendingScenarioStepsWithExtractors, prefix, warnings);
                    String addedFrom = optText(payload, "from");
                    if (addedFrom != null && !scenarioId.isBlank()) {
                        pendingAddedEdgeSources.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(addedFrom);
                    }
                }
                case ProposedChange.UPDATE_EDGE -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    String edgeId = optText(payload, "edgeId");
                    String from = optText(payload, "from");
                    String to = optText(payload, "to");
                    if (edgeId == null && (from == null || to == null)) {
                        errors.add(prefix + "specify 'edgeId' or both 'from' and 'to' to identify the edge.");
                    }
                    Set<String> knownSteps = knownStepIds(project, scenarioId, pendingScenarioStepIds);
                    Set<String> endSteps = knownEndStepIds(project, scenarioId, pendingScenarioEndStepIds);
                    validateEdge(payload, knownSteps, endSteps, false, prefix, errors, warnings);
                    validateEdgeFlowWarnings(project, scenarioId, payload, pendingVars, pendingScenarioVars, pendingScenarioStepsWithExtractors, prefix, warnings);
                }
                case ProposedChange.DELETE_SCENARIO -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                }
                case ProposedChange.DELETE_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    requireText(payload, "stepId", prefix, errors);
                    String stepId = optText(payload, "stepId");
                    if (stepId != null && !scenarioId.isBlank()) {
                        Set<String> knownSteps = knownStepIds(project, scenarioId, pendingScenarioStepIds);
                        if (!knownSteps.isEmpty() && !knownSteps.contains(stepId)) {
                            errors.add(prefix + "unknown stepId '" + stepId + "'.");
                        }
                    }
                }
                case ProposedChange.DELETE_EDGE -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    String edgeId = optText(payload, "edgeId");
                    String from = optText(payload, "from");
                    String to = optText(payload, "to");
                    if (edgeId == null && (from == null || to == null)) {
                        errors.add(prefix + "specify 'edgeId' or both 'from' and 'to' to identify the edge.");
                    } else if (!scenarioId.isBlank()) {
                        if (edgeId != null) {
                            pendingDeletedEdgeIds.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(edgeId);
                        }
                        if (from != null && to != null) {
                            pendingDeletedEdgePairs.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(from + "->" + to);
                        }
                    }
                }
                case ProposedChange.ADD_ASSERTION -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    requireText(payload, "stepId", prefix, errors);
                    String source = optText(payload, "source");
                    if (source != null) {
                        try {
                            Assertion.Source.valueOf(source.trim().toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException ignored) {
                            errors.add(prefix + "invalid assertion source '" + source + "'.");
                        }
                    }
                    String operator = optText(payload, "operator");
                    if (operator != null) {
                        try {
                            Assertion.Operator.valueOf(operator.trim().toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException ignored) {
                            errors.add(prefix + "invalid assertion operator '" + operator + "'.");
                        }
                    }
                }
                case ProposedChange.ADD_CAPTURE -> {
                    requireText(payload, "name", prefix, errors);
                    requireText(payload, "expression", prefix, errors);
                    String capName = normalizeVarName(optText(payload, "name"));
                    String capScenario = optText(payload, "scenarioId");
                    if (!capName.isBlank()) {
                        if (capScenario != null) {
                            pendingScenarioVars.computeIfAbsent(capScenario, key -> new LinkedHashSet<>()).add(capName);
                            String capStep = optText(payload, "stepId");
                            if (capStep != null) {
                                pendingScenarioStepsWithExtractors.computeIfAbsent(capScenario, key -> new HashSet<>()).add(capStep);
                            }
                        } else {
                            pendingVars.add(capName);
                        }
                    }
                    String source = optText(payload, "source");
                    if (source != null) {
                        try {
                            Extractor.Source.valueOf(source.trim().toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException ignored) {
                            errors.add(prefix + "invalid capture source '" + source + "'.");
                        }
                    }
                }
                case ProposedChange.ADD_COMPUTED_VARIABLE -> {
                    requireText(payload, "name", prefix, errors);
                    requireText(payload, "function", prefix, errors);
                }
                case ProposedChange.SET_BODY -> {
                    String reqId = firstNonBlank(change.targetId(), optText(payload, "requestId"));
                    if (reqId.isBlank() || (!hasRequest(project, reqId) && !pendingRequestIds.contains(reqId))) {
                        errors.add(prefix + "unknown requestId '" + reqId + "'.");
                    }
                    String typeRaw = optText(payload, "bodyType");
                    BodyType bodyType = BodyType.JSON;
                    if (typeRaw != null) {
                        try {
                            bodyType = BodyType.valueOf(typeRaw.trim().toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException ignored) {
                            errors.add(prefix + "invalid bodyType '" + typeRaw + "'.");
                        }
                    }
                    String text = optText(payload, "text");
                    validateTypedBody(bodyType, text, prefix, warnings);
                }
                case ProposedChange.ADD_DATASET_ROWS -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    if (!payload.has("rows") || !payload.get("rows").isJsonArray()) {
                        errors.add(prefix + "missing 'rows' array.");
                    }
                }
                case ProposedChange.ADD_MOCK_RULE -> {
                    requireText(payload, "name", prefix, errors);
                    requireText(payload, "path", prefix, errors);
                    String method = optText(payload, "method");
                    if (method != null) {
                        validateMethod(method, prefix, errors);
                    }
                    validateDetectedBody(optText(payload, "responseBody"), prefix, warnings);
                }
                case ProposedChange.IMPORT_ITEMS -> {
                    if (!payload.has("folders") && !payload.has("requests")) {
                        warnings.add(prefix + "import preview contains no folders or requests.");
                    }
                }
                case ProposedChange.APPLY_MANIFEST_SYNC -> {
                    if (payload.has("removed") && payload.get("removed").isJsonArray()
                            && !payload.getAsJsonArray("removed").isEmpty()) {
                        warnings.add(prefix + "removed manifest endpoints are reported only and will not be deleted.");
                    }
                }
                default -> {
                }
            }

            String parentId = optText(payload, "parentId");
            if (parentId != null && !parentId.isBlank() && !pendingFolderIds.contains(parentId)) {
                if (project.findItem(parentId).isEmpty()) {
                    errors.add(prefix + "parent folder '" + parentId + "' does not exist.");
                } else if (!hasFolder(project, parentId)) {
                    errors.add(prefix + "parentId '" + parentId + "' is not a folder.");
                }
            }
        }

        return errors.isEmpty() ? Validation.ok(warnings) : Validation.invalid(errors, warnings);
    }

    private static void validateTypedBody(BodyType bodyType, String text, String prefix, List<String> warnings) {
        if (text == null || text.isBlank() || bodyType == null) {
            return;
        }
        String language = switch (bodyType) {
            case JSON -> "json";
            case XML -> "xml";
            default -> null;
        };
        if (language == null) {
            return;
        }
        List<BodyValidator.Issue> issues = BodyValidator.validate(language, text);
        if (!issues.isEmpty()) {
            warnings.add(prefix + BodyValidator.formatIssue(language, text, issues.get(0)));
        }
    }

    private static void validateDetectedBody(String text, String prefix, List<String> warnings) {
        if (text == null || text.isBlank()) {
            return;
        }
        String trimmed = text.stripLeading();
        String language = null;
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            language = "json";
        } else if (XmlPretty.looksLikeXml(trimmed)) {
            language = "xml";
        }
        if (language == null) {
            return;
        }
        List<BodyValidator.Issue> issues = BodyValidator.validate(language, text);
        if (!issues.isEmpty()) {
            warnings.add(prefix + BodyValidator.formatIssue(language, text, issues.get(0)));
        }
    }

    private static void validateMethod(String method, String prefix, List<String> errors) {
        if (method == null || method.isBlank()) {
            return;
        }
        try {
            HttpMethod.valueOf(method.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            errors.add(prefix + "invalid HTTP method '" + method + "'.");
        }
    }

    private static void validateOnFailure(String raw, String prefix, List<String> errors) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            OnFailure.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            errors.add(prefix + "invalid onFailure '" + raw + "'. Use STOP or CONTINUE.");
        }
    }

    private static void validateStepOptions(
            JsonObject step, String prefix, List<String> errors, List<String> warnings) {
        validateOnFailure(optText(step, "onFailure"), prefix, errors);
        validateNonNegativeInt(step, "delayMillis", prefix, errors);
        validateKeyValues(step, "headers", prefix, errors);
        validateKeyValues(step, "query", prefix, errors);
        validateExtractors(step, "extractors", prefix, errors);
        validateExtractors(step, "captures", prefix, errors);
        if (step.has("urlOverride") && !step.get("urlOverride").isJsonNull()
                && !(step.get("urlOverride").isJsonPrimitive()
                        && step.get("urlOverride").getAsJsonPrimitive().isString())) {
            errors.add(prefix + "field 'urlOverride' must be a string.");
        }
        validateAuth(step, prefix, errors);
        if (step.has("bodyOverride") && !step.get("bodyOverride").isJsonNull()) {
            if (!step.get("bodyOverride").isJsonObject()) {
                errors.add(prefix + "field 'bodyOverride' must be an object or null.");
                return;
            }
            JsonObject override = step.getAsJsonObject("bodyOverride");
            BodyOverride.Mode mode = null;
            String modeRaw = optText(override, "mode");
            if (modeRaw != null) {
                try {
                    mode = BodyOverride.Mode.valueOf(modeRaw.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    errors.add(prefix + "invalid bodyOverride mode '" + modeRaw + "'. Use PATCH or REPLACE.");
                }
            }
            int fieldCount = 0;
            if (override.has("fields") && !override.get("fields").isJsonNull()) {
                if (!override.get("fields").isJsonArray()) {
                    errors.add(prefix + "bodyOverride 'fields' must be an array.");
                } else {
                    for (JsonElement elem : override.getAsJsonArray("fields")) {
                        if (elem == null || !elem.isJsonObject()) {
                            errors.add(prefix + "each bodyOverride field must be an object.");
                            continue;
                        }
                        fieldCount++;
                        JsonObject field = elem.getAsJsonObject();
                        requireText(field, "path", prefix, errors);
                        String typeRaw = optText(field, "type");
                        if (typeRaw != null) {
                            try {
                                FieldOverride.ValueType.valueOf(typeRaw.trim().toUpperCase(Locale.ROOT));
                            } catch (IllegalArgumentException ignored) {
                                errors.add(prefix + "invalid field override type '" + typeRaw + "'.");
                            }
                        }
                        if (field.has("enabled") && !field.get("enabled").isJsonNull()
                                && !(field.get("enabled").isJsonPrimitive()
                                        && field.get("enabled").getAsJsonPrimitive().isBoolean())) {
                            errors.add(prefix + "bodyOverride field 'enabled' must be a boolean.");
                        }
                    }
                }
            }
            String text = optText(override, "text");
            if (mode == BodyOverride.Mode.REPLACE && text == null) {
                errors.add(prefix + "bodyOverride mode 'REPLACE' requires non-empty 'text'.");
            } else if (mode == BodyOverride.Mode.REPLACE && text != null) {
                validateDetectedBody(text, prefix + "bodyOverride ", warnings);
            } else if ((mode == BodyOverride.Mode.PATCH || (mode == null && text == null)) && fieldCount == 0) {
                warnings.add(prefix + "bodyOverride mode 'PATCH' has no fields and will not change the body.");
            }
        }
    }

    private static void validateKeyValues(JsonObject obj, String key, String prefix, List<String> errors) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return;
        }
        if (!obj.get(key).isJsonArray()) {
            errors.add(prefix + "field '" + key + "' must be an array of {key, value, enabled?} objects.");
            return;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem == null || !elem.isJsonObject()) {
                errors.add(prefix + "each entry in '" + key + "' must be an object.");
                continue;
            }
            JsonObject kv = elem.getAsJsonObject();
            String k = firstNonBlank(optText(kv, "key"), optText(kv, "name"));
            if (k.isBlank()) {
                errors.add(prefix + "entry in '" + key + "' is missing required 'key' (or 'name').");
            }
            if (kv.has("enabled") && !kv.get("enabled").isJsonNull()
                    && !(kv.get("enabled").isJsonPrimitive()
                            && kv.get("enabled").getAsJsonPrimitive().isBoolean())) {
                errors.add(prefix + "entry '" + k + "' in '" + key + "' has non-boolean 'enabled'.");
            }
        }
    }

    private static void validateAuth(JsonObject obj, String prefix, List<String> errors) {
        if (obj == null || !obj.has("auth") || obj.get("auth").isJsonNull()) {
            return;
        }
        if (!obj.get("auth").isJsonObject()) {
            errors.add(prefix + "field 'auth' must be an object or null.");
            return;
        }
        JsonObject auth = obj.getAsJsonObject("auth");
        String typeRaw = optText(auth, "type");
        if (typeRaw == null) {
            errors.add(prefix + "auth override missing required field 'type'.");
            return;
        }
        AuthType type;
        try {
            type = AuthType.valueOf(typeRaw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            errors.add(prefix + "invalid auth type '" + typeRaw + "'. Use NONE, INHERIT, BASIC, BEARER, or API_KEY.");
            return;
        }
        switch (type) {
            case BASIC -> {
                requireText(auth, "username", prefix, errors);
                requirePlaceholderOrBlank(auth, "password", prefix, errors);
            }
            case BEARER -> {
                requireText(auth, "token", prefix, errors);
                requirePlaceholderOrBlank(auth, "token", prefix, errors);
            }
            case API_KEY -> {
                requireText(auth, "keyName", prefix, errors);
                requireText(auth, "keyValue", prefix, errors);
                requirePlaceholderOrBlank(auth, "keyValue", prefix, errors);
            }
            case NONE, INHERIT -> {
            }
        }
    }

    private static void requirePlaceholderOrBlank(
            JsonObject auth, String field, String prefix, List<String> errors) {
        String value = optText(auth, field);
        if (value == null) {
            return;
        }
        if (!VariableResolver.REFERENCE.matcher(value).matches()) {
            errors.add(prefix + "auth '" + field + "' must use a ${variable} placeholder, not a literal secret.");
        }
    }

    private static boolean isEndStep(JsonObject step) {
        String raw = optText(step, "kind");
        return raw != null && "END".equalsIgnoreCase(raw.trim());
    }

    private static void validateStepKind(JsonObject step, String prefix, List<String> errors) {
        String kindRaw = optText(step, "kind");
        if (kindRaw != null) {
            try {
                Step.Kind.valueOf(kindRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                errors.add(prefix + "invalid step kind '" + kindRaw + "'. Use REQUEST or END.");
            }
        }
        String outcomeRaw = optText(step, "endOutcome");
        if (outcomeRaw != null) {
            try {
                Step.EndOutcome.valueOf(outcomeRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                errors.add(prefix + "invalid endOutcome '" + outcomeRaw + "'. Use FAIL or PASS.");
            }
        }
    }

    private static boolean hasOutgoingEdge(
            Project project,
            String scenarioId,
            String stepId,
            Set<String> deletedEdgeIds,
            Set<String> deletedEdgePairs,
            Set<String> pendingAddedSources) {
        if (pendingAddedSources.contains(stepId)) {
            return true;
        }
        return project.findItem(scenarioId)
                .filter(ScenarioItem.class::isInstance)
                .map(ScenarioItem.class::cast)
                .map(scenario -> scenario.edges().stream().anyMatch(edge ->
                        edge.from().equals(stepId)
                                && !deletedEdgeIds.contains(edge.id())
                                && !deletedEdgePairs.contains(edge.from() + "->" + edge.to())))
                .orElse(false);
    }

    private static Set<String> knownEndStepIds(
            Project project, String scenarioId, Map<String, Set<String>> pendingScenarioEndStepIds) {
        Set<String> ids = new HashSet<>();
        if (scenarioId == null || scenarioId.isBlank()) {
            return ids;
        }
        project.findItem(scenarioId)
                .filter(ScenarioItem.class::isInstance)
                .map(ScenarioItem.class::cast)
                .ifPresent(scenario -> {
                    for (Step step : scenario.steps()) {
                        if (step.isEnd()) {
                            ids.add(step.id());
                        }
                    }
                });
        Set<String> pending = pendingScenarioEndStepIds.get(scenarioId);
        if (pending != null) {
            ids.addAll(pending);
        }
        return ids;
    }

    private static void validateEdge(
            JsonObject edge,
            Set<String> knownStepIds,
            Set<String> endStepIds,
            boolean requireEndpoints,
            String prefix,
            List<String> errors,
            List<String> warnings) {
        String from = optText(edge, "from");
        String to = optText(edge, "to");
        if (requireEndpoints) {
            if (from == null) {
                errors.add(prefix + "edge missing required field 'from'.");
            }
            if (to == null) {
                errors.add(prefix + "edge missing required field 'to'.");
            }
        }
        if (from != null && !knownStepIds.contains(from)) {
            errors.add(prefix + "edge 'from' references unknown stepId '" + from + "' (ensure steps have matching explicit 'id' values).");
        }
        if (from != null && endStepIds.contains(from)) {
            errors.add(prefix + "end step '" + from + "' cannot have outgoing edges.");
        }
        if (to != null && !knownStepIds.contains(to)) {
            errors.add(prefix + "edge 'to' references unknown stepId '" + to + "' (ensure steps have matching explicit 'id' values).");
        }
        validateNonNegativeInt(edge, "maxIterations", prefix, errors);
        validateNonNegativeInt(edge, "delayMillis", prefix, errors);

        JsonObject condObj = edge.has("condition") && edge.get("condition").isJsonObject()
                ? edge.getAsJsonObject("condition")
                : edge;
        String modeRaw = optText(condObj, "mode");
        EdgeCondition.MatchMode mode = null;
        if (modeRaw != null) {
            try {
                mode = EdgeCondition.MatchMode.valueOf(modeRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                errors.add(prefix + "invalid edge condition mode '" + modeRaw + "'. Use ALWAYS, ALL, ANY, or ELSE.");
            }
        }
        if (condObj.has("rules") && condObj.get("rules").isJsonArray()) {
            JsonArray rules = condObj.getAsJsonArray("rules");
            if ((mode == EdgeCondition.MatchMode.ALWAYS || mode == EdgeCondition.MatchMode.ELSE) && !rules.isEmpty()) {
                warnings.add(prefix + "edge mode '" + mode.name() + "' ignores branch rules.");
            }
            for (JsonElement elem : rules) {
                if (elem == null || !elem.isJsonObject()) {
                    errors.add(prefix + "each branch rule must be an object.");
                    continue;
                }
                JsonObject rule = elem.getAsJsonObject();
                BranchRule.Source source = BranchRule.Source.STATUS;
                String srcRaw = optText(rule, "source");
                if (srcRaw != null) {
                    try {
                        source = BranchRule.Source.valueOf(srcRaw.trim().toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ignored) {
                        errors.add(prefix + "invalid branch rule source '" + srcRaw + "'.");
                    }
                }
                BranchRule.Operator operator = BranchRule.Operator.EQUALS;
                String opRaw = optText(rule, "operator");
                if (opRaw != null) {
                    try {
                        operator = BranchRule.Operator.valueOf(opRaw.trim().toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ignored) {
                        errors.add(prefix + "invalid branch rule operator '" + opRaw + "'.");
                    }
                }
                BranchRule sample = new BranchRule(source, optText(rule, "expression"), operator, optText(rule, "expected"));
                if (sample.needsExpression() && sample.expression().isBlank()) {
                    errors.add(prefix + "branch rule with source '" + source.name() + "' requires 'expression'.");
                }
            }
        }
    }

    private static void validateNonNegativeInt(JsonObject obj, String key, String prefix, List<String> errors) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return;
        }
        if (!obj.get(key).isJsonPrimitive() || !obj.get(key).getAsJsonPrimitive().isNumber()) {
            errors.add(prefix + "field '" + key + "' must be a non-negative integer.");
            return;
        }
        try {
            if (obj.get(key).getAsInt() < 0) {
                errors.add(prefix + "field '" + key + "' must be a non-negative integer.");
            }
        } catch (NumberFormatException ignored) {
            errors.add(prefix + "field '" + key + "' must be a non-negative integer.");
        }
    }

    private static Set<String> knownStepIds(
            Project project, String scenarioId, Map<String, Set<String>> pendingScenarioStepIds) {
        Set<String> ids = new HashSet<>();
        if (scenarioId == null || scenarioId.isBlank()) {
            return ids;
        }
        project.findItem(scenarioId)
                .filter(ScenarioItem.class::isInstance)
                .map(ScenarioItem.class::cast)
                .ifPresent(scenario -> {
                    for (Step step : scenario.steps()) {
                        ids.add(step.id());
                    }
                });
        Set<String> pending = pendingScenarioStepIds.get(scenarioId);
        if (pending != null) {
            ids.addAll(pending);
        }
        return ids;
    }

    private static void rejectSecretPayload(JsonObject payload, String prefix, List<String> errors) {
        if (isTrue(payload, "secret")) {
            errors.add(prefix + "secret values are not allowed in MCP proposals.");
        }
        rejectSecretVariables(payload, "variables", prefix, errors);
    }

    private static void rejectSecretVariables(JsonObject payload, String key, String prefix, List<String> errors) {
        if (!payload.has(key) || !payload.get(key).isJsonArray()) {
            return;
        }
        for (JsonElement elem : payload.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject() && isTrue(elem.getAsJsonObject(), "secret")) {
                errors.add(prefix + "secret variable values are not permitted in proposals. Ask the human to set secrets directly.");
                return;
            }
        }
    }

    private static void validateScenarioVariables(JsonObject payload, String prefix, List<String> errors) {
        if (payload == null || !payload.has("variables") || payload.get("variables").isJsonNull()) {
            return;
        }
        if (!payload.get("variables").isJsonArray()) {
            errors.add(prefix + "field 'variables' must be an array of {key|name, value, enabled?} objects.");
            return;
        }
        for (JsonElement elem : payload.getAsJsonArray("variables")) {
            if (elem == null || !elem.isJsonObject()) {
                errors.add(prefix + "each entry in 'variables' must be an object.");
                continue;
            }
            JsonObject v = elem.getAsJsonObject();
            String k = normalizeVarName(firstNonBlank(optText(v, "key"), optText(v, "name")));
            if (k.isBlank()) {
                errors.add(prefix + "entry in 'variables' is missing required 'key' (or 'name').");
            }
            if (v.has("enabled") && !v.get("enabled").isJsonNull()
                    && !(v.get("enabled").isJsonPrimitive()
                            && v.get("enabled").getAsJsonPrimitive().isBoolean())) {
                errors.add(prefix + "variable '" + k + "' has non-boolean 'enabled'.");
            }
        }
    }

    private static void validateExtractors(JsonObject step, String key, String prefix, List<String> errors) {
        if (step == null || !step.has(key) || step.get(key).isJsonNull()) {
            return;
        }
        if (!step.get(key).isJsonArray()) {
            errors.add(prefix + "field '" + key + "' must be an array of {name|variable, source?, expression} objects.");
            return;
        }
        for (JsonElement elem : step.getAsJsonArray(key)) {
            if (elem == null || !elem.isJsonObject()) {
                errors.add(prefix + "each entry in '" + key + "' must be an object.");
                continue;
            }
            JsonObject e = elem.getAsJsonObject();
            String name = normalizeVarName(firstNonBlank(optText(e, "name"), optText(e, "variable")));
            if (name.isBlank()) {
                errors.add(prefix + "entry in '" + key + "' is missing required 'name' (or 'variable').");
            }
            requireText(e, "expression", prefix, errors);
            String source = optText(e, "source");
            if (source != null) {
                try {
                    Extractor.Source.valueOf(source.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    errors.add(prefix + "invalid extractor source '" + source + "'.");
                }
            }
        }
    }

    private static void validateScenarioFlow(
            Project project,
            JsonObject payload,
            Set<String> pendingVars,
            Set<String> scenarioPendingVars,
            Set<String> stepsWithExtractors,
            String prefix,
            List<String> warnings) {
        Set<String> knownVars = new LinkedHashSet<>();
        collectProjectVariables(project, knownVars);
        collectRequestCaptures(project, knownVars);
        knownVars.addAll(pendingVars);
        knownVars.addAll(scenarioPendingVars);
        if (payload.has("variables") && payload.get("variables").isJsonArray()) {
            for (JsonElement elem : payload.getAsJsonArray("variables")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject v = elem.getAsJsonObject();
                    String k = normalizeVarName(firstNonBlank(optText(v, "key"), optText(v, "name")));
                    if (!k.isBlank()) {
                        knownVars.add(k);
                        if (scenarioPendingVars instanceof LinkedHashSet<String> mutable) {
                            mutable.add(k);
                        }
                    }
                }
            }
        }

        String scenarioOnFailure = firstNonBlank(optText(payload, "onFailure"), "STOP").toUpperCase(Locale.ROOT);
        Map<String, String> stepLabels = new java.util.LinkedHashMap<>();
        Map<String, String> stepOnFailure = new java.util.LinkedHashMap<>();
        Set<String> stepsWithAssertions = new HashSet<>();
        Set<String> stepsWithConditionalEdges = new HashSet<>();
        Set<String> stepsWithNonOutcomeEdges = new HashSet<>();
        Set<String> stepsWithOutcomeEdges = new HashSet<>();
        Set<String> unresolved = new LinkedHashSet<>();

        if (payload.has("steps") && payload.get("steps").isJsonArray()) {
            int idx = 0;
            for (JsonElement elem : payload.getAsJsonArray("steps")) {
                idx++;
                if (elem == null || !elem.isJsonObject()) {
                    continue;
                }
                JsonObject step = elem.getAsJsonObject();
                String stepId = firstNonBlank(optText(step, "id"), "step-" + idx);
                String label = firstNonBlank(optText(step, "name"), stepId);
                stepLabels.put(stepId, label);
                if (isEndStep(step)) {
                    stepsWithExtractors.add(stepId);
                    continue;
                }
                stepOnFailure.put(stepId, firstNonBlank(optText(step, "onFailure"), scenarioOnFailure).toUpperCase(Locale.ROOT));
                if (step.has("assertions") && step.get("assertions").isJsonArray()
                        && !step.getAsJsonArray("assertions").isEmpty()) {
                    stepsWithAssertions.add(stepId);
                }
                Set<String> stepExtracted = new LinkedHashSet<>();
                collectExtractorNames(step, "extractors", stepExtracted);
                collectExtractorNames(step, "captures", stepExtracted);
                if (!stepExtracted.isEmpty()) {
                    stepsWithExtractors.add(stepId);
                    knownVars.addAll(stepExtracted);
                    if (scenarioPendingVars instanceof LinkedHashSet<String> mutable) {
                        mutable.addAll(stepExtracted);
                    }
                }
            }
            String inheritedAuthVar = "";
            int stepIdx = 0;
            for (JsonElement elem : payload.getAsJsonArray("steps")) {
                stepIdx++;
                if (elem == null || !elem.isJsonObject()) {
                    continue;
                }
                JsonObject step = elem.getAsJsonObject();
                String stepId = firstNonBlank(optText(step, "id"), "step-" + stepIdx);
                String label = firstNonBlank(optText(step, "name"), stepId);
                if (!isEndStep(step)) {
                    String explicitAuthVar = authTokenVarFromJson(step);
                    if (step.has("auth") && step.get("auth").isJsonObject()) {
                        String typeRaw = optText(step.getAsJsonObject("auth"), "type");
                        if ("NONE".equalsIgnoreCase(typeRaw)) {
                            inheritedAuthVar = "";
                        } else if (!explicitAuthVar.isBlank()) {
                            inheritedAuthVar = explicitAuthVar;
                        }
                    }
                    String effectiveAuthVar = !inheritedAuthVar.isBlank()
                            ? inheritedAuthVar
                            : inheritedAuthTokenVar(project, optText(step, "requestId"));
                    warnTokenMismatch(project, step, label, effectiveAuthVar, prefix, warnings);
                }
                scanStepPlaceholders(step, knownVars, unresolved);
            }
        }

        if (payload.has("edges") && payload.get("edges").isJsonArray()) {
            for (JsonElement elem : payload.getAsJsonArray("edges")) {
                if (elem == null || !elem.isJsonObject()) {
                    continue;
                }
                JsonObject edge = elem.getAsJsonObject();
                String from = optText(edge, "from");
                JsonObject cond = edge.has("condition") && edge.get("condition").isJsonObject()
                        ? edge.getAsJsonObject("condition")
                        : edge;
                if (from == null) {
                    continue;
                }
                String mode = firstNonBlank(optText(cond, "mode"), "ALWAYS").toUpperCase(Locale.ROOT);
                if (!"ALWAYS".equals(mode) && !"ELSE".equals(mode)) {
                    stepsWithConditionalEdges.add(from);
                }
                if (cond.has("rules") && cond.get("rules").isJsonArray()) {
                    for (JsonElement re : cond.getAsJsonArray("rules")) {
                        if (re == null || !re.isJsonObject()) {
                            continue;
                        }
                        JsonObject rule = re.getAsJsonObject();
                        String src = firstNonBlank(optText(rule, "source"), "").toUpperCase(Locale.ROOT);
                        String expr = optText(rule, "expression");
                        if ("STEP_OUTCOME".equals(src)) {
                            stepsWithOutcomeEdges.add(from);
                        } else {
                            stepsWithNonOutcomeEdges.add(from);
                            if ("VARIABLE".equals(src) && expr != null) {
                                String varName = normalizeVarName(expr);
                                if (!varName.isBlank() && !DynamicVariables.isKnown(varName) && !knownVars.contains(varName)) {
                                    unresolved.add(varName);
                                }
                            }
                        }
                        scanPlaceholders(expr, knownVars, unresolved);
                        scanPlaceholders(optText(rule, "expected"), knownVars, unresolved);
                    }
                }
            }
        }

        for (String stepId : stepsWithConditionalEdges) {
            if (stepsWithAssertions.contains(stepId)
                    && !stepsWithOutcomeEdges.contains(stepId)
                    && "STOP".equals(stepOnFailure.getOrDefault(stepId, scenarioOnFailure))) {
                warnings.add(prefix + "step '" + stepLabels.getOrDefault(stepId, stepId)
                        + "' stops the scenario when an assertion fails, so its branches will not run for that response. "
                        + "Set onFailure to 'CONTINUE' or add a STEP_OUTCOME branch.");
            }
            if (stepsWithNonOutcomeEdges.contains(stepId) && !stepsWithExtractors.contains(stepId)) {
                warnings.add(prefix + "branching step '" + stepLabels.getOrDefault(stepId, stepId)
                        + "' has conditional outgoing edge(s) but defines no extractors/captures. "
                        + "Add extractors if the branch or following steps need values from its response.");
            }
        }

        if (!unresolved.isEmpty()) {
            warnings.add(prefix + "references undeclared or unextracted variable(s): "
                    + String.join(", ", unresolved)
                    + ". Declare them in variables[], SetVariable, or an earlier step's extractors[].");
        }
    }

    private static void validateStepVariables(
            Project project,
            String scenarioId,
            JsonObject step,
            Set<String> pendingVars,
            Map<String, Set<String>> pendingScenarioVars,
            String prefix,
            List<String> warnings) {
        Set<String> knownVars = collectScenarioKnownVars(project, scenarioId, pendingVars, pendingScenarioVars);
        collectExtractorNames(step, "extractors", knownVars);
        collectExtractorNames(step, "captures", knownVars);
        Set<String> unresolved = new LinkedHashSet<>();
        scanStepPlaceholders(step, knownVars, unresolved);
        if (!isEndStep(step)) {
            String stepLabel = firstNonBlank(optText(step, "name"), firstNonBlank(optText(step, "stepId"), optText(step, "id")));
            String effectiveAuthVar = resolveStepAuthTokenVar(project, scenarioId, step);
            warnTokenMismatch(project, step, stepLabel.isBlank() ? "step" : stepLabel, effectiveAuthVar, prefix, warnings);
        }
        if (!unresolved.isEmpty()) {
            warnings.add(prefix + "references undeclared or unextracted variable(s): "
                    + String.join(", ", unresolved)
                    + ". Declare them in variables[], SetVariable, or an earlier step's extractors[].");
        }
    }

    private static String resolveStepAuthTokenVar(Project project, String scenarioId, JsonObject step) {
        if (step.has("auth") && step.get("auth").isJsonObject()) {
            String typeRaw = optText(step.getAsJsonObject("auth"), "type");
            if ("NONE".equalsIgnoreCase(typeRaw)) {
                return "";
            }
            String explicit = authTokenVarFromJson(step);
            if (!explicit.isBlank()) {
                return explicit;
            }
        }
        if (project != null && scenarioId != null && !scenarioId.isBlank()) {
            ScenarioItem scenario = project.findItem(scenarioId)
                    .filter(ScenarioItem.class::isInstance)
                    .map(ScenarioItem.class::cast)
                    .orElse(null);
            if (scenario != null) {
                String inherited = "";
                for (Step s : scenario.steps()) {
                    if (s.auth() != null) {
                        inherited = s.auth().type() == AuthType.NONE ? "" : authTokenVarFromConfig(s.auth());
                    }
                }
                if (!inherited.isBlank()) {
                    return inherited;
                }
            }
        }
        return inheritedAuthTokenVar(project, optText(step, "requestId"));
    }

    private static String inheritedAuthTokenVar(Project project, String requestId) {
        if (project == null || requestId == null || requestId.isBlank()) {
            return "";
        }
        return Inheritance.forItem(project, requestId)
                .map(Inheritance.Effective::auth)
                .map(ProposalValidator::authTokenVarFromConfig)
                .orElse("");
    }

    private static String authTokenVarFromJson(JsonObject step) {
        if (step == null || !step.has("auth") || !step.get("auth").isJsonObject()) {
            return "";
        }
        JsonObject a = step.getAsJsonObject("auth");
        String typeRaw = optText(a, "type");
        if (typeRaw == null) {
            return "";
        }
        return switch (typeRaw.trim().toUpperCase(Locale.ROOT)) {
            case "BEARER" -> extractSingleVar(optText(a, "token"));
            case "API_KEY" -> extractSingleVar(optText(a, "keyValue"));
            case "BASIC" -> extractSingleVar(optText(a, "password"));
            default -> "";
        };
    }

    private static String authTokenVarFromConfig(AuthConfig auth) {
        if (auth == null) {
            return "";
        }
        return switch (auth.type()) {
            case BEARER -> extractSingleVar(auth.token());
            case API_KEY -> extractSingleVar(auth.keyValue());
            case BASIC -> extractSingleVar(auth.password());
            default -> "";
        };
    }

    private static String extractSingleVar(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        Matcher matcher = VariableResolver.REFERENCE.matcher(raw.trim());
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    private static void warnTokenMismatch(
            Project project,
            JsonObject step,
            String stepLabel,
            String authVar,
            String prefix,
            List<String> warnings) {
        if (authVar == null || authVar.isBlank()) {
            return;
        }
        String reqId = optText(step, "requestId");
        RequestItem request = project == null || reqId == null
                ? null
                : project.findItem(reqId)
                        .filter(RequestItem.class::isInstance)
                        .map(RequestItem.class::cast)
                        .orElse(null);
        List<KeyValue> effectiveQuery = step.has("query")
                ? readKeyValues(step, "query")
                : (request == null ? List.of() : request.query());
        List<KeyValue> effectiveHeaders = step.has("headers")
                ? readKeyValues(step, "headers")
                : (request == null ? List.of() : Inheritance.forItem(project, reqId)
                        .map(Inheritance.Effective::headers)
                        .orElse(request.headers()));
        checkTokenEntries(effectiveQuery, "query", step.has("query") ? "" : " (copied from request)",
                stepLabel, authVar, prefix, warnings);
        checkTokenEntries(effectiveHeaders, "header", step.has("headers") ? "" : " (copied from request)",
                stepLabel, authVar, prefix, warnings);
    }

    private static void checkTokenEntries(
            List<KeyValue> entries,
            String kind,
            String originNote,
            String stepLabel,
            String authVar,
            String prefix,
            List<String> warnings) {
        for (KeyValue kv : entries) {
            if (!kv.enabled() || !isTokenKey(kv.key())) {
                continue;
            }
            Matcher matcher = VariableResolver.REFERENCE.matcher(kv.value());
            while (matcher.find()) {
                String ref = matcher.group(1);
                if (!ref.isBlank()
                        && ref.toLowerCase(Locale.ROOT).contains("token")
                        && !ref.equals(authVar)) {
                    warnings.add(prefix + "step '" + stepLabel + "' auth uses '${" + authVar
                            + "}' while " + kind + " '" + kv.key() + "' uses '${" + ref + "}'"
                            + originNote + ".");
                }
            }
        }
    }

    private static boolean isTokenKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String lower = key.trim().toLowerCase(Locale.ROOT);
        return lower.equals("token")
                || lower.equals("authorization")
                || lower.equals("x-auth-token")
                || lower.endsWith("token")
                || lower.equals("apikey")
                || lower.equals("api_key");
    }

    private static List<KeyValue> readKeyValues(JsonObject obj, String key) {
        List<KeyValue> out = new ArrayList<>();
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonArray()) {
            return out;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                JsonObject kv = elem.getAsJsonObject();
                String k = firstNonBlank(optText(kv, "key"), optText(kv, "name"));
                String v = optText(kv, "value");
                boolean enabled = !kv.has("enabled") || !kv.get("enabled").isJsonPrimitive()
                        || !kv.get("enabled").getAsJsonPrimitive().isBoolean()
                        || kv.get("enabled").getAsBoolean();
                if (!k.isBlank()) {
                    out.add(new KeyValue(k, v == null ? "" : v, enabled));
                }
            }
        }
        return out;
    }

    private static void validateEdgeFlowWarnings(
            Project project,
            String scenarioId,
            JsonObject edge,
            Set<String> pendingVars,
            Map<String, Set<String>> pendingScenarioVars,
            Map<String, Set<String>> pendingScenarioStepsWithExtractors,
            String prefix,
            List<String> warnings) {
        Set<String> knownVars = collectScenarioKnownVars(project, scenarioId, pendingVars, pendingScenarioVars);
        Set<String> unresolved = new LinkedHashSet<>();
        JsonObject cond = edge.has("condition") && edge.get("condition").isJsonObject()
                ? edge.getAsJsonObject("condition")
                : edge;
        String mode = firstNonBlank(optText(cond, "mode"), "ALWAYS").toUpperCase(Locale.ROOT);
        boolean conditional = !"ALWAYS".equals(mode) && !"ELSE".equals(mode);
        boolean hasNonOutcomeRule = false;
        if (cond.has("rules") && cond.get("rules").isJsonArray()) {
            for (JsonElement re : cond.getAsJsonArray("rules")) {
                if (re == null || !re.isJsonObject()) {
                    continue;
                }
                JsonObject rule = re.getAsJsonObject();
                String src = firstNonBlank(optText(rule, "source"), "").toUpperCase(Locale.ROOT);
                String expr = optText(rule, "expression");
                if (!"STEP_OUTCOME".equals(src)) {
                    hasNonOutcomeRule = true;
                }
                if ("VARIABLE".equals(src) && expr != null) {
                    String varName = normalizeVarName(expr);
                    if (!varName.isBlank() && !DynamicVariables.isKnown(varName) && !knownVars.contains(varName)) {
                        unresolved.add(varName);
                    }
                }
                scanPlaceholders(expr, knownVars, unresolved);
                scanPlaceholders(optText(rule, "expected"), knownVars, unresolved);
            }
        }
        String from = optText(edge, "from");
        if (conditional && hasNonOutcomeRule && from != null) {
            boolean hasExtractors = pendingScenarioStepsWithExtractors
                    .getOrDefault(scenarioId, Set.of())
                    .contains(from);
            String label = from;
            if (project != null && scenarioId != null && !scenarioId.isBlank()) {
                var found = project.findItem(scenarioId).filter(ScenarioItem.class::isInstance).map(ScenarioItem.class::cast);
                if (found.isPresent()) {
                    for (Step step : found.get().steps()) {
                        if (step.id().equals(from)) {
                            label = firstNonBlank(step.name(), step.id());
                            if (step.isEnd() || !step.extractors().isEmpty()) {
                                hasExtractors = true;
                            }
                            break;
                        }
                    }
                }
            }
            if (!hasExtractors) {
                warnings.add(prefix + "branching step '" + label
                        + "' has conditional outgoing edge(s) but defines no extractors/captures. "
                        + "Add extractors if the branch or following steps need values from its response.");
            }
        }
        if (!unresolved.isEmpty()) {
            warnings.add(prefix + "references undeclared or unextracted variable(s): "
                    + String.join(", ", unresolved)
                    + ". Declare them in variables[], SetVariable, or an earlier step's extractors[].");
        }
    }

    private static Set<String> collectScenarioKnownVars(
            Project project,
            String scenarioId,
            Set<String> pendingVars,
            Map<String, Set<String>> pendingScenarioVars) {
        Set<String> knownVars = new LinkedHashSet<>();
        collectProjectVariables(project, knownVars);
        collectRequestCaptures(project, knownVars);
        knownVars.addAll(pendingVars);
        if (scenarioId != null && !scenarioId.isBlank()) {
            knownVars.addAll(pendingScenarioVars.getOrDefault(scenarioId, Set.of()));
            if (project != null) {
                project.findItem(scenarioId)
                        .filter(ScenarioItem.class::isInstance)
                        .map(ScenarioItem.class::cast)
                        .ifPresent(scenario -> {
                            for (io.github.itech_mm.apiro.model.Variable v : scenario.variables()) {
                                if (v.enabled() && !v.key().isBlank()) {
                                    knownVars.add(v.key());
                                }
                            }
                            for (Step step : scenario.steps()) {
                                for (Extractor ex : step.extractors()) {
                                    if (!ex.variable().isBlank()) {
                                        knownVars.add(ex.variable());
                                    }
                                }
                            }
                        });
            }
        }
        return knownVars;
    }

    private static void collectRequestCaptures(Project project, Set<String> out) {
        if (project == null) {
            return;
        }
        collectItemCaptures(project.items(), out);
    }

    private static void collectItemCaptures(List<io.github.itech_mm.apiro.model.ProjectItem> items, Set<String> out) {
        if (items == null) {
            return;
        }
        for (io.github.itech_mm.apiro.model.ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                for (io.github.itech_mm.apiro.model.Capture capture : req.captures()) {
                    if (capture.enabled() && !capture.name().isBlank()) {
                        out.add(capture.name());
                    }
                }
            } else if (item instanceof io.github.itech_mm.apiro.model.Folder folder) {
                collectItemCaptures(folder.items(), out);
            }
        }
    }

    private static void scanStepPlaceholders(JsonObject step, Set<String> knownVars, Set<String> unresolved) {
        scanPlaceholders(optText(step, "urlOverride"), knownVars, unresolved);
        scanKeyValuePlaceholders(step, "query", knownVars, unresolved);
        scanKeyValuePlaceholders(step, "headers", knownVars, unresolved);
        if (step.has("bodyOverride") && step.get("bodyOverride").isJsonObject()) {
            JsonObject bo = step.getAsJsonObject("bodyOverride");
            scanPlaceholders(optText(bo, "text"), knownVars, unresolved);
            if (bo.has("fields") && bo.get("fields").isJsonArray()) {
                for (JsonElement fe : bo.getAsJsonArray("fields")) {
                    if (fe != null && fe.isJsonObject()) {
                        scanPlaceholders(optText(fe.getAsJsonObject(), "value"), knownVars, unresolved);
                    }
                }
            }
        }
        if (step.has("auth") && step.get("auth").isJsonObject()) {
            JsonObject a = step.getAsJsonObject("auth");
            scanPlaceholders(optText(a, "username"), knownVars, unresolved);
            scanPlaceholders(optText(a, "password"), knownVars, unresolved);
            scanPlaceholders(optText(a, "token"), knownVars, unresolved);
            scanPlaceholders(optText(a, "keyName"), knownVars, unresolved);
            scanPlaceholders(optText(a, "keyValue"), knownVars, unresolved);
        }
    }

    private static void collectProjectVariables(Project project, Set<String> out) {
        if (project == null) {
            return;
        }
        for (io.github.itech_mm.apiro.model.Variable v : project.variables()) {
            if (v.enabled() && !v.key().isBlank()) {
                out.add(v.key());
            }
        }
        for (io.github.itech_mm.apiro.model.Environment env : project.environments()) {
            for (io.github.itech_mm.apiro.model.Variable v : env.variables()) {
                if (v.enabled() && !v.key().isBlank()) {
                    out.add(v.key());
                }
            }
        }
        collectFolderVariables(project.items(), out);
    }

    private static void collectFolderVariables(List<io.github.itech_mm.apiro.model.ProjectItem> items, Set<String> out) {
        if (items == null) {
            return;
        }
        for (io.github.itech_mm.apiro.model.ProjectItem item : items) {
            if (item instanceof io.github.itech_mm.apiro.model.Folder folder) {
                for (io.github.itech_mm.apiro.model.Variable v : folder.variables()) {
                    if (v.enabled() && !v.key().isBlank()) {
                        out.add(v.key());
                    }
                }
                collectFolderVariables(folder.items(), out);
            }
        }
    }

    private static void collectExtractorNames(JsonObject step, String key, Set<String> out) {
        if (step == null || !step.has(key) || !step.get(key).isJsonArray()) {
            return;
        }
        for (JsonElement elem : step.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                JsonObject e = elem.getAsJsonObject();
                String name = normalizeVarName(firstNonBlank(optText(e, "name"), optText(e, "variable")));
                if (!name.isBlank()) {
                    out.add(name);
                }
            }
        }
    }

    private static void scanKeyValuePlaceholders(JsonObject obj, String key, Set<String> known, Set<String> unresolved) {
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonArray()) {
            return;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                scanPlaceholders(optText(elem.getAsJsonObject(), "value"), known, unresolved);
            }
        }
    }

    private static void scanPlaceholders(String text, Set<String> known, Set<String> unresolved) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher matcher = VariableResolver.REFERENCE.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!name.isBlank() && !DynamicVariables.isKnown(name) && !known.contains(name)) {
                unresolved.add(name);
            }
        }
    }

    private static String normalizeVarName(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("${") && trimmed.endsWith("}") && trimmed.length() > 3) {
            return trimmed.substring(2, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private static boolean hasFolder(Project project, String id) {
        return project.findItem(id).filter(Folder.class::isInstance).isPresent();
    }

    private static boolean isInvalidFolderMove(Project project, String itemId, String parentId) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        if (itemId.equals(parentId)) {
            return true;
        }
        return project.findItem(itemId)
                .filter(Folder.class::isInstance)
                .map(Folder.class::cast)
                .map(folder -> folder.find(parentId).isPresent())
                .orElse(false);
    }

    private static boolean hasRequest(Project project, String id) {
        return project.findItem(id).filter(RequestItem.class::isInstance).isPresent();
    }

    private static boolean hasScenario(Project project, String id) {
        return project.findItem(id).filter(ScenarioItem.class::isInstance).isPresent();
    }

    private static void requireText(JsonObject obj, String key, String prefix, List<String> errors) {
        String val = optText(obj, key);
        if (val == null || val.isBlank()) {
            errors.add(prefix + "missing required field '" + key + "'.");
        }
    }

    private static String optText(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = obj.get(key).getAsString();
        return value.isBlank() ? null : value.trim();
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        return b == null ? "" : b.trim();
    }

    private static boolean isTrue(JsonObject obj, String key) {
        return obj != null && obj.has(key) && obj.get(key).isJsonPrimitive()
                && obj.get(key).getAsJsonPrimitive().isBoolean()
                && obj.get(key).getAsBoolean();
    }
}
