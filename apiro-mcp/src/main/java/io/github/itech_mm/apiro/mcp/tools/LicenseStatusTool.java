package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.LicenseLimits;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import java.util.List;

public final class LicenseStatusTool implements McpTool {

    @Override
    public String name() {
        return "apiro_license_status";
    }

    @Override
    public String title() {
        return "License Status";
    }

    @Override
    public String description() {
        return "Check the Apiro MCP license entitlement state, tier, expiry, grace window, and enabled features.";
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
    public Feature requiredFeature() {
        return null;
    }

    @Override
    public JsonObject inputSchema() {
        return Schemas.object(new JsonObject(), List.of());
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("allowed", Schemas.bool("Whether MCP tools are currently entitled."));
        props.add("reason", Schemas.string("Entitlement reason code."));
        props.add("tier", Schemas.string("License package tier."));
        props.add("expiresAt", Schemas.string("ISO-8601 expiry timestamp if known."));
        props.add("inGracePeriod", Schemas.bool("Whether offline grace period is active."));
        props.add("graceDaysRemaining", Schemas.integer("Remaining offline grace days."));
        props.add("proposalsEnabled", Schemas.bool("Whether proposal authoring tools are entitled."));
        props.add("maxClients", Schemas.integer("Maximum licensed clients if capped."));
        props.add("limits", Schemas.openObject(new JsonObject()));
        props.add("effectiveLimits", Schemas.openObject(new JsonObject()));
        props.add("usageToday", Schemas.openObject(new JsonObject()));
        props.add("resetsAt", Schemas.string("UTC midnight ISO-8601 timestamp when daily quotas reset."));
        props.add("tokenSource", Schemas.string("Where the token was loaded from (env, file, local, or none)."));
        props.add("message", Schemas.string("Plain-language status message."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        EntitlementResult server = context.entitlements().check(Feature.MCP_SERVER);
        EntitlementResult proposals = context.entitlements().check(Feature.MCP_PROPOSALS);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("allowed", server.allowed());
        root.addProperty("reason", server.reason().name());
        root.addProperty("tier", server.tier());
        if (server.expiresAt() != null) {
            root.addProperty("expiresAt", server.expiresAt().toString());
        }
        root.addProperty("inGracePeriod", server.inGracePeriod());
        root.addProperty("graceDaysRemaining", server.graceDaysRemaining());
        root.addProperty("proposalsEnabled", proposals.allowed());
        LicenseLimits limits = server.limits();
        if (limits.maxClients() != null) {
            root.addProperty("maxClients", limits.maxClients());
        }
        root.add("limits", serializeLimits(limits));
        root.add("effectiveLimits", serializeEffectiveLimits(context));
        UsageLedger ledger = context.execution() == null || context.execution().usageLedger() == null
                ? UsageLedger.noop()
                : context.execution().usageLedger();
        root.add("usageToday", serializeUsageToday(ledger.snapshot()));
        root.addProperty("resetsAt", ledger.resetsAt());
        root.addProperty("tokenSource", context.licenseSourceName());
        root.addProperty("message", server.message());
        JsonArray features = new JsonArray();
        server.features().forEach(features::add);
        root.add("features", features);

        StringBuilder summary = new StringBuilder();
        summary.append("License: ").append(server.allowed() ? "ACTIVE" : server.reason().name());
        if (!server.tier().isBlank()) {
            summary.append(" (tier: ").append(server.tier()).append(')');
        }
        if (server.expiresAt() != null) {
            summary.append(", expires ").append(server.expiresAt());
        }
        if (server.inGracePeriod()) {
            summary.append(", grace days remaining: ").append(server.graceDaysRemaining());
        }
        summary.append(". ").append(server.message());
        return ToolResult.ok(summary.toString(), root);
    }

    private static JsonObject serializeLimits(LicenseLimits limits) {
        JsonObject obj = new JsonObject();
        addIfPresent(obj, "maxOutputBytes", limits.maxOutputBytes());
        addIfPresent(obj, "maxDailyOutputBytes", limits.maxDailyOutputBytes());
        addIfPresent(obj, "maxSendsPerSession", limits.maxSendsPerSession());
        addIfPresent(obj, "maxSendsPerDay", limits.maxSendsPerDay());
        addIfPresent(obj, "maxRatePerMinute", limits.maxRatePerMinute());
        addIfPresent(obj, "maxToolCallsPerMinute", limits.maxToolCallsPerMinute());
        addIfPresent(obj, "maxConcurrentRuns", limits.maxConcurrentRuns());
        addIfPresent(obj, "maxTimeoutSeconds", limits.maxTimeoutSeconds());
        addIfPresent(obj, "maxProjects", limits.maxProjects());
        addIfPresent(obj, "maxProposalsPerDay", limits.maxProposalsPerDay());
        addIfPresent(obj, "maxClients", limits.maxClients());
        obj.addProperty("allowCustomLimits", limits.allowsCustomLimits());
        obj.addProperty("allowAutoApply", limits.allowsAutoApply());
        obj.addProperty("allowLiveUnsafe", limits.allowsLiveUnsafe());
        obj.addProperty("forceSuppressBodies", limits.forcesSuppressBodies());
        return obj;
    }

    private static JsonObject serializeEffectiveLimits(ToolContext context) {
        JsonObject obj = new JsonObject();
        PolicyContext policy = context.policyContext();
        if (policy != null) {
            obj.addProperty("outputBytes", policy.outputBytes());
            obj.addProperty("allowUnsafe", policy.allowUnsafe());
            obj.addProperty("globalSuppressBodies", policy.globalSuppressBodies());
            obj.addProperty("exposedProjectCount", policy.exposedProjects().size());
            obj.addProperty("autoApplyProjectCount", policy.autoApplyProjects().size());
        }
        ExecutionGuard guard = context.execution() == null ? null : context.execution().guard();
        if (guard != null) {
            obj.addProperty("timeoutSeconds", guard.timeoutMillis() / 1000L);
            obj.addProperty("maxConcurrentRuns", guard.maxConcurrency());
            obj.addProperty("rateLimitPerMinute", guard.rateLimitPerMinute());
            obj.addProperty("toolRateLimitPerMinute", guard.toolRateLimitPerMinute());
            obj.addProperty("maxSendsPerSession", guard.sendBudget());
        }
        return obj;
    }

    private static JsonObject serializeUsageToday(UsageLedger.Snapshot usage) {
        JsonObject obj = new JsonObject();
        obj.addProperty("date", usage.date());
        obj.addProperty("sends", usage.sends());
        obj.addProperty("proposals", usage.proposals());
        obj.addProperty("outputBytes", usage.outputBytes());
        obj.addProperty("estimatedTokens", usage.estimatedTokens());
        obj.addProperty("toolCalls", usage.toolCalls());
        return obj;
    }

    private static void addIfPresent(JsonObject obj, String key, Integer value) {
        if (value != null) {
            obj.addProperty(key, value);
        }
    }
}
