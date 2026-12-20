package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonObject;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalApplier;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.StepSender;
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
        return "Validate, optionally verify in-memory against a mock/allowed environment, and save a ProposalSet (including conditional scenario edges/branches via CreateScenario, AddEdge, and UpdateEdge) for human review.";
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
                        + "UpdateScenarioStep also accepts urlOverride ('' clears), headers, query, auth (null clears), bodyOverride (null clears), delayMillis, and onFailure. "
                        + "Use AddEdge or UpdateEdge (targetId or payload.scenarioId; UpdateEdge matches by edgeId or from+to) to add or edit branches on existing scenarios."));
        props.add("evidence", Schemas.array("Optional array of {kind, reference} evidence objects."));
        props.add("verifyEnvironment", Schemas.string("Optional environment name or id to run new scenarios against in-memory."));
        return Schemas.object(props, List.of("project", "title", "changes"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Saved proposal set id."));
        props.add("status", Schemas.string("Proposal status."));
        props.add("validation", Schemas.openObject(new JsonObject()));
        props.add("verification", Schemas.openObject(new JsonObject()));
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
                ProposalValidator.projectHash(project),
                null,
                "",
                List.of());
        ProposalSupport.store(context).save(set);

        JsonObject root = ProposalSupport.toDetailJson(set);
        root.addProperty("schemaVersion", 1);
        String summary = validation.valid()
                ? "Saved proposal '" + set.id() + "' with " + changes.size() + " valid change(s)."
                : "Saved invalid proposal '" + set.id() + "' with " + validation.errors().size() + " error(s).";
        return ToolResult.ok(summary, root);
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
            } else if (item instanceof io.github.itech_mm.apiro.model.Folder folder) {
                ScenarioItem nested = findNewScenario(folder.items(), existingIds);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }
}
