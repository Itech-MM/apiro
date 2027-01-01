package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalApplier;
import io.github.itech_mm.apiro.service.assist.ProposalBackupStore;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ProposeChangesTool implements McpTool {

    @Override
    public String name() {
        return "apiro_propose_changes";
    }

    @Override
    public String title() {
        return "Submit a proposal set";
    }

    @Override
    public String description() {
        return "Validate, optionally verify in-memory against a mock/allowed environment, and submit a ProposalSet (including folder creation/updates via CreateFolder, UpdateFolder, and MoveItem, conditional scenario edges/branches via CreateScenario, AddEdge, and UpdateEdge, and scenario cleanup via DeleteScenario, DeleteScenarioStep, and DeleteEdge). Projects with writeMode='auto-apply' apply valid changes immediately with a one-click undo backup unless previewOnly is true; otherwise changes are saved for human review.";
    }

    @Override
    public Level level() {
        return Level.AUTHOR;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("title", Schemas.string("Short human-readable proposal title."));
        props.add("rationale", Schemas.string("Why these changes are proposed."));
        props.add("changes", Schemas.array(
                "Array of {id?, type, summary?, targetId?, payload} change objects. "
                        + "New scenario steps (CreateScenario and AddScenarioStep) automatically snapshot urlOverride, query, headers, and bodyOverride from the original request when omitted, while auth inherits from the original request (null/INHERIT) unless explicitly overridden. "
                        + "Inspect each target request's URL and query parameters before proposing a scenario: "
                        + "use step.urlOverride (e.g. '/users/${userId}') when substituting path variables or full URL templates, "
                        + "and step.query for query parameter overrides (e.g. [{key: 'id', value: '${id}', enabled?: true}]). "
                        + "headers[] and query[] accept {key|name, value, enabled?} objects. "
                        + "For branching scenarios, CreateScenario supports payload.onFailure (STOP|CONTINUE), variables[], "
                        + "steps[] with explicit id, requestId, name, assertions, extractors, headers, query, "
                        + "urlOverride, delayMillis, onFailure, "
                        + "auth ({type: NONE|INHERIT|BASIC|BEARER|API_KEY, username?, password?, token?, keyName?, keyValue?} — use ${var} placeholders for password/token/keyValue, never raw secrets), "
                        + "bodyOverride ({mode: PATCH|REPLACE, text?, fields?: [{path, type: STRING|NUMBER|BOOLEAN|NULL|JSON|REMOVE, value?, enabled?}]}), "
                        + "and edges[] with {id?, from, to, label?, maxIterations?, delayMillis?, "
                        + "condition: {mode: ALWAYS|ALL|ANY|ELSE, rules: [{source: STATUS|JSON_PATH|HEADER|RESPONSE_TIME|BODY|VARIABLE|STEP_OUTCOME, expression?, operator, expected?}]}}. "
                        + "Set onFailure='CONTINUE' on any branching step (or on the scenario) that has assertions without a STEP_OUTCOME branch, or add a STEP_OUTCOME FAILED edge to a ground/End step ({id, kind: 'END', name?, endOutcome?: 'FAIL'|'PASS', endMessage?}, no requestId, no outgoing edges). Single-parent END steps render as a circuit ground directly beneath their parent card, skip variable extraction when grounding, and skip all following steps. "
                        + "steps[] accepts extractors[] (or captures[]) with {name|variable, source?, expression}; variables[] accepts {key|name, value, enabled?}; declare all ${var} placeholders used in steps or edge conditions. "
                        + "UpdateScenarioStep also accepts urlOverride ('' clears), headers, query, auth (null clears), bodyOverride (null clears), delayMillis, onFailure, kind (REQUEST|END; converting to END requires no outgoing edges from that step), endOutcome (FAIL|PASS), and endMessage. "
                        + "Use SetVariable with targetId or payload.scenarioId (plus key or name, and value) to add or update scenario-scoped variables (non-secret only), "
                        + "or with payload.environment for environment variables (omit both for project scope). "
                        + "Use AddEdge or UpdateEdge (targetId or payload.scenarioId; UpdateEdge matches by edgeId or from+to) to add or edit branches on existing scenarios. "
                        + "CreateFolder, CreateRequest, and CreateScenario accept payload.parentId (folder id from apiro_list_folders or an earlier CreateFolder id in the same proposal; omit or '' for project root). "
                        + "Use UpdateFolder (targetId or payload.folderId; optional name, headers, variables, auth, parentId to move) to modify or move folders, and MoveItem (targetId or payload.itemId, plus parentId or '' for root) to move any scenario, request, or folder. "
                        + "Use DeleteScenario (targetId or payload.scenarioId), DeleteScenarioStep (scenarioId + stepId), or DeleteEdge (scenarioId + edgeId or from+to) to remove scenarios, steps, or edges (undo backup is always saved)."));
        props.add("evidence", Schemas.array("Optional array of {kind, reference} evidence objects."));
        props.add("verifyEnvironment", Schemas.string("Optional environment name or id to run new scenarios against in-memory."));
        props.add("previewOnly", Schemas.bool("When true, always save as PENDING for manual review even if this project has writeMode='auto-apply'."));
        return Schemas.object(props, List.of("project", "title", "changes"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Saved proposal set id."));
        props.add("status", Schemas.string("Proposal status."));
        props.add("applied", Schemas.bool("True when changes were auto-applied directly to the project."));
        props.add("backupId", Schemas.string("Backup identifier for one-click undo when auto-applied."));
        props.add("autoApplySkipReason", Schemas.string("Reason auto-apply was skipped when not applied in auto-apply mode."));
        props.add("validation", Schemas.openObject(new JsonObject()));
        props.add("verification", Schemas.openObject(new JsonObject()));
        props.add("resolvedSteps", Schemas.array("Final snapshotted fields for new scenario steps, including copiedFields."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String title = Schemas.str(args, "title");
        String rationale = Schemas.str(args, "rationale");
        List<ProposedChange> changes = ProposalSupport.parseChanges(args);
        List<Evidence> evidence = ProposalSupport.parseEvidence(args);

        Validation validation = ProposalValidator.validate(project, changes);
        Verification verification = Verification.notAttempted();
        String verifyEnv = Schemas.str(args, "verifyEnvironment");
        if (validation.valid() && verifyEnv != null) {
            verification = tryVerify(context, opened, project, changes, verifyEnv);
        }

        boolean previewOnly = args.has("previewOnly")
                && args.get("previewOnly").isJsonPrimitive()
                && args.get("previewOnly").getAsJsonPrimitive().isBoolean()
                && args.get("previewOnly").getAsBoolean();
        String baseHash = ProposalValidator.projectHash(project);
        ProposalSet set = new ProposalSet(
                null,
                opened.name(),
                title == null ? "Proposed changes" : title,
                rationale == null ? "" : rationale,
                changes,
                evidence,
                validation,
                verification,
                ProposalSet.Status.PENDING,
                baseHash,
                null,
                "",
                List.of());

        checkAndConsumeDailyProposal(context);

        boolean applied = false;
        String autoApplyNote = "";
        String autoApplySkipReason = "";
        if (!validation.valid() || changes.isEmpty()) {
            autoApplySkipReason = !validation.valid() ? "invalid_proposal" : "no_changes";
        } else {
            String skipReason = autoApplySkipReason(context, opened.name(), previewOnly);
            if (skipReason.isEmpty()) {
                try {
                    ProjectStore.Opened latest = ProjectStore.open(opened.file());
                    if (ProposalValidator.isStale(set, latest.project())) {
                        set = set.withStatus(ProposalSet.Status.STALE);
                        autoApplySkipReason = "stale";
                        autoApplyNote = " Project changed on disk before auto-apply; saved as STALE.";
                    } else {
                        Path home = context.workspace().registry().home();
                        ProposalBackupStore.at(home).save(opened.name(), set.id(), latest.project(), latest.state());
                        Project updated = ProposalApplier.applyAll(latest.project(), changes);
                        ProjectStore.save(updated, latest.state(), opened.file());
                        List<String> allIds = changes.stream().map(ProposedChange::id).toList();
                        set = set.withStatus(ProposalSet.Status.AUTO_APPLIED, allIds, Instant.now().toString());
                        applied = true;
                    }
                } catch (IOException | RuntimeException error) {
                    autoApplySkipReason = "apply_error";
                    autoApplyNote = " Auto-apply skipped (" + error.getMessage() + "); saved as PENDING for review.";
                }
            } else {
                autoApplySkipReason = skipReason;
                if (!"policy_review".equals(skipReason)) {
                    autoApplyNote = " Auto-apply skipped (" + skipReason + "); saved as PENDING for review.";
                }
            }
        }

        ProposalSupport.store(context).save(set);

        JsonObject root = ProposalSupport.toDetailJson(set);
        root.addProperty("schemaVersion", 1);
        root.addProperty("applied", applied);
        if (applied) {
            root.addProperty("backupId", set.id());
        } else if (!autoApplySkipReason.isEmpty() && !"policy_review".equals(autoApplySkipReason)) {
            root.addProperty("autoApplySkipReason", autoApplySkipReason);
        }
        JsonArray resolvedSteps = buildResolvedSteps(project, changes, opened.redactor());
        if (!resolvedSteps.isEmpty()) {
            root.add("resolvedSteps", resolvedSteps);
        }
        String summary;
        if (applied) {
            summary = "Auto-applied " + changes.size() + " change(s) to '" + opened.name()
                    + "' (proposal '" + set.id() + "', backup available for one-click undo).";
        } else if (validation.valid()) {
            summary = "Saved proposal '" + set.id() + "' with " + changes.size() + " valid change(s)." + autoApplyNote;
        } else {
            summary = "Saved invalid proposal '" + set.id() + "' with " + validation.errors().size() + " error(s).";
        }
        return ToolResult.ok(summary, root);
    }

    private static void checkAndConsumeDailyProposal(ToolContext context) {
        if (context == null || context.execution() == null || context.execution().usageLedger() == null) {
            return;
        }
        Integer maxProposalsPerDay = null;
        if (context.entitlements() != null) {
            EntitlementResult ent = context.entitlements().check(Feature.MCP_SERVER);
            if (ent.allowed()) {
                maxProposalsPerDay = ent.limits().maxProposalsPerDay();
            }
        }
        UsageLedger ledger = context.execution().usageLedger();
        if (!ledger.tryConsumeProposal(1, maxProposalsPerDay)) {
            throw new McpException(McpError.quotaExceeded(
                    "Daily proposal limit reached (" + maxProposalsPerDay + " proposals/day).",
                    "Wait until " + ledger.resetsAt() + " or upgrade your license tier."));
        }
    }

    private static String autoApplySkipReason(ToolContext context, String projectName, boolean previewOnly) {
        Path home = context.workspace() == null ? null : context.workspace().registry().home();
        Path policyFile = McpPolicyFile.pathFor(home);
        boolean policyAutoApply;
        if (policyFile != null && Files.isRegularFile(policyFile)) {
            McpPolicyFile.LoadResult loaded = McpPolicyFile.load(home);
            if (!loaded.ok()) {
                return "policy_invalid: " + loaded.error();
            }
            policyAutoApply = McpPolicyFile.WRITE_MODE_AUTO_APPLY.equals(loaded.policy().writeModeFor(projectName));
        } else {
            policyAutoApply = context.policyContext() != null && context.policyContext().isAutoApply(projectName);
        }
        if (!policyAutoApply) {
            return "policy_review";
        }
        if (previewOnly) {
            return "preview_only";
        }
        if (context.entitlements() != null) {
            EntitlementResult serverEnt = context.entitlements().check(Feature.MCP_SERVER);
            if (!serverEnt.allowed()) {
                return "license_inactive";
            }
            if (!serverEnt.limits().allowsAutoApply()) {
                return "license_limits_disable_auto_apply";
            }
            if (!context.entitlements().check(Feature.MCP_AUTO_APPLY).allowed()) {
                return "license_missing_mcp_auto_apply_feature";
            }
        }
        return "";
    }

    private Verification tryVerify(
            ToolContext context,
            ToolContext.OpenedProject opened,
            Project baseProject,
            List<ProposedChange> changes,
            String envRef) {
        try {
            Environment env = ExecuteSupport.resolveEnvironment(context, baseProject, envRef, opened);
            Project candidate = ProposalApplier.applyAll(baseProject, changes);
            Set<String> existingIds = new HashSet<>();
            collectScenarioIds(baseProject.items(), existingIds);
            ScenarioItem toRun = findNewScenario(candidate.items(), existingIds);
            if (toRun == null) {
                return new Verification(false, env.name(), "", "No new scenario found to verify.");
            }
            String envBaseHost = ExecuteSupport.envBaseHost(candidate, env.id());
            ExecuteSupport.checkScenarioPolicy(context, name(), opened.name(), candidate, env, toRun, List.of(), envBaseHost);
            ExecutionGuard guard = context.execution().guard();
            StepSender sender = ExecuteSupport.guardedStepSender(context, candidate, env, name(), opened.name(), guard, envBaseHost);
            ScenarioRunner runner = new ScenarioRunner(sender);
            ScenarioResult result = runner.run(candidate, env.id(), toRun, new CancelToken());
            return new Verification(true, env.name(), toRun.id(), result.state().name());
        } catch (RuntimeException error) {
            return new Verification(false, envRef, "", "Skipped verification: " + error.getMessage());
        }
    }

    private static void collectScenarioIds(List<ProjectItem> items, Set<String> into) {
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem s) {
                into.add(s.id());
            } else if (item instanceof io.github.itech_mm.apiro.model.Folder folder) {
                collectScenarioIds(folder.items(), into);
            }
        }
    }

    private static ScenarioItem findNewScenario(List<ProjectItem> items, Set<String> existingIds) {
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem s && !existingIds.contains(s.id())) {
                return s;
            } else if (item instanceof Folder folder) {
                ScenarioItem nested = findNewScenario(folder.items(), existingIds);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static JsonArray buildResolvedSteps(Project baseProject, List<ProposedChange> changes, Redactor redactor) {
        JsonArray out = new JsonArray();
        boolean hasNewSteps = changes.stream().anyMatch(c ->
                ProposedChange.CREATE_SCENARIO.equals(c.type()) || ProposedChange.ADD_SCENARIO_STEP.equals(c.type()));
        if (!hasNewSteps) {
            return out;
        }
        Project preview;
        try {
            preview = ProposalApplier.applyAll(baseProject, changes);
        } catch (RuntimeException ignored) {
            return out;
        }
        Set<String> seenScenarioIds = new HashSet<>();
        collectScenarioIds(baseProject.items(), seenScenarioIds);
        for (ProposedChange change : changes) {
            JsonObject p = change.payload();
            if (ProposedChange.CREATE_SCENARIO.equals(change.type())
                    && p.has("steps") && p.get("steps").isJsonArray()) {
                ScenarioItem scenario = locateCreatedScenario(preview, p, seenScenarioIds);
                if (scenario == null) {
                    continue;
                }
                seenScenarioIds.add(scenario.id());
                var inputSteps = p.getAsJsonArray("steps");
                int count = Math.min(inputSteps.size(), scenario.steps().size());
                for (int i = 0; i < count; i++) {
                    JsonElement elem = inputSteps.get(i);
                    Step step = scenario.steps().get(i);
                    if (elem != null && elem.isJsonObject() && !step.isEnd()) {
                        out.add(describeResolvedStep(change.id(), scenario.id(), elem.getAsJsonObject(), step, redactor));
                    }
                }
            } else if (ProposedChange.ADD_SCENARIO_STEP.equals(change.type())) {
                String scenarioId = !change.targetId().isBlank() ? change.targetId() : optStr(p, "scenarioId");
                ScenarioItem scenario = scenarioId == null ? null : preview.findItem(scenarioId)
                        .filter(ScenarioItem.class::isInstance)
                        .map(ScenarioItem.class::cast)
                        .orElse(null);
                if (scenario == null || scenario.steps().isEmpty()) {
                    continue;
                }
                Step matched = locateAddedStep(scenario, p);
                if (matched != null && !matched.isEnd()) {
                    out.add(describeResolvedStep(change.id(), scenario.id(), p, matched, redactor));
                }
            }
        }
        return out;
    }

    private static ScenarioItem locateCreatedScenario(Project preview, JsonObject payload, Set<String> seenIds) {
        String id = optStr(payload, "id");
        if (id != null) {
            return preview.findItem(id)
                    .filter(ScenarioItem.class::isInstance)
                    .map(ScenarioItem.class::cast)
                    .orElse(null);
        }
        return findNewScenario(preview.items(), seenIds);
    }

    private static Step locateAddedStep(ScenarioItem scenario, JsonObject payload) {
        String id = optStr(payload, "id");
        if (id != null) {
            for (Step step : scenario.steps()) {
                if (step.id().equals(id)) {
                    return step;
                }
            }
        }
        return scenario.steps().get(scenario.steps().size() - 1);
    }

    private static JsonObject describeResolvedStep(
            String changeId, String scenarioId, JsonObject input, Step step, Redactor redactor) {
        JsonObject obj = new JsonObject();
        obj.addProperty("changeId", changeId);
        obj.addProperty("scenarioId", scenarioId);
        obj.addProperty("stepId", step.id());
        obj.addProperty("name", step.name());
        obj.addProperty("requestId", step.requestId());

        JsonArray copied = new JsonArray();
        if (!input.has("urlOverride") && !step.urlOverride().isEmpty()) {
            copied.add("urlOverride");
        }
        if (!input.has("query") && !step.query().isEmpty()) {
            copied.add("query");
        }
        if (!input.has("headers") && !step.headers().isEmpty()) {
            copied.add("headers");
        }
        if (!input.has("bodyOverride") && step.bodyOverride() != null) {
            copied.add("bodyOverride");
        }
        obj.add("copiedFields", copied);

        if (!step.urlOverride().isEmpty()) {
            obj.addProperty("urlOverride", redactor.redactUrl(step.urlOverride()));
        }
        if (!step.query().isEmpty()) {
            JsonArray query = new JsonArray();
            for (KeyValue kv : step.query()) {
                JsonObject q = new JsonObject();
                q.addProperty("key", kv.key());
                q.addProperty("value", redactor.redactValue(kv.key(), kv.value()));
                q.addProperty("enabled", kv.enabled());
                query.add(q);
            }
            obj.add("query", query);
        }
        if (!step.headers().isEmpty()) {
            JsonArray headers = new JsonArray();
            for (KeyValue kv : step.headers()) {
                JsonObject h = new JsonObject();
                h.addProperty("key", kv.key());
                h.addProperty("value", redactor.redactHeader(kv.key(), kv.value()));
                h.addProperty("enabled", kv.enabled());
                headers.add(h);
            }
            obj.add("headers", headers);
        }
        if (step.bodyOverride() != null) {
            JsonObject bo = new JsonObject();
            bo.addProperty("mode", step.bodyOverride().mode().name());
            if (!step.bodyOverride().text().isEmpty()) {
                bo.addProperty("text", redactor.redactBodyText(step.bodyOverride().text()));
            }
            if (!step.bodyOverride().fields().isEmpty()) {
                JsonArray fields = new JsonArray();
                for (FieldOverride field : step.bodyOverride().fields()) {
                    JsonObject fo = new JsonObject();
                    fo.addProperty("path", field.path());
                    fo.addProperty("type", field.type().name());
                    fo.addProperty("value", redactor.redactValue(leafKey(field.path()), field.value()));
                    fo.addProperty("enabled", field.enabled());
                    fields.add(fo);
                }
                bo.add("fields", fields);
            }
            obj.add("bodyOverride", bo);
        }
        if (step.auth() != null) {
            obj.add("auth", redactAuth(step.auth()));
        }
        return obj;
    }

    private static JsonObject redactAuth(AuthConfig auth) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", auth.type().name());
        switch (auth.type()) {
            case BASIC -> {
                obj.addProperty("username", auth.username());
                obj.addProperty("password", maskAuthValue(auth.password()));
            }
            case BEARER -> obj.addProperty("token", maskAuthValue(auth.token()));
            case API_KEY -> {
                obj.addProperty("keyName", auth.keyName());
                obj.addProperty("keyValue", maskAuthValue(auth.keyValue()));
            }
            case NONE, INHERIT -> {
            }
        }
        return obj;
    }

    private static String maskAuthValue(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return VariableResolver.REFERENCE.matcher(value.trim()).matches() ? value.trim() : "[REDACTED]";
    }

    private static String leafKey(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String trimmed = path.trim();
        int dot = trimmed.lastIndexOf('.');
        String leaf = dot >= 0 ? trimmed.substring(dot + 1) : trimmed;
        int bracket = leaf.indexOf('[');
        return bracket >= 0 ? leaf.substring(0, bracket) : leaf;
    }

    private static String optStr(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = obj.get(key).getAsString();
        return value.isBlank() ? null : value.trim();
    }
}
