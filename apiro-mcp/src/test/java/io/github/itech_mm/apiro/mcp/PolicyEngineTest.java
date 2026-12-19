package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.mcp.policy.Decision;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.EnvironmentAccess;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.PolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.ToolCall;
import io.github.itech_mm.apiro.model.HttpMethod;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PolicyEngineTest {

    private final PolicyEngine engine = new DefaultPolicyEngine();

    @Test
    void allowsOrientWithoutExposedProjects() {
        PolicyContext ctx = new PolicyContext(Set.of(), false, Set.of(), Map.of(), 65536);
        Decision decision = engine.check(
                new ToolCall("apiro_overview", Level.ORIENT, null, null, null, null, Map.of()), ctx);
        assertTrue(decision.allowed());
    }

    @Test
    void deniesUnexposedProject() {
        PolicyContext ctx = new PolicyContext(Set.of("shop"), false, Set.of(), Map.of(), 65536);
        Decision decision = engine.check(
                new ToolCall("apiro_list_requests", Level.INSPECT, "billing", null, null, null, Map.of()), ctx);
        assertFalse(decision.allowed());
        assertEquals("POLICY_DENIED", decision.code());
    }

    @Test
    void deniesUnsafeMethodByDefaultAndAllowsWithFlag() {
        ToolCall writeCall = new ToolCall(
                "apiro_send_request", Level.EXECUTE, "shop", "dev", HttpMethod.POST, "api.example.com", Map.of());
        PolicyContext restricted = new PolicyContext(
                Set.of("shop"), false, Set.of("api.example.com"), Map.of(), 65536);
        assertFalse(engine.check(writeCall, restricted).allowed());

        PolicyContext permitted = new PolicyContext(
                Set.of("shop"), true, Set.of("api.example.com"), Map.of(), 65536);
        assertTrue(engine.check(writeCall, permitted).allowed());
    }

    @Test
    void deniesDisallowedHostAndReadOnlyProdEnvironment() {
        PolicyContext ctx = new PolicyContext(
                Set.of("shop"),
                true,
                Set.of("dev.example.com"),
                Map.of("shop:staging", EnvironmentAccess.NONE),
                65536);

        ToolCall prodExecute = new ToolCall(
                "apiro_send_request", Level.EXECUTE, "shop", "prod", HttpMethod.GET, "dev.example.com", Map.of());
        assertFalse(engine.check(prodExecute, ctx).allowed());

        ToolCall blockedHost = new ToolCall(
                "apiro_send_request", Level.EXECUTE, "shop", "dev", HttpMethod.GET, "evil.example.com", Map.of());
        assertFalse(engine.check(blockedHost, ctx).allowed());

        ToolCall blockedEnv = new ToolCall(
                "apiro_list_variables", Level.INSPECT, "shop", "staging", null, null, Map.of());
        assertFalse(engine.check(blockedEnv, ctx).allowed());
    }
}
