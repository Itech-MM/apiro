package io.github.itech_mm.apiro.service.assist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.scenario.ScenarioEdit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure, non-destructive applier that transforms an immutable Project copy using selected ProposedChanges.
 */
public final class ProposalApplier {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private ProposalApplier() {
    }

    public static Project applyAll(Project base, List<ProposedChange> changes) {
        Project next = base;
        if (changes == null) {
            return next;
        }
        for (ProposedChange change : changes) {
            next = applyOne(next, change);
        }
        return next;
    }

    public static Project applySelected(Project base, List<ProposedChange> changes, Set<String> acceptedIds) {
        Project next = base;
        if (changes == null || acceptedIds == null || acceptedIds.isEmpty()) {
            return next;
        }
        for (ProposedChange change : changes) {
            if (acceptedIds.contains(change.id())) {
                next = applyOne(next, change);
            }
        }
        return next;
    }

    public static String previewDiffJson(ProposalSet set, Set<String> selectedIds) {
        JsonObject doc = new JsonObject();
        doc.addProperty("proposalId", set.id());
        doc.addProperty("project", set.project());
        doc.addProperty("title", set.title());
        doc.addProperty("status", set.status().name());
        if (!set.rationale().isBlank()) {
            doc.addProperty("rationale", set.rationale());
        }
        JsonArray arr = new JsonArray();
        for (ProposedChange change : set.changes()) {
            if (selectedIds != null && !selectedIds.isEmpty() && !selectedIds.contains(change.id())) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", change.id());
            item.addProperty("type", change.type());
            item.addProperty("summary", change.summary());
            if (!change.targetId().isBlank()) {
                item.addProperty("targetId", change.targetId());
            }
            item.add("payload", change.payload());
            arr.add(item);
        }
        doc.add("changes", arr);
        return GSON.toJson(doc);
    }

