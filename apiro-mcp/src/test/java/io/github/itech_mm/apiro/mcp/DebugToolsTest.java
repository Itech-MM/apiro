package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.license.ChainedTokenSource;
import io.github.itech_mm.apiro.mcp.license.ClaimMapping;
import io.github.itech_mm.apiro.mcp.license.ClockGuard;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.Rs256TokenVerifier;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DebugToolsTest {

    private static final String SECRET = "sk_live_debug_secret_456789";

    @TempDir
    Path tempDir;

    private McpServer createServer() throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                new Variable("apiToken", SECRET, true, true)));
        ImportedSnapshot snapshot = new ImportedSnapshot(
                "POST", "/orders", "${baseUrl}/orders",
                new ImportedSnapshot.Handler("OrdersController", "create", List.of()),
                List.of(new ImportedSnapshot.Parameter("dry", "query", false, "bool")),
                "application/json", "bh1", "rh1", Map.of());
        RequestItem createOrder = new RequestItem(
                "r-order",
                "Create Order",
                HttpMethod.POST,
                "${baseUrl}/orders",
                List.of(),
                List.of(KeyValue.of("X-Note", "tok=" + SECRET)),
                AuthConfig.bearer("${apiToken}"),
                RequestBody.of(BodyType.JSON, "{\"item\":\"book\",\"nested\":{\"price\":42}}"),
                null,
                "ep-create-order",
                snapshot);
        Step step = new Step("st-1", "r-order", "Place order", List.of(), List.of(),
                List.of(), List.of(), "", 0, null, 0, 0, null, null);
        ScenarioItem scenario = new ScenarioItem(
                "s-order", "Order Flow", List.of(), List.of(step), List.of(), null, null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(createOrder, scenario));

        Path projectFile = tempDir.resolve("shop.apiro.json");
        LocalState state = LocalState.empty().withActiveEnvironment(dev.id());
        ProjectStore.save(project, state, projectFile);

        RequestHistoryEntry h1 = new RequestHistoryEntry(
                "h-1", "r-order", "Create Order", "POST", "${baseUrl}/orders", "dev",
                1000L, 200, 45L, 32L, "");
        RequestHistoryEntry h2 = new RequestHistoryEntry(
                "h-2", "r-order", "Create Order", "POST", "${baseUrl}/orders", "dev",
                2000L, 500, 120L, 48L, "HTTP 500");
        RequestHistoryStore.save(projectFile, project.id(), List.of(h2, h1));
        RequestHistoryPayloadStore.save(projectFile, project.id(), Map.of(
                "h-1", new HistoryPayload("h-1", "POST", "${baseUrl}/orders", "https://api.example.com/orders",
                        List.of(), RequestBody.none(), 200, List.of(KeyValue.of("X-Env", "dev")),
                        "{\"status\":\"ok\",\"token\":\"" + SECRET + "\"}"),
                "h-2", new HistoryPayload("h-2", "POST", "${baseUrl}/orders", "https://api.example.com/orders",
                        List.of(), RequestBody.none(), 500, List.of(KeyValue.of("X-Env", "dev")),
                        "{\"status\":\"fail\",\"token\":\"" + SECRET + "\"}")));
        RunRecord run = new RunRecord(
                "run-1", 3000L, "Order Flow", "dev", "FAILED", "Step failed", 120L,
                List.of(new RunStep("st-1", "Place order", "FAILED", 500, 120L,
                        "Expected 200 got 500", "{\"error\":\"boom\",\"token\":\"" + SECRET + "\"}")),
                "log " + SECRET, false);
        RunHistoryStore.save(projectFile, project.id(), "s-order", List.of(run));

        Path home = tempDir.resolve("home");
        ProjectWorkspace workspace = ProjectWorkspace.at(home);
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));

        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair keys = gen.generateKeyPair();
        Instant now = Instant.now();
        JsonObject header = new JsonObject();
        header.addProperty("typ", "JWT");
        header.addProperty("alg", "RS256");
        JsonObject payload = new JsonObject();
        payload.addProperty("lid", "LIC-DBG");
        payload.addProperty("prd", "APIRO");
        payload.addProperty("pkg", "PRO");
        JsonArray feats = new JsonArray();
        feats.add("mcp");
        payload.add("features", feats);
        payload.addProperty("validFrom", now.minus(Duration.ofDays(1)).getEpochSecond());
        payload.addProperty("validUntil", now.plus(Duration.ofDays(30)).getEpochSecond());
        payload.addProperty("graceDays", 7);
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String signingInput = enc.encodeToString(header.toString().getBytes(StandardCharsets.UTF_8))
                + "." + enc.encodeToString(payload.toString().getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String token = signingInput + "." + enc.encodeToString(signer.sign());

        DefaultEntitlementService entitlements = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                new Rs256TokenVerifier(Map.of(), List.of(keys.getPublic()), ClaimMapping.prime(),
                        Clock.systemUTC(), Duration.ofMinutes(5), null),
                new ClockGuard(home, Duration.ofMinutes(5)),
                Clock.systemUTC(),
                Duration.ofMinutes(5));
        McpServerConfig config = new McpServerConfig(
                Profile.EXPLORE, Set.of("shop"), false, Set.of(), 65536, home, "1.0.1");
        return new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements, "env");
    }

    @Test
    void executesAllNineDebugToolsSafelyWithRedaction() throws Exception {
        McpServer server = createServer();

        ToolResult check = call(server, "apiro_check_project", obj("project", "shop"));
        assertFalse(check.isError());
        assertFalse(check.structuredContent().toString().contains(SECRET));

        ToolResult explain = call(server, "apiro_explain_variable",
                obj("project", "shop", "name", "${apiToken}", "requestId", "r-order"));
        assertFalse(explain.isError());
        assertTrue(explain.structuredContent().get("secret").getAsBoolean());
        assertFalse(explain.structuredContent().toString().contains(SECRET));

        JsonObject dryArgs = obj("project", "shop", "requestId", "r-order", "select", "$.nested.price");
        ToolResult dryRun = call(server, "apiro_dry_run_request", dryArgs);
        assertFalse(dryRun.isError());
        assertEquals("42", dryRun.structuredContent().getAsJsonObject("body").get("text").getAsString());
        assertFalse(dryRun.structuredContent().toString().contains(SECRET));

        ToolResult history = call(server, "apiro_get_history", obj("project", "shop"));
        assertFalse(history.isError());
        assertEquals(3, history.structuredContent().get("total").getAsInt());

        ToolResult diff = call(server, "apiro_diff_responses",
                obj("project", "shop", "leftEntryId", "h-1", "rightEntryId", "h-2"));
        assertFalse(diff.isError());
        assertFalse(diff.structuredContent().get("equal").getAsBoolean());
        assertFalse(diff.structuredContent().toString().contains(SECRET));

        ToolResult runReport = call(server, "apiro_get_run_report",
                obj("project", "shop", "scenarioId", "s-order"));
        assertFalse(runReport.isError());
        assertEquals("FAILED", runReport.structuredContent().get("state").getAsString());

        ToolResult stepDetail = call(server, "apiro_get_step_detail",
                obj("project", "shop", "scenarioId", "s-order", "stepId", "st-1", "select", "$.error"));
        assertFalse(stepDetail.isError());
        assertEquals("boom", stepDetail.structuredContent().get("detail").getAsString());
        assertFalse(stepDetail.structuredContent().toString().contains(SECRET));

        ToolResult curl = call(server, "apiro_export_curl", obj("project", "shop", "requestId", "r-order"));
        assertFalse(curl.isError());
        assertTrue(curl.structuredContent().get("curl").getAsString().contains("curl"));
        assertFalse(curl.structuredContent().toString().contains(SECRET));

        ToolResult snap = call(server, "apiro_compare_contract", obj("project", "shop"));
        assertFalse(snap.isError());
        assertEquals("snapshot", snap.structuredContent().get("mode").getAsString());
        assertEquals(1, snap.structuredContent().getAsJsonArray("snapshots").size());

        ToolResult traversal = server.registry().call("apiro_compare_contract",
                obj("project", "shop", "manifestFile", "../outside.json"), server.context());
        assertTrue(traversal.isError());
        assertEquals("POLICY_DENIED", traversal.error().code());
    }

    private static ToolResult call(McpServer server, String name, JsonObject args) {
        return server.registry().call(name, args, server.context());
    }

    private static JsonObject obj(String... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            o.addProperty(pairs[i], pairs[i + 1]);
        }
        return o;
    }
}
