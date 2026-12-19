package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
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
}
