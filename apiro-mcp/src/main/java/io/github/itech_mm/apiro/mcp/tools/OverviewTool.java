package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.policy.EnvironmentAccess;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.project.ProjectDoctor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class OverviewTool implements McpTool {

    @Override
    public String name() {
        return "apiro_overview";
    }

    @Override
    public String title() {
        return "Project Overview";
    }

    @Override
    public String description() {
        return "Summarize exposed projects, environments, counts, recent runs, doctor issues, untested requests, and next actions.";
    }

    @Override
    public Level level() {
        return Level.ORIENT;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        return Schemas.object(new JsonObject(), List.of());
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("profile", Schemas.string("Active server profile."));
        props.add("projects", Schemas.array("Exposed project summaries."));
        props.add("nextActions", Schemas.array("Suggested next actions."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("profile", context.profile().name().toLowerCase());
        JsonArray projects = new JsonArray();
        JsonArray nextActions = new JsonArray();

        if (context.exposedProjects().isEmpty()) {
            root.add("projects", projects);
            nextActions.add(action("Expose a project",
                    "Restart the MCP server with --project <name> (for example: apiro mcp serve --project shop).",
                    "apiro_list_projects"));
            root.add("nextActions", nextActions);
            return ToolResult.ok("No projects are exposed. Restart with --project <name>.", root);
        }

        StringBuilder summary = new StringBuilder();
        summary.append("Profile: ").append(context.profile().name().toLowerCase()).append('\n');
        List<ProjectRegistry.Entry> entries = context.listExposedEntries();
        for (ProjectRegistry.Entry entry : entries) {
            ToolContext.OpenedProject opened = context.openProject(entry.name());
            Project project = opened.opened().project();
            JsonObject pJson = new JsonObject();
            pJson.addProperty("name", entry.name());
            pJson.addProperty("version", project.version());

            JsonArray envs = new JsonArray();
            for (Environment env : project.environments()) {
                EnvironmentAccess access = context.policyContext().accessFor(entry.name(), env.name(), env.mock(), env.access());
                JsonObject eJson = new JsonObject();
                eJson.addProperty("id", env.id());
                eJson.addProperty("name", env.name());
                eJson.addProperty("mock", env.mock());
                eJson.addProperty("access", access.name().toLowerCase());
                envs.add(eJson);
            }
            pJson.add("environments", envs);

            List<RequestItem> allRequests = collectRequests(project);
            List<ProjectLookup.FoundScenario> scenarios = context.workspace().scenarios(project);
            long datasetCount = scenarios.stream()
                    .filter(s -> s.scenario().dataset() != null && s.scenario().dataset().isConfigured())
                    .count();
            Set<String> covered = new HashSet<>();
            for (ProjectLookup.FoundScenario found : scenarios) {
                for (Step step : found.scenario().steps()) {
                    covered.add(step.requestId());
                }
            }
            long untestedCount = allRequests.stream().filter(r -> !covered.contains(r.id())).count();

            pJson.addProperty("requestCount", allRequests.size());
            pJson.addProperty("scenarioCount", scenarios.size());
            pJson.addProperty("datasetCount", datasetCount);
            pJson.addProperty("untestedRequestCount", untestedCount);

            String activeEnvId = opened.opened().state().activeEnvironmentId();
            if ((activeEnvId == null || activeEnvId.isBlank()) && project.environments().size() == 1) {
                activeEnvId = project.environments().get(0).id();
            }
            ProjectDoctor.Report report = ProjectDoctor.diagnose(project, opened.opened().state(), activeEnvId);
            JsonObject health = new JsonObject();
            health.addProperty("errors", report.errorCount());
            health.addProperty("warnings", report.warningCount());
            pJson.add("health", health);

            JsonArray lastRuns = latestRuns(opened.file(), project, scenarios);
            pJson.add("recentRuns", lastRuns);
            projects.add(pJson);

            summary.append("- ").append(entry.name())
                    .append(": ").append(allRequests.size()).append(" requests, ")
                    .append(scenarios.size()).append(" scenarios, ")
                    .append(untestedCount).append(" untested, ")
                    .append(report.errorCount()).append(" errors / ")
                    .append(report.warningCount()).append(" warnings\n");

            if (report.errorCount() > 0) {
                nextActions.add(action("Inspect health issues in " + entry.name(),
                        "Fix " + report.errorCount() + " setup error(s) before running scenarios.",
                        "apiro_list_variables"));
            }
            if (!allRequests.isEmpty()) {
                nextActions.add(action("Browse requests in " + entry.name(),
                        "List endpoints and inspect details or variable usage.",
                        "apiro_list_requests"));
            }
            if (!scenarios.isEmpty()) {
                nextActions.add(action("Inspect scenarios in " + entry.name(),
                        "Review multi-step flows, assertions, and captures.",
                        "apiro_list_scenarios"));
            }
        }
        if (entries.isEmpty()) {
            summary.append("Exposed project names were not found in the local CLI registry.");
            nextActions.add(action("Register project",
                    "Run 'apiro add <name> <file.apiro.json>' or check --project names.",
                    "apiro_list_projects"));
        }
        root.add("projects", projects);
        root.add("nextActions", nextActions);
        return ToolResult.ok(summary.toString().stripTrailing(), root);
    }

    private static List<RequestItem> collectRequests(Project project) {
        List<RequestItem> requests = new java.util.ArrayList<>();
        collectRequests(project.items(), requests);
        return requests;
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

    private static JsonArray latestRuns(Path projectFile, Project project, List<ProjectLookup.FoundScenario> scenarios) {
        List<RunRecord> recent = scenarios.stream()
                .flatMap(s -> RunHistoryStore.load(projectFile, project.id(), s.scenario().id()).stream())
                .sorted(Comparator.comparingLong(RunRecord::startedAt).reversed())
                .limit(5)
                .toList();
        JsonArray out = new JsonArray();
        for (RunRecord run : recent) {
            JsonObject item = new JsonObject();
            item.addProperty("id", run.id());
            item.addProperty("scenario", run.scenarioName());
            item.addProperty("environment", run.environmentName());
            item.addProperty("state", run.state());
            item.addProperty("millis", run.millis());
            item.addProperty("mocked", run.mocked());
            out.add(item);
        }
        return out;
    }

    private static JsonObject action(String title, String detail, String tool) {
        JsonObject item = new JsonObject();
        item.addProperty("title", title);
        item.addProperty("detail", detail);
        item.addProperty("tool", tool);
        return item;
    }
}
