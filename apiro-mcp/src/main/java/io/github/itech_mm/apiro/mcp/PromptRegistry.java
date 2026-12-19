package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry of built-in guided MCP prompts (recipes) exposed via prompts/list and prompts/get.
 */
public final class PromptRegistry {

    public record PromptArg(String name, String description, boolean required) {
    }

    public record PromptSpec(
            String name,
            String title,
            String description,
            List<PromptArg> arguments,
            PromptRenderer renderer) {
    }

    @FunctionalInterface
    public interface PromptRenderer {
        String render(Map<String, String> arguments);
    }

    private static final Map<String, PromptSpec> PROMPTS = buildPrompts();

    private PromptRegistry() {
    }

    public static List<PromptSpec> list() {
        return List.copyOf(PROMPTS.values());
    }

    public static JsonObject listJson() {
        JsonArray items = new JsonArray();
        for (PromptSpec spec : PROMPTS.values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", spec.name());
            entry.addProperty("title", spec.title());
            entry.addProperty("description", spec.description());
            JsonArray args = new JsonArray();
            for (PromptArg arg : spec.arguments()) {
                JsonObject argObj = new JsonObject();
                argObj.addProperty("name", arg.name());
                argObj.addProperty("description", arg.description());
                argObj.addProperty("required", arg.required());
                args.add(argObj);
            }
            entry.add("arguments", args);
            items.add(entry);
        }
        JsonObject result = new JsonObject();
        result.add("prompts", items);
        return result;
    }

