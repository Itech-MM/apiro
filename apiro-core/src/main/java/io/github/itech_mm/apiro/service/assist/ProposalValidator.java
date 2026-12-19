package io.github.itech_mm.apiro.service.assist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.repository.ProjectJson;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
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

        for (int i = 0; i < changes.size(); i++) {
            ProposedChange change = changes.get(i);
            String prefix = "Change #" + (i + 1) + " (" + change.type() + "): ";
            if (change.type().isBlank()) {
                errors.add(prefix + "missing change type.");
                continue;
            }
            if (change.type().toLowerCase(Locale.ROOT).contains("delete")
                    || change.type().toLowerCase(Locale.ROOT).contains("remove")) {
                errors.add(prefix + "delete operations are not permitted in proposals. Ask a human to delete in Apiro.");
                continue;
            }
            if (!ProposedChange.ALLOWED_TYPES.contains(change.type())) {
                errors.add(prefix + "unsupported proposal change type.");
                continue;
            }

            JsonObject payload = change.payload();
            switch (change.type()) {
                case ProposedChange.CREATE_FOLDER -> {
                    requireText(payload, "name", prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingFolderIds.add(id);
                    }
                }
                case ProposedChange.CREATE_REQUEST -> {
                    requireText(payload, "name", prefix, errors);
                    requireText(payload, "url", prefix, errors);
                    validateMethod(optText(payload, "method"), prefix, errors);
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
                    rejectSecretPayload(payload, prefix, errors);
                }
                case ProposedChange.CREATE_ENVIRONMENT -> {
                    requireText(payload, "name", prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                }
                case ProposedChange.SET_VARIABLE -> {
                    requireText(payload, "key", prefix, errors);
                    if (isTrue(payload, "secret")) {
                        errors.add(prefix + "secret variables cannot be set by MCP proposals. Ask the human to run 'apiro var set --secret' or edit in the desktop app.");
                    }
                }
                case ProposedChange.CREATE_SCENARIO -> {
                    requireText(payload, "name", prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingScenarioIds.add(id);
                    }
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
                            String stepReq = optText(step, "requestId");
                            if (stepReq == null || (!hasRequest(project, stepReq) && !pendingRequestIds.contains(stepReq))) {
                                errors.add(prefix + "step references unknown requestId '" + (stepReq == null ? "" : stepReq) + "'.");
                            }
                        }
                    }
                }
                case ProposedChange.ADD_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    String reqId = optText(payload, "requestId");
                    if (reqId == null || (!hasRequest(project, reqId) && !pendingRequestIds.contains(reqId))) {
                        errors.add(prefix + "unknown requestId '" + (reqId == null ? "" : reqId) + "'.");
                    }
                }
                case ProposedChange.UPDATE_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    requireText(payload, "stepId", prefix, errors);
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
                    if (bodyType == BodyType.JSON && text != null && !text.isBlank()) {
                        try {
                            JsonParser.parseString(text);
                        } catch (JsonParseException error) {
                            warnings.add(prefix + "body text is not valid JSON yet (" + error.getMessage() + ").");
                        }
                    }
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
            if (parentId != null && !parentId.isBlank()
                    && project.findItem(parentId).isEmpty()
                    && !pendingFolderIds.contains(parentId)) {
                errors.add(prefix + "parent folder '" + parentId + "' does not exist.");
            }
        }

        return errors.isEmpty() ? Validation.ok(warnings) : Validation.invalid(errors, warnings);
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
