package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.audit.AuditEntry;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.EntitlementService;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.mcp.policy.Decision;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.ToolCall;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.workspace.WorkspaceException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ToolRegistry {

    private final Map<String, McpTool> tools;
    private final Profile profile;
    private final EntitlementService entitlements;

    public ToolRegistry(List<McpTool> candidates, Profile profile, EntitlementService entitlements) {
        this.profile = profile == null ? Profile.TEST : profile;
        this.entitlements = entitlements;
        Map<String, McpTool> ordered = new LinkedHashMap<>();
        candidates.stream()
                .filter(tool -> this.profile.includes(tool.level()))
                .sorted(Comparator.comparing(McpTool::name))
                .forEach(tool -> ordered.put(tool.name(), tool));
        this.tools = Map.copyOf(ordered);
    }

    public Profile profile() {
        return profile;
    }

    public List<McpTool> list() {
        boolean serverAllowed = entitlements == null || entitlements.check(Feature.MCP_SERVER).allowed();
        boolean mockAllowed = serverAllowed
                && (entitlements == null || entitlements.check(Feature.MCP_MOCK).allowed());
        boolean executeAllowed = serverAllowed
                && (entitlements == null || entitlements.check(Feature.MCP_EXECUTE).allowed());
        boolean proposalsAllowed = serverAllowed
                && (entitlements == null || entitlements.check(Feature.MCP_PROPOSALS).allowed());
        return tools.values().stream()
                .filter(tool -> isVisible(tool, serverAllowed, mockAllowed, executeAllowed, proposalsAllowed))
                .sorted(Comparator.comparing(McpTool::name))
                .toList();
    }

    private static boolean isVisible(
            McpTool tool,
            boolean serverAllowed,
            boolean mockAllowed,
            boolean executeAllowed,
            boolean proposalsAllowed) {
        Feature required = tool.requiredFeature();
        if (required == null) {
            return true;
        }
        return switch (required) {
            case MCP_PROPOSALS -> proposalsAllowed;
            case MCP_MOCK -> mockAllowed;
            case MCP_EXECUTE -> executeAllowed;
            default -> serverAllowed;
        };
    }

    public ToolResult call(String name, JsonObject args, ToolContext context) {
        long startedAt = System.currentTimeMillis();
        JsonObject safeArgs = args == null ? new JsonObject() : args;
        String project = stringArg(safeArgs, "project");
        String environment = stringArg(safeArgs, "environment");
        List<String> itemIds = extractItemIds(safeArgs);

        McpTool tool = tools.get(name);
        if (tool == null) {
            ToolResult result = ToolResult.error(McpError.notFound(
                    "Unknown or unavailable tool '" + name + "'.",
                    "Call tools/list to see tools enabled for profile '" + profile.name().toLowerCase() + "'."));
            audit(context, name, project, environment, itemIds, "DENY", "NOT_FOUND", startedAt, "ERROR");
            return result;
        }

        Feature required = tool.requiredFeature();
        if (required != null && context.entitlements() != null) {
            EntitlementResult entitlement = context.entitlements().check(required);
            if (!entitlement.allowed()) {
                McpError error = licenseError(entitlement, required);
                audit(context, tool.name(), project, environment, itemIds, "DENY", error.code(), startedAt, "ERROR");
                return ToolResult.error(error);
            }
        }

        ToolCall policyCall = new ToolCall(tool.name(), tool.level(), project, environment, null, null, Map.of());
        Decision decision = checkPolicy(context, policyCall, tool);
        if (!decision.allowed()) {
            audit(context, tool.name(), project, environment, itemIds, "DENY", decision.code(), startedAt, "ERROR");
            return ToolResult.error(new McpError(decision.code(), decision.message(), decision.hint()));
        }

        try {
            boolean isStatusTool = "apiro_license_status".equals(tool.name());
            if (!isStatusTool) {
                context.execution().guard().checkToolRateLimit();
            }
            if (tool.level() == Level.EXECUTE && !tool.readOnly()) {
                context.execution().guard().checkRateLimit();
            }
            ToolResult result = tool.execute(safeArgs, context);
            if (!isStatusTool && context.execution().usageLedger() != null) {
                UsageLedger ledger = context.execution().usageLedger();
                if (result.isError()) {
                    ledger.recordToolCall();
                } else {
                    Integer maxDailyOutputBytes = null;
                    if (context.entitlements() != null) {
                        EntitlementResult serverEnt = context.entitlements().check(Feature.MCP_SERVER);
                        if (serverEnt.allowed()) {
                            maxDailyOutputBytes = serverEnt.limits().maxDailyOutputBytes();
                        }
                    }
                    long bytes = result.structuredContent() == null
                            ? 0L
                            : result.structuredContent().toString().getBytes(StandardCharsets.UTF_8).length;
                    if (!ledger.tryRecordToolOutput(bytes, maxDailyOutputBytes)) {
                        McpError quotaError = McpError.quotaExceeded(
                                "Daily output limit reached (" + maxDailyOutputBytes + " bytes/day).",
                                "Use the 'low' budget preset, narrow the request, or wait until "
                                        + ledger.resetsAt() + ".");
                        audit(context, tool.name(), project, environment, itemIds, "DENY",
                                quotaError.code(), startedAt, "ERROR");
                        return ToolResult.error(quotaError);
                    }
                }
            }
            String decisionLabel = result.isError() && result.error() != null
                    && "POLICY_DENIED".equals(result.error().code()) ? "DENY" : "ALLOW";
            String code = result.isError() && result.error() != null ? result.error().code() : "";
            audit(context, tool.name(), project, environment, itemIds, decisionLabel, code, startedAt,
                    result.isError() ? "ERROR" : "OK");
            return result;
        } catch (McpException error) {
            String decisionLabel = "POLICY_DENIED".equals(error.error().code()) ? "DENY" : "ALLOW";
            audit(context, tool.name(), project, environment, itemIds, decisionLabel, error.error().code(),
                    startedAt, "ERROR");
            return ToolResult.error(error.error());
        } catch (WorkspaceException error) {
            audit(context, tool.name(), project, environment, itemIds, "ALLOW", "NOT_FOUND", startedAt, "ERROR");
            return ToolResult.error(McpError.notFound(
                    error.getMessage(),
                    "Check the project and item ids using apiro_list_projects, apiro_list_requests, or apiro_list_scenarios."));
        } catch (IllegalArgumentException error) {
            audit(context, tool.name(), project, environment, itemIds, "ALLOW", "VALIDATION", startedAt, "ERROR");
            return ToolResult.error(McpError.validation(
                    error.getMessage() == null ? "Invalid arguments." : error.getMessage(),
                    "Review the tool inputSchema and retry with valid arguments."));
        } catch (Exception error) {
            audit(context, tool.name(), project, environment, itemIds, "ALLOW", "INTERNAL", startedAt, "ERROR");
            return ToolResult.error(McpError.internal(
                    "Unexpected server error.",
                    "Check stderr logs for details."));
        }
    }

    private static Decision checkPolicy(ToolContext context, ToolCall call, McpTool tool) {
        if (tool.level() == Level.EXECUTE && !tool.readOnly()
                && call.project() != null && call.environment() != null
                && context.policyContext().isProjectExposed(call.project())
                && context.policy() instanceof DefaultPolicyEngine engine) {
            Environment env = findEnvironmentOrNull(context, call.project(), call.environment());
            boolean isMock = env != null && env.mock();
            io.github.itech_mm.apiro.model.EnvironmentAccess declaredAccess = env == null ? null : env.access();
            return engine.checkExecute(call, context.policyContext(), isMock, null, declaredAccess);
        }
        return context.policy().check(call, context.policyContext());
    }

    private static Environment findEnvironmentOrNull(ToolContext context, String projectName, String envRef) {
        try {
            ProjectStore.Opened opened = context.workspace().open(projectName);
            Project project = opened.project();
            return context.workspace().findEnvironment(project, envRef);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void audit(ToolContext context, String toolName, String project, String environment,
                              List<String> itemIds, String decision, String code, long startedAt, String outcome) {
        if (context == null || context.execution() == null || context.execution().auditLog() == null) {
            return;
        }
        long elapsed = Math.max(0, System.currentTimeMillis() - startedAt);
        context.execution().auditLog().append(new AuditEntry(
                Instant.now().toString(),
                toolName,
                project,
                environment,
                itemIds,
                decision,
                code,
                elapsed,
                outcome,
                context.execution().clientName(),
                context.execution().clientVersion()));
    }

    private static List<String> extractItemIds(JsonObject args) {
        List<String> ids = new ArrayList<>();
        for (String key : List.of("requestId", "scenarioId", "folderId", "baselineRunId", "currentRunId")) {
            String value = stringArg(args, key);
            if (value != null) {
                ids.add(value);
            }
        }
        if (args.has("scenarioIds") && args.get("scenarioIds").isJsonArray()) {
            JsonArray arr = args.getAsJsonArray("scenarioIds");
            for (JsonElement elem : arr) {
                if (elem != null && elem.isJsonPrimitive()) {
                    String value = elem.getAsString();
                    if (!value.isBlank()) {
                        ids.add(value);
                    }
                }
            }
        }
        return ids;
    }

    private static McpError licenseError(EntitlementResult result, Feature required) {
        if (result.reason() == EntitlementResult.Reason.EXPIRED) {
            return McpError.licenseExpired(
                    result.message(),
                    "Ask the user to import a renewed license token from PRIME.");
        }
        String hint = switch (required) {
            case MCP_PROPOSALS -> "This tool requires the 'mcp-write' license feature. Call apiro_license_status for details.";
            case MCP_MOCK -> "This tool requires the 'mcp-mock' license feature. Call apiro_license_status for details.";
            case MCP_EXECUTE -> "This tool requires the 'mcp-execute' license feature. Call apiro_license_status for details.";
            case MCP_AUTO_APPLY -> "This capability requires the 'mcp-auto-apply' license feature. Call apiro_license_status for details.";
            case MCP_UNSAFE -> "This capability requires the 'mcp-unsafe' license feature. Call apiro_license_status for details.";
            default -> "Ask the user to set APIRO_LICENSE_TOKEN or pass --license-file <path>. Call apiro_license_status for details.";
        };
        return McpError.licenseRequired(result.message(), hint);
    }

    private static String stringArg(JsonObject args, String key) {
        if (!args.has(key) || args.get(key).isJsonNull() || !args.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = args.get(key).getAsString();
        return value.isBlank() ? null : value;
    }
}