    public static JsonObject getJson(String name, JsonObject rawArguments) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Missing required parameter 'name'.");
        }
        PromptSpec spec = PROMPTS.get(name.trim());
        if (spec == null) {
            throw new IllegalArgumentException("Unknown prompt '" + name + "'.");
        }
        Map<String, String> args = extractArgs(rawArguments);
        for (PromptArg arg : spec.arguments()) {
            if (arg.required() && !hasValue(args, arg.name())) {
                throw new IllegalArgumentException(
                        "Missing required prompt argument '" + arg.name() + "' for prompt '" + spec.name() + "'.");
            }
        }
        String text = spec.renderer().render(args);
        JsonObject messageContent = new JsonObject();
        messageContent.addProperty("type", "text");
        messageContent.addProperty("text", text);

        JsonObject userMessage = new JsonObject();
        userMessage.addProperty("role", "user");
        userMessage.add("content", messageContent);

        JsonArray messages = new JsonArray();
        messages.add(userMessage);

        JsonObject result = new JsonObject();
        result.addProperty("description", spec.description());
        result.add("messages", messages);
        return result;
    }

    private static Map<String, PromptSpec> buildPrompts() {
        Map<String, PromptSpec> map = new LinkedHashMap<>();

        register(map, new PromptSpec(
                "apiro-start",
                "Explore project and next steps",
                "Call apiro_overview, explain the project in plain language, and suggest three next steps.",
                List.of(
                        new PromptArg("project", "Optional exposed project name to focus on.", false)),
                args -> {
                    String project = opt(args, "project");
                    String focus = project == null
                            ? "all exposed projects"
                            : "project '" + project + "'";
                    return "Start by calling apiro_overview to inspect " + focus + ". "
                            + "Then explain what this API project covers (requests, scenarios, environments, "
                            + "mock rules, and any obvious gaps or missing variables) in plain language. "
                            + "If a project looks misconfigured, call apiro_check_project. "
                            + "Finish by suggesting three practical next steps.";
                }));

        register(map, new PromptSpec(
                "apiro-smoke-test",
                "Run smoke tests",
                "Run the key scenarios against an environment and summarise failures with the likely cause.",
                List.of(
                        new PromptArg("project", "Optional exposed project name.", false),
                        new PromptArg("environment", "Target environment name or id (default dev).", false)),
                args -> {
                    String env = optOr(args, "environment", "dev");
                    String projectClause = projectClause(args);
                    return "Run a smoke test" + projectClause + " against environment '" + env + "'. "
                            + "1. Call apiro_list_scenarios to identify the key scenarios (and apiro_check_project "
                            + "if variables may be missing). "
                            + "2. Run them with apiro_run_suite targeting '" + env + "'. "
                            + "3. For any failed step, inspect it with apiro_get_step_detail and apiro_explain_variable. "
                            + "4. Summarise pass/fail counts and explain the most likely cause of each failure. "
                            + "Never attempt production or unsafe methods unless explicitly allowed.";
                }));

        register(map, new PromptSpec(
                "apiro-debug-failure",
                "Debug the last failed run",
                "Inspect the last failed run's step detail and variable traces, explain the cause, and propose a fix.",
                List.of(
                        new PromptArg("project", "Optional exposed project name.", false),
                        new PromptArg("scenarioId", "Optional scenario id to narrow the lookup.", false),
                        new PromptArg("runId", "Optional run id; omit to inspect the latest failed run.", false)),
                args -> {
                    String projectClause = projectClause(args);
                    String scenario = opt(args, "scenarioId");
                    String runId = opt(args, "runId");
                    String target = runId != null
                            ? "run '" + runId + "'"
                            : (scenario != null ? "the latest failed run for scenario '" + scenario + "'" : "the last failed run");
                    return "Debug " + target + projectClause + ". "
                            + "1. Use apiro_get_history and apiro_get_run_report to load the failure details. "
                            + "2. Call apiro_get_step_detail on each failed step and apiro_explain_variable for any "
                            + "unresolved or unexpected variable values. "
                            + "3. If a previous passing run exists, compare them with apiro_diff_responses or apiro_compare_runs. "
                            + "4. Explain the root cause in plain language and propose a concrete fix to the request or code.";
                }));

        register(map, new PromptSpec(
                "apiro-after-change",
                "Verify API after a code change",
                "Compare the contract, sync changes, run affected scenarios, and report the outcome.",
                List.of(
                        new PromptArg("project", "Optional exposed project name.", false),
                        new PromptArg("environment", "Target environment name or id (default dev).", false),
                        new PromptArg("affectedBy", "Endpoint path, request id, or tag changed.", false)),
                args -> {
                    String env = optOr(args, "environment", "dev");
                    String affected = opt(args, "affectedBy");
                    String filterNote = affected == null
                            ? "the scenarios affected by the change"
                            : "scenarios with affectedBy='" + affected + "'";
                    return "Verify the API after a change" + projectClause(args) + ". "
                            + "1. Call apiro_compare_contract to identify added, changed, or removed endpoints and parameters. "
                            + "2. If apiro_sync_preview is available in this server profile, review the manifest diff before continuing. "
                            + "3. Run " + filterNote + " against environment '" + env + "' using apiro_run_suite. "
                            + "4. Compare against the previous baseline run with apiro_compare_runs if available, "
                            + "and report regressions or confirm everything passes.";
                }));

        register(map, new PromptSpec(
                "apiro-new-regression-test",
                "Draft a new regression test",
                "Suggest scenarios from history, add assertions, verify against a live or mock environment, and submit for approval.",
                List.of(
                        new PromptArg("project", "Optional exposed project name.", false),
                        new PromptArg("environment", "Target environment name or id (default dev).", false)),
                args -> {
                    String env = optOr(args, "environment", "dev");
                    return "Create a regression test" + projectClause(args) + ". "
                            + "1. Review recent calls with apiro_get_history and existing scenarios with apiro_list_scenarios. "
                            + "2. If apiro_suggest_scenarios is available in this profile, draft scenarios from history. "
                            + "3. Otherwise, outline the step sequence, variable captures, and assertions (status, schema, key fields) "
                            + "using apiro_show_request and apiro_dry_run_request. "
                            + "4. Verify the flow against '" + env + "' (or a local mock server started with apiro_mock_start) "
                            + "and present the proposed test clearly for human approval.";
                }));

        register(map, new PromptSpec(
                "apiro-test-gaps",
                "Find untested endpoints",
                "Identify endpoints and requests without scenario or assertion coverage and propose scenarios.",
                List.of(
                        new PromptArg("project", "Optional exposed project name.", false)),
                args -> "Find testing gaps" + projectClause(args) + ". "
                            + "1. If apiro_coverage is available in this profile, run it first. "
                            + "2. Otherwise, call apiro_overview, apiro_list_requests, and apiro_list_scenarios to list "
                            + "every request not referenced by any scenario or missing assertions. "
                            + "3. Prioritise critical flows (auth, writes, core reads) and propose concrete scenarios "
                            + "with assertions to close the gaps."));

        return map;
    }

    private static void register(Map<String, PromptSpec> map, PromptSpec spec) {
        map.put(spec.name(), spec);
    }

    private static Map<String, String> extractArgs(JsonObject raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : raw.entrySet()) {
            JsonElement value = entry.getValue();
            if (value != null && value.isJsonPrimitive()) {
                out.put(entry.getKey(), value.getAsString());
            }
        }
        return out;
    }

    private static boolean hasValue(Map<String, String> args, String key) {
        String value = args.get(key);
        return value != null && !value.isBlank();
    }

    private static String opt(Map<String, String> args, String key) {
        String value = args.get(key);
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static String optOr(Map<String, String> args, String key, String fallback) {
        String value = opt(args, key);
        return value == null ? fallback : value;
    }

    private static String projectClause(Map<String, String> args) {
        String project = opt(args, "project");
        return project == null ? "" : " for project '" + project + "'";
    }
}