    private static Project applyOne(Project project, ProposedChange change) {
        JsonObject p = change.payload();
        return switch (change.type()) {
            case ProposedChange.CREATE_FOLDER -> {
                Folder folder = new Folder(
                        opt(p, "id"),
                        str(p, "name", "New Folder"),
                        p.has("auth") ? parseAuth(p) : null,
                        keyValues(p, "headers"),
                        variables(p, "variables"),
                        null,
                        List.of(),
                        List.of());
                yield ProjectTree.withAdded(project, opt(p, "parentId"), folder);
            }
            case ProposedChange.UPDATE_FOLDER -> {
                String folderId = first(change.targetId(), opt(p, "folderId"));
                Optional<ProjectItem> existing = project.findItem(folderId);
                if (existing.isEmpty() || !(existing.get() instanceof Folder folder)) {
                    yield project;
                }
                Folder updated = new Folder(
                        folder.id(),
                        opt(p, "name") == null ? folder.name() : opt(p, "name"),
                        p.has("auth") ? parseAuth(p) : folder.auth(),
                        p.has("headers") ? keyValues(p, "headers") : folder.headers(),
                        p.has("variables") ? variables(p, "variables") : folder.variables(),
                        folder.settings(),
                        folder.items(),
                        folder.computed(),
                        folder.prerequisites());
                Project next = ProjectTree.withFolder(project, updated);
                if (p.has("parentId")) {
                    String nextParent = opt(p, "parentId");
                    next = ProjectTree.withMoved(next, folder.id(), nextParent == null ? "" : nextParent, "", false);
                }
                yield next;
            }
            case ProposedChange.MOVE_ITEM -> {
                String itemId = first(change.targetId(), opt(p, "itemId"));
                if (project.findItem(itemId).isEmpty()) {
                    yield project;
                }
                String nextParent = opt(p, "parentId");
                yield ProjectTree.withMoved(project, itemId, nextParent == null ? "" : nextParent, "", false);
            }
            case ProposedChange.CREATE_REQUEST -> {
                RequestItem req = new RequestItem(
                        opt(p, "id"),
                        str(p, "name", "New Request"),
                        parseMethod(opt(p, "method"), HttpMethod.GET),
                        str(p, "url", ""),
                        keyValues(p, "query"),
                        keyValues(p, "headers"),
                        null,
                        parseBody(p),
                        null);
                yield ProjectTree.withAdded(project, opt(p, "parentId"), req);
            }
            case ProposedChange.UPDATE_REQUEST -> {
                String id = first(change.targetId(), opt(p, "requestId"));
                Optional<ProjectItem> existing = project.findItem(id);
                if (existing.isEmpty() || !(existing.get() instanceof RequestItem req)) {
                    yield project;
                }
                RequestItem updated = new RequestItem(
                        req.id(),
                        opt(p, "name") == null ? req.name() : opt(p, "name"),
                        opt(p, "method") == null ? req.method() : parseMethod(opt(p, "method"), req.method()),
                        opt(p, "url") == null ? req.url() : opt(p, "url"),
                        p.has("query") ? keyValues(p, "query") : req.query(),
                        p.has("headers") ? keyValues(p, "headers") : req.headers(),
                        req.auth(),
                        p.has("body") || p.has("bodyType") ? parseBody(p) : req.body(),
                        req.settings(),
                        req.manifestEndpointId(),
                        req.imported(),
                        req.computed(),
                        req.captures(),
                        req.prerequisites());
                yield ProjectTree.withRequest(project, updated);
            }
            case ProposedChange.CREATE_ENVIRONMENT -> {
                Environment env = Environment.of(str(p, "name", "new-env"), variables(p, "variables"));
                List<Environment> next = new ArrayList<>(project.environments());
                next.add(env);
                yield project.withEnvironments(next);
            }
            case ProposedChange.SET_VARIABLE -> {
                String key = normalizeVarName(first(opt(p, "key"), opt(p, "name")));
                if (key.isBlank()) {
                    yield project;
                }
                String value = str(p, "value", "");
                String scenarioRef = first(change.targetId(), opt(p, "scenarioId"));
                String envRef = opt(p, "environment");
                Variable nextVar = Variable.of(key, value);
                if (scenarioRef != null && !scenarioRef.isBlank()) {
                    Optional<ProjectItem> existing = project.findItem(scenarioRef);
                    ScenarioItem scenario = existing.isPresent() && existing.get() instanceof ScenarioItem found
                            ? found
                            : findScenarioByName(project.items(), scenarioRef).orElse(null);
                    if (scenario != null) {
                        yield ProjectTree.withScenario(project, new ScenarioItem(
                                scenario.id(),
                                scenario.name(),
                                upsertVar(scenario.variables(), nextVar),
                                scenario.steps(),
                                scenario.edges(),
                                scenario.onFailure(),
                                scenario.dataset()));
                    }
                    yield project;
                }
                if (envRef != null && !envRef.isBlank()) {
                    List<Environment> envs = new ArrayList<>();
                    for (Environment env : project.environments()) {
                        if (env.id().equals(envRef) || env.name().equalsIgnoreCase(envRef)) {
                            envs.add(env.withVariables(upsertVar(env.variables(), nextVar)));
                        } else {
                            envs.add(env);
                        }
                    }
                    yield project.withEnvironments(envs);
                }
                yield project.withVariables(upsertVar(project.variables(), nextVar));
            }
            case ProposedChange.CREATE_SCENARIO -> {
                List<Step> steps = new ArrayList<>();
                if (p.has("steps") && p.get("steps").isJsonArray()) {
                    for (JsonElement elem : p.getAsJsonArray("steps")) {
                        if (elem != null && elem.isJsonObject()) {
                            steps.add(parseStep(project, elem.getAsJsonObject()));
                        }
                    }
                }
                List<Edge> edges = new ArrayList<>();
                if (p.has("edges") && p.get("edges").isJsonArray()) {
                    for (JsonElement elem : p.getAsJsonArray("edges")) {
                        if (elem != null && elem.isJsonObject()) {
                            edges.add(parseEdge(elem.getAsJsonObject()));
                        }
                    }
                }
                OnFailure onFailure = parseEnum(OnFailure.class, opt(p, "onFailure"), OnFailure.STOP);
                ScenarioItem scenario = new ScenarioItem(
                        opt(p, "id"),
                        str(p, "name", "New Scenario"),
                        variables(p, "variables"),
                        steps,
                        edges,
                        onFailure,
                        null);
                yield ProjectTree.withAdded(project, opt(p, "parentId"), scenario);
            }
            case ProposedChange.ADD_SCENARIO_STEP -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                List<Step> steps = new ArrayList<>(scenario.steps());
                steps.add(parseStep(project, p));
                yield ProjectTree.withScenario(project, new ScenarioItem(
                        scenario.id(), scenario.name(), scenario.variables(), steps, scenario.edges(),
                        scenario.onFailure(), scenario.dataset()));
            }
            case ProposedChange.UPDATE_SCENARIO_STEP -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                String stepId = str(p, "stepId", "");
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                List<Step> steps = new ArrayList<>();
                for (Step step : scenario.steps()) {
                    if (step.id().equals(stepId)) {
                        Step.Kind nextKind = opt(p, "kind") == null
                                ? step.kind()
                                : parseEnum(Step.Kind.class, opt(p, "kind"), step.kind());
                        double nextX = p.has("x") ? doubleVal(p, "x", step.x()) : step.x();
                        double nextY = p.has("y") ? doubleVal(p, "y", step.y()) : step.y();
                        if (nextKind == Step.Kind.END) {
                            Step.EndOutcome nextOutcome = opt(p, "endOutcome") == null
                                    ? step.endOutcome()
                                    : parseEnum(Step.EndOutcome.class, opt(p, "endOutcome"), Step.EndOutcome.FAIL);
                            String nextMessage = opt(p, "endMessage") == null ? step.endMessage() : opt(p, "endMessage");
                            String nextName = opt(p, "name") == null ? step.name() : opt(p, "name");
                            steps.add(Step.end(step.id(), nextName, nextOutcome, nextMessage, nextX, nextY));
                        } else {
                            steps.add(new Step(
                                    step.id(),
                                    opt(p, "requestId") == null ? step.requestId() : opt(p, "requestId"),
                                    opt(p, "name") == null ? step.name() : opt(p, "name"),
                                    step.extractors(),
                                    step.assertions(),
                                    p.has("headers") ? keyValues(p, "headers") : step.headers(),
                                    p.has("query") ? keyValues(p, "query") : step.query(),
                                    p.has("urlOverride") ? str(p, "urlOverride", "") : step.urlOverride(),
                                    p.has("delayMillis") ? intVal(p, "delayMillis", step.delayMillis()) : step.delayMillis(),
                                    opt(p, "onFailure") == null ? step.onFailure() : parseEnum(OnFailure.class, opt(p, "onFailure"), step.onFailure()),
                                    nextX,
                                    nextY,
                                    p.has("bodyOverride") ? parseBodyOverride(p) : step.bodyOverride(),
                                    p.has("auth") ? parseAuth(p) : step.auth()));
                        }
                    } else {
                        steps.add(step);
                    }
                }
                yield ProjectTree.withScenario(project, new ScenarioItem(
                        scenario.id(), scenario.name(), scenario.variables(), steps, scenario.edges(),
                        scenario.onFailure(), scenario.dataset()));
            }
            case ProposedChange.ADD_EDGE -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                List<Edge> edges = new ArrayList<>(scenario.edges());
                edges.add(parseEdge(p));
                yield ProjectTree.withScenario(project, new ScenarioItem(
                        scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                        scenario.onFailure(), scenario.dataset()));
            }
            case ProposedChange.UPDATE_EDGE -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                String edgeId = opt(p, "edgeId");
                String matchFrom = opt(p, "from");
                String matchTo = opt(p, "to");
                boolean hasConditionUpdate = (p.has("condition") && p.get("condition").isJsonObject())
                        || p.has("mode") || p.has("rules");
                List<Edge> edges = new ArrayList<>();
                for (Edge edge : scenario.edges()) {
                    boolean matches = edgeId != null
                            ? edge.id().equals(edgeId)
                            : (matchFrom != null && matchTo != null
                                    && edge.from().equals(matchFrom) && edge.to().equals(matchTo));
                    if (matches) {
                        edges.add(new Edge(
                                edge.id(),
                                matchFrom == null ? edge.from() : matchFrom,
                                matchTo == null ? edge.to() : matchTo,
                                hasConditionUpdate ? parseEdgeCondition(p) : edge.condition(),
                                p.has("label") ? str(p, "label", "") : edge.label(),
                                p.has("maxIterations") ? intVal(p, "maxIterations", edge.maxIterations()) : edge.maxIterations(),
                                p.has("delayMillis") ? intVal(p, "delayMillis", edge.delayMillis()) : edge.delayMillis()));
                    } else {
                        edges.add(edge);
                    }
                }
                yield ProjectTree.withScenario(project, new ScenarioItem(
                        scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                        scenario.onFailure(), scenario.dataset()));
            }
            case ProposedChange.DELETE_SCENARIO -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem)) {
                    yield project;
                }
                yield ProjectTree.without(project, scenarioId);
            }
            case ProposedChange.DELETE_SCENARIO_STEP -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                String stepId = str(p, "stepId", "");
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                yield ProjectTree.withScenario(project, ScenarioEdit.withoutStep(scenario, stepId));
            }
            case ProposedChange.DELETE_EDGE -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                Optional<ProjectItem> existing = project.findItem(scenarioId);
                if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
                    yield project;
                }
                String edgeId = opt(p, "edgeId");
                if (edgeId != null) {
                    yield ProjectTree.withScenario(project, ScenarioEdit.withoutEdge(scenario, edgeId));
                }
                String matchFrom = opt(p, "from");
                String matchTo = opt(p, "to");
                if (matchFrom == null || matchTo == null) {
                    yield project;
                }
                List<Edge> edges = new ArrayList<>(scenario.edges());
                if (!edges.removeIf(edge -> edge.from().equals(matchFrom) && edge.to().equals(matchTo))) {
                    yield project;
                }
                yield ProjectTree.withScenario(project, new ScenarioItem(
                        scenario.id(), scenario.name(), scenario.variables(), scenario.steps(), edges,
                        scenario.onFailure(), scenario.dataset()));
            }
            case ProposedChange.ADD_ASSERTION -> {
                String scenarioId = first(change.targetId(), opt(p, "scenarioId"));
                String stepId = str(p, "stepId", "");
                Assertion assertion = parseAssertion(p);
                yield updateScenarioStep(project, scenarioId, stepId, step -> {
                    List<Assertion> next = new ArrayList<>(step.assertions());
                    next.add(assertion);
                    if (step.isEnd()) {
                        return step;
                    }
                    return new Step(step.id(), step.requestId(), step.name(), step.extractors(), next,
                            step.headers(), step.query(), step.urlOverride(), step.delayMillis(),
                            step.onFailure(), step.x(), step.y(), step.bodyOverride(), step.auth());
                });
            }
            case ProposedChange.ADD_CAPTURE -> {
                String target = first(change.targetId(), opt(p, "requestId"));
                Optional<ProjectItem> existing = target.isBlank() ? Optional.empty() : project.findItem(target);
                Extractor.Source source = parseEnum(Extractor.Source.class, opt(p, "source"), Extractor.Source.JSON_PATH);
                if (existing.isPresent() && existing.get() instanceof RequestItem req) {
                    List<Capture> next = new ArrayList<>(req.captures());
                    next.add(Capture.of(str(p, "name", "var"), source, str(p, "expression", "")));
                    yield ProjectTree.withRequest(project, req.withCaptures(next));
                }
                String scenarioId = opt(p, "scenarioId");
                String stepId = opt(p, "stepId");
                if (scenarioId != null && stepId != null) {
                    Extractor extractor = new Extractor(str(p, "name", "var"), source, str(p, "expression", ""));
                    yield updateScenarioStep(project, scenarioId, stepId, step -> {
                        List<Extractor> next = new ArrayList<>(step.extractors());
                        next.add(extractor);
                        if (step.isEnd()) {
                            return step;
                        }
                        return new Step(step.id(), step.requestId(), step.name(), next, step.assertions(),
                                step.headers(), step.query(), step.urlOverride(), step.delayMillis(),
                                step.onFailure(), step.x(), step.y(), step.bodyOverride(), step.auth());
                    });
                }
                yield project;
            }
            case ProposedChange.ADD_COMPUTED_VARIABLE -> {
                Map<String, String> inputs = new LinkedHashMap<>();
                if (p.has("inputs") && p.get("inputs").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> entry : p.getAsJsonObject("inputs").entrySet()) {
                        if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                            inputs.put(entry.getKey(), entry.getValue().getAsString());
                        }
                    }
                }
                ComputedVariable computed = ComputedVariable.of(
                        str(p, "name", "computed"), str(p, "function", "template"), inputs);
                List<ComputedVariable> next = new ArrayList<>(project.computed());
                next.add(computed);
                yield project.withComputed(next);
            }
            case ProposedChange.SET_BODY -> {
                String reqId = first(change.targetId(), opt(p, "requestId"));
                Optional<ProjectItem> existing = project.findItem(reqId);
                if (existing.isEmpty() || !(existing.get() instanceof RequestItem req)) {
                    yield project;
                }
                BodyType type = parseEnum(BodyType.class, opt(p, "bodyType"), BodyType.JSON);
                yield ProjectTree.withRequest(project, req.withBody(RequestBody.of(type, str(p, "text", ""))));
            }
            case ProposedChange.ADD_MOCK_RULE -> {
                HttpMethod method = opt(p, "method") == null ? null : parseMethod(opt(p, "method"), null);
                int status = p.has("status") && p.get("status").isJsonPrimitive() ? p.get("status").getAsInt() : 200;
                String responseBody = str(p, "responseBody", "{}");
                MockRule rule = new MockRule(
                        opt(p, "id"),
                        str(p, "name", "Mock Rule"),
                        true,
                        p.has("priority") && p.get("priority").isJsonPrimitive() ? p.get("priority").getAsInt() : 10,
                        MockRule.Source.MANUAL,
                        "",
                        MockMatch.of(method, str(p, "path", "/")),
                        List.of(MockResponse.of(status, responseBody)),
                        "",
                        false);
                List<MockRule> mocks = new ArrayList<>(project.mocks());
                mocks.add(rule);
                yield project.withMocks(mocks);
            }
            case ProposedChange.IMPORT_ITEMS -> applyImportItems(project, p);
            case ProposedChange.APPLY_MANIFEST_SYNC -> applyManifestSync(project, p);
            default -> project;
        };
    }

    private static Project applyImportItems(Project project, JsonObject payload) {
        Project next = project;
        if (payload.has("folders") && payload.get("folders").isJsonArray()) {
            for (JsonElement elem : payload.getAsJsonArray("folders")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject f = elem.getAsJsonObject();
                    List<ProjectItem> children = new ArrayList<>();
                    if (f.has("requests") && f.get("requests").isJsonArray()) {
                        for (JsonElement re : f.getAsJsonArray("requests")) {
                            if (re != null && re.isJsonObject()) {
                                children.add(requestFromJson(re.getAsJsonObject()));
                            }
                        }
                    }
                    Folder folder = new Folder(
                            opt(f, "id"), str(f, "name", "Imported"), null, List.of(), List.of(),
                            null, children, List.of());
                    next = ProjectTree.withAdded(next, "", folder);
                }
            }
        }
        if (payload.has("requests") && payload.get("requests").isJsonArray()) {
            for (JsonElement re : payload.getAsJsonArray("requests")) {
                if (re != null && re.isJsonObject()) {
                    next = ProjectTree.withAdded(next, "", requestFromJson(re.getAsJsonObject()));
                }
            }
        }
        return next;
    }

    private static Project applyManifestSync(Project project, JsonObject payload) {
        Project next = project;
        if (payload.has("added") && payload.get("added").isJsonArray()) {
            for (JsonElement elem : payload.getAsJsonArray("added")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject item = elem.getAsJsonObject();
                    RequestItem req = requestFromJson(item);
                    String folderName = str(item, "folder", "General");
                    Folder existingFolder = findFolderByName(next.items(), folderName);
                    if (existingFolder != null) {
                        next = ProjectTree.withAdded(next, existingFolder.id(), req);
                    } else {
                        Folder created = new Folder(null, folderName, null, List.of(), List.of(),
                                null, List.of(req), List.of());
                        next = ProjectTree.withAdded(next, "", created);
                    }
                }
            }
        }
        if (payload.has("updated") && payload.get("updated").isJsonArray()) {
            for (JsonElement elem : payload.getAsJsonArray("updated")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject item = elem.getAsJsonObject();
                    String id = opt(item, "requestId");
                    if (id == null) {
                        continue;
                    }
                    Optional<ProjectItem> existing = next.findItem(id);
                    if (existing.isPresent() && existing.get() instanceof RequestItem old) {
                        RequestItem updated = new RequestItem(
                                old.id(),
                                opt(item, "name") == null ? old.name() : opt(item, "name"),
                                opt(item, "method") == null ? old.method() : parseMethod(opt(item, "method"), old.method()),
                                opt(item, "url") == null ? old.url() : opt(item, "url"),
                                old.query(), old.headers(), old.auth(), old.body(), old.settings(),
                                old.manifestEndpointId(), old.imported(), old.computed(), old.captures(),
                                old.prerequisites());
                        next = ProjectTree.withRequest(next, updated);
                    }
                }
            }
        }
        return next;
    }

    private static Folder findFolderByName(List<ProjectItem> items, String name) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                if (folder.name().equalsIgnoreCase(name)) {
                    return folder;
                }
                Folder nested = findFolderByName(folder.items(), name);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static RequestItem requestFromJson(JsonObject obj) {
        return new RequestItem(
                opt(obj, "id"),
                str(obj, "name", "Request"),
                parseMethod(opt(obj, "method"), HttpMethod.GET),
                str(obj, "url", ""),
                keyValues(obj, "query"),
                keyValues(obj, "headers"),
                null,
                parseBody(obj),
                null,
                opt(obj, "manifestEndpointId"),
                null);
    }

    private static Project updateScenarioStep(
            Project project, String scenarioId, String stepId,
            java.util.function.UnaryOperator<Step> updater) {
        Optional<ProjectItem> existing = project.findItem(scenarioId);
        if (existing.isEmpty() || !(existing.get() instanceof ScenarioItem scenario)) {
            return project;
        }
        List<Step> steps = new ArrayList<>();
        for (Step step : scenario.steps()) {
            steps.add(step.id().equals(stepId) ? updater.apply(step) : step);
        }
        return ProjectTree.withScenario(project, new ScenarioItem(
                scenario.id(), scenario.name(), scenario.variables(), steps, scenario.edges(),
                scenario.onFailure(), scenario.dataset()));
    }

    private static Step parseStep(Project project, JsonObject p) {
        String name = str(p, "name", "");
        Step.Kind kind = parseEnum(Step.Kind.class, opt(p, "kind"), Step.Kind.REQUEST);
        if (kind == Step.Kind.END) {
            Step.EndOutcome outcome = parseEnum(Step.EndOutcome.class, opt(p, "endOutcome"), Step.EndOutcome.FAIL);
            String message = str(p, "endMessage", "");
            return Step.end(opt(p, "id"), name, outcome, message, doubleVal(p, "x", 0), doubleVal(p, "y", 0));
        }
        String requestId = str(p, "requestId", "");
        Step base = ScenarioEdit.snapshotStep(project, requestId, name);
        List<Assertion> assertions = new ArrayList<>();
        if (p.has("assertions") && p.get("assertions").isJsonArray()) {
            for (JsonElement elem : p.getAsJsonArray("assertions")) {
                if (elem != null && elem.isJsonObject()) {
                    assertions.add(parseAssertion(elem.getAsJsonObject()));
                }
            }
        }
        List<Extractor> extractors = new ArrayList<>();
        extractors.addAll(parseExtractors(p, "extractors"));
        extractors.addAll(parseExtractors(p, "captures"));
        return new Step(
                opt(p, "id"),
                requestId,
                name,
                extractors,
                assertions,
                p.has("headers") ? keyValues(p, "headers") : base.headers(),
                p.has("query") ? keyValues(p, "query") : base.query(),
                p.has("urlOverride") ? str(p, "urlOverride", "") : base.urlOverride(),
                intVal(p, "delayMillis", 0),
                opt(p, "onFailure") == null ? null : parseEnum(OnFailure.class, opt(p, "onFailure"), null),
                doubleVal(p, "x", 0),
                doubleVal(p, "y", 0),
                p.has("bodyOverride") ? parseBodyOverride(p) : base.bodyOverride(),
                p.has("auth") ? parseAuth(p) : base.auth());
    }

    private static Edge parseEdge(JsonObject e) {
        String rawId = opt(e, "id");
        String id = rawId == null ? UUID.randomUUID().toString() : rawId;
        return new Edge(
                id,
                str(e, "from", ""),
                str(e, "to", ""),
                parseEdgeCondition(e),
                str(e, "label", ""),
                intVal(e, "maxIterations", 0),
                intVal(e, "delayMillis", 0));
    }

    private static EdgeCondition parseEdgeCondition(JsonObject edge) {
        JsonObject condObj = edge.has("condition") && edge.get("condition").isJsonObject()
                ? edge.getAsJsonObject("condition")
                : edge;
        List<BranchRule> rules = new ArrayList<>();
        if (condObj.has("rules") && condObj.get("rules").isJsonArray()) {
            for (JsonElement elem : condObj.getAsJsonArray("rules")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject r = elem.getAsJsonObject();
                    rules.add(new BranchRule(
                            parseEnum(BranchRule.Source.class, opt(r, "source"), BranchRule.Source.STATUS),
                            str(r, "expression", ""),
                            parseEnum(BranchRule.Operator.class, opt(r, "operator"), BranchRule.Operator.EQUALS),
                            str(r, "expected", "")));
                }
            }
        }
        EdgeCondition.MatchMode fallbackMode = rules.isEmpty()
                ? EdgeCondition.MatchMode.ALWAYS
                : EdgeCondition.MatchMode.ALL;
        EdgeCondition.MatchMode mode = parseEnum(EdgeCondition.MatchMode.class, opt(condObj, "mode"), fallbackMode);
        return new EdgeCondition(mode, rules);
    }

    private static BodyOverride parseBodyOverride(JsonObject step) {
        if (step == null || !step.has("bodyOverride") || !step.get("bodyOverride").isJsonObject()) {
            return null;
        }
        JsonObject o = step.getAsJsonObject("bodyOverride");
        List<FieldOverride> fields = new ArrayList<>();
        if (o.has("fields") && o.get("fields").isJsonArray()) {
            for (JsonElement elem : o.getAsJsonArray("fields")) {
                if (elem != null && elem.isJsonObject()) {
                    JsonObject f = elem.getAsJsonObject();
                    String path = str(f, "path", "");
                    if (!path.isBlank()) {
                        boolean enabled = !f.has("enabled") || !f.get("enabled").isJsonPrimitive()
                                || !f.get("enabled").getAsJsonPrimitive().isBoolean()
                                || f.get("enabled").getAsBoolean();
                        fields.add(new FieldOverride(
                                path,
                                parseEnum(FieldOverride.ValueType.class, opt(f, "type"), FieldOverride.ValueType.STRING),
                                str(f, "value", ""),
                                enabled));
                    }
                }
            }
        }
        String text = str(o, "text", "");
        BodyOverride.Mode fallback = !text.isEmpty() && fields.isEmpty()
                ? BodyOverride.Mode.REPLACE
                : BodyOverride.Mode.PATCH;
        BodyOverride.Mode mode = parseEnum(BodyOverride.Mode.class, opt(o, "mode"), fallback);
        return new BodyOverride(mode, text, fields);
    }

    private static Assertion parseAssertion(JsonObject obj) {
        return new Assertion(
                parseEnum(Assertion.Source.class, opt(obj, "source"), Assertion.Source.STATUS),
                str(obj, "expression", ""),
                parseEnum(Assertion.Operator.class, opt(obj, "operator"), Assertion.Operator.EQUALS),
                str(obj, "expected", "200"));
    }

    private static RequestBody parseBody(JsonObject obj) {
        if (obj.has("body") && obj.get("body").isJsonPrimitive()) {
            BodyType type = parseEnum(BodyType.class, opt(obj, "bodyType"), BodyType.JSON);
            return RequestBody.of(type, obj.get("body").getAsString());
        }
        if (obj.has("text") && obj.get("text").isJsonPrimitive()) {
            BodyType type = parseEnum(BodyType.class, opt(obj, "bodyType"), BodyType.JSON);
            return RequestBody.of(type, obj.get("text").getAsString());
        }
        return RequestBody.none();
    }

    private static AuthConfig parseAuth(JsonObject obj) {
        if (obj == null || !obj.has("auth") || !obj.get("auth").isJsonObject()) {
            return null;
        }
        JsonObject a = obj.getAsJsonObject("auth");
        AuthType type = parseEnum(AuthType.class, opt(a, "type"), AuthType.NONE);
        if (type == AuthType.INHERIT) {
            return null;
        }
        return new AuthConfig(
                type,
                str(a, "username", ""),
                str(a, "password", ""),
                str(a, "token", ""),
                str(a, "keyName", ""),
                str(a, "keyValue", ""));
    }

    private static List<KeyValue> keyValues(JsonObject obj, String key) {
        List<KeyValue> list = new ArrayList<>();
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return list;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                JsonObject kv = elem.getAsJsonObject();
                String k = first(opt(kv, "key"), opt(kv, "name"));
                String v = str(kv, "value", "");
                boolean enabled = !kv.has("enabled") || !kv.get("enabled").isJsonPrimitive()
                        || !kv.get("enabled").getAsJsonPrimitive().isBoolean()
                        || kv.get("enabled").getAsBoolean();
                if (!k.isBlank()) {
                    list.add(new KeyValue(k, v, enabled));
                }
            }
        }
        return list;
    }

    private static List<Variable> variables(JsonObject obj, String key) {
        List<Variable> list = new ArrayList<>();
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return list;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                JsonObject v = elem.getAsJsonObject();
                String k = normalizeVarName(first(opt(v, "key"), opt(v, "name")));
                String val = str(v, "value", "");
                boolean enabled = !v.has("enabled") || !v.get("enabled").isJsonPrimitive()
                        || !v.get("enabled").getAsJsonPrimitive().isBoolean()
                        || v.get("enabled").getAsBoolean();
                if (!k.isBlank()) {
                    list.add(new Variable(k, val, enabled, false));
                }
            }
        }
        return list;
    }

    private static List<Extractor> parseExtractors(JsonObject obj, String key) {
        List<Extractor> list = new ArrayList<>();
        if (obj == null || !obj.has(key) || !obj.get(key).isJsonArray()) {
            return list;
        }
        for (JsonElement elem : obj.getAsJsonArray(key)) {
            if (elem != null && elem.isJsonObject()) {
                JsonObject e = elem.getAsJsonObject();
                String name = normalizeVarName(first(opt(e, "variable"), opt(e, "name")));
                if (!name.isBlank()) {
                    list.add(new Extractor(
                            name,
                            parseEnum(Extractor.Source.class, opt(e, "source"), Extractor.Source.JSON_PATH),
                            str(e, "expression", "")));
                }
            }
        }
        return list;
    }

    private static Optional<ScenarioItem> findScenarioByName(List<ProjectItem> items, String target) {
        if (items == null || target == null || target.isBlank()) {
            return Optional.empty();
        }
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario
                    && (scenario.id().equals(target) || scenario.name().equalsIgnoreCase(target))) {
                return Optional.of(scenario);
            }
            if (item instanceof Folder folder) {
                Optional<ScenarioItem> nested = findScenarioByName(folder.items(), target);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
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

    private static List<Variable> upsertVar(List<Variable> existing, Variable next) {
        List<Variable> out = new ArrayList<>();
        boolean replaced = false;
        for (Variable v : existing) {
            if (v.key().equals(next.key())) {
                out.add(next);
                replaced = true;
            } else {
                out.add(v);
            }
        }
        if (!replaced) {
            out.add(next);
        }
        return out;
    }

    private static HttpMethod parseMethod(String raw, HttpMethod fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return HttpMethod.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback == null ? HttpMethod.GET : fallback;
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, E fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static String opt(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = obj.get(key).getAsString();
        return value.isBlank() ? null : value.trim();
    }

    private static String str(JsonObject obj, String key, String fallback) {
        String val = opt(obj, key);
        return val == null ? fallback : val;
    }

    private static String first(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        return b == null ? "" : b.trim();
    }

    private static int intVal(JsonObject obj, String key, int fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return Math.max(0, obj.get(key).getAsInt());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double doubleVal(JsonObject obj, String key, double fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsDouble();
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
