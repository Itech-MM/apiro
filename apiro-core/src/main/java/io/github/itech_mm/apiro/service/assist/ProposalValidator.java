package io.github.itech_mm.apiro.service.assist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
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
                    validateKeyValues(payload, "headers", prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingFolderIds.add(id);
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
                    requireText(payload, "key", prefix, errors);
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (!scenarioId.isBlank() && !hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId)) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    if (isTrue(payload, "secret")) {
                        errors.add(prefix + "secret variables cannot be set by MCP proposals. Ask the human to run 'apiro var set --secret' or edit in the desktop app.");
                    }
                }
                case ProposedChange.CREATE_SCENARIO -> {
                    requireText(payload, "name", prefix, errors);
                    validateOnFailure(optText(payload, "onFailure"), prefix, errors);
                    rejectSecretVariables(payload, "variables", prefix, errors);
                    String id = optText(payload, "id");
                    if (id != null) {
                        pendingScenarioIds.add(id);
                    }
                    Set<String> declaredStepIds = new HashSet<>();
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
                            String stepReq = optText(step, "requestId");
                            if (stepReq == null || (!hasRequest(project, stepReq) && !pendingRequestIds.contains(stepReq))) {
                                errors.add(prefix + "step references unknown requestId '" + (stepReq == null ? "" : stepReq) + "'.");
                            }
                            validateStepOptions(step, prefix, errors, warnings);
                        }
                    }
                    if (id != null) {
                        pendingScenarioStepIds.computeIfAbsent(id, key -> new HashSet<>()).addAll(declaredStepIds);
                    }
                    if (payload.has("edges") && payload.get("edges").isJsonArray()) {
                        JsonArray edges = payload.getAsJsonArray("edges");
                        for (JsonElement elem : edges) {
                            if (!elem.isJsonObject()) {
                                errors.add(prefix + "each edge must be an object.");
                                continue;
                            }
                            validateEdge(elem.getAsJsonObject(), declaredStepIds, true, prefix, errors, warnings);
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
                    String stepId = optText(payload, "id");
                    if (stepId != null && !scenarioId.isBlank()) {
                        pendingScenarioStepIds.computeIfAbsent(scenarioId, key -> new HashSet<>()).add(stepId);
                    }
                    validateStepOptions(payload, prefix, errors, warnings);
                }
                case ProposedChange.UPDATE_SCENARIO_STEP -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    requireText(payload, "stepId", prefix, errors);
                    validateStepOptions(payload, prefix, errors, warnings);
                }
                case ProposedChange.ADD_EDGE -> {
                    String scenarioId = firstNonBlank(change.targetId(), optText(payload, "scenarioId"));
                    if (scenarioId.isBlank() || (!hasScenario(project, scenarioId) && !pendingScenarioIds.contains(scenarioId))) {
                        errors.add(prefix + "unknown scenarioId '" + scenarioId + "'.");
                    }
                    Set<String> knownSteps = knownStepIds(project, scenarioId, pendingScenarioStepIds);
                    validateEdge(payload, knownSteps, true, prefix, errors, warnings);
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
                    validateEdge(payload, knownSteps, false, prefix, errors, warnings);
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
            if (parentId != null && !parentId.isBlank()
                    && project.findItem(parentId).isEmpty()
                    && !pendingFolderIds.contains(parentId)) {
                errors.add(prefix + "parent folder '" + parentId + "' does not exist.");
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

    private static void validateEdge(
            JsonObject edge,
            Set<String> knownStepIds,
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
