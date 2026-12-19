package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.ChainedTokenSource;
import io.github.itech_mm.apiro.mcp.license.ClaimMapping;
import io.github.itech_mm.apiro.mcp.license.ClockGuard;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.Rs256TokenVerifier;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.EnvironmentAccess;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MockToolsAndPromptsTest {

    @TempDir
    Path tempDir;

    private McpServer createServer(Profile profile, RequestTransport transport) throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com")));
        Environment stagingReadOnly = Environment.of("staging", List.of(
                Variable.of("baseUrl", "https://staging.example.com")))
                .withAccess(EnvironmentAccess.READ);
        RequestItem ping = new RequestItem(
                "r-ping", "Ping", HttpMethod.GET, "${baseUrl}/ping",
                List.of(), List.of(), null, RequestBody.none(), null);
        MockRule helloRule = new MockRule(
                "m-hello", "Hello Rule", true, 10, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/api/hello"),
                List.of(MockResponse.of(200, "{\"hello\":\"apiro\"}")),
                "", false);
        MockRule disabledRule = new MockRule(
                "m-off", "Disabled Rule", false, 1, MockRule.Source.MANUAL, "",
                MockMatch.of(null, "/api/disabled"),
                List.of(MockResponse.of(404, "off")),
                "", false);

        Project project = Project.create("shop")
                .withEnvironments(List.of(dev, stagingReadOnly))
                .withItems(List.of(ping))
                .withMocks(List.of(helloRule, disabledRule));

        Path root = Files.createTempDirectory(tempDir, "fx-");
        Path projectFile = root.resolve("shop.apiro.json");
        ProjectStore.save(project, LocalState.empty().withActiveEnvironment(dev.id()), projectFile);
        Path home = root.resolve("home");
        ProjectWorkspace workspace = ProjectWorkspace.at(home);
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));
        DefaultEntitlementService entitlements = buildEntitlements(home);
        McpServerConfig config = new McpServerConfig(
                profile, Set.of("shop"), false, Set.of(), 65536, home, "1.0.1");
        ExecutionContext execution = new ExecutionContext(transport, new ExecutionGuard(), AuditLog.at(home));
        return new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements, "env", execution);
    }

    private static DefaultEntitlementService buildEntitlements(Path home) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair keys = gen.generateKeyPair();
        Instant now = Instant.now();
        JsonObject header = new JsonObject();
        header.addProperty("typ", "JWT");
        header.addProperty("alg", "RS256");
        JsonObject payload = new JsonObject();
        payload.addProperty("lid", "LIC-MOCK");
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
        signer.update(signingInput.getBytes(StandardCharsets.UTF_8));
        String token = signingInput + "." + enc.encodeToString(signer.sign());
        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(), List.of(keys.getPublic()), ClaimMapping.prime(),
                Clock.systemUTC(), Duration.ofMinutes(5), null);
        return new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                verifier,
                new ClockGuard(home, Duration.ofMinutes(5)),
                Clock.systemUTC(),
                Duration.ofMinutes(5));
    }

    @Test
    void gatesMockToolsByProfileAndRunsLoopbackLifecycle() throws Exception {
        McpServer explore = createServer(Profile.EXPLORE, null);
        assertEquals(18, explore.registry().list().size());

        McpServer test = createServer(Profile.TEST, null);
        assertEquals(25, test.registry().list().size());

        try {
            JsonObject startArgs = new JsonObject();
            startArgs.addProperty("project", "shop");
            startArgs.addProperty("port", 0);
            JsonObject startResult = callTool(test, "apiro_mock_start", startArgs);
            assertFalse(startResult.get("isError").getAsBoolean());
            JsonObject started = startResult.getAsJsonObject("structuredContent");
            assertTrue(started.get("running").getAsBoolean());
            assertEquals("127.0.0.1", started.get("host").getAsString());
            assertEquals(1, started.get("ruleCount").getAsInt());
            assertEquals("GET", started.getAsJsonArray("rules").get(0).getAsJsonObject().get("method").getAsString());
            String baseUrl = started.get("baseUrl").getAsString();

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/hello")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertEquals("{\"hello\":\"apiro\"}", response.body());

            JsonObject statusArgs = new JsonObject();
            statusArgs.addProperty("project", "shop");
            JsonObject statusResult = callTool(test, "apiro_mock_status", statusArgs);
            assertFalse(statusResult.get("isError").getAsBoolean());
            JsonObject status = statusResult.getAsJsonObject("structuredContent");
            assertTrue(status.get("running").getAsBoolean());
            assertEquals(1, status.get("hitCount").getAsLong());
            JsonObject hit = status.getAsJsonArray("recentHits").get(0).getAsJsonObject();
            assertEquals("GET", hit.get("method").getAsString());
            assertEquals("/api/hello", hit.get("path").getAsString());
            assertEquals(200, hit.get("status").getAsInt());
            assertTrue(hit.get("matched").getAsBoolean());

            JsonObject stopArgs = new JsonObject();
            stopArgs.addProperty("project", "shop");
            JsonObject firstStop = callTool(test, "apiro_mock_stop", stopArgs);
            assertTrue(firstStop.getAsJsonObject("structuredContent").get("stopped").getAsBoolean());
            assertFalse(firstStop.getAsJsonObject("structuredContent").get("running").getAsBoolean());

            JsonObject secondStop = callTool(test, "apiro_mock_stop", stopArgs);
            assertFalse(secondStop.getAsJsonObject("structuredContent").get("stopped").getAsBoolean());
        } finally {
            test.context().execution().mockServers().stopAll();
        }
    }

    @Test
    void stopsMockServersOnStdioShutdown() throws Exception {
        McpServer server = createServer(Profile.TEST, null);
        JsonObject startArgs = new JsonObject();
        startArgs.addProperty("project", "shop");
        startArgs.addProperty("port", 0);
        JsonObject startResult = callTool(server, "apiro_mock_start", startArgs);
        assertTrue(startResult.getAsJsonObject("structuredContent").get("running").getAsBoolean());
        assertTrue(server.context().execution().mockServers().status("shop", 5).running());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        server.serveStdio(
                new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertFalse(server.context().execution().mockServers().status("shop", 5).running());
    }

    @Test
    void exposesPromptsAndCapabilitiesAndValidatesPromptName() throws Exception {
        McpServer server = createServer(Profile.EXPLORE, null);
        String input = String.join("\n",
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2024-11-05\"}}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"server/discover\",\"params\":{}}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"prompts/list\",\"params\":{}}",
                "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"prompts/get\",\"params\":{\"name\":\"apiro-start\",\"arguments\":{\"project\":\"shop\"}}}",
                "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"prompts/get\",\"params\":{\"name\":\"apiro-after-change\",\"arguments\":{\"project\":\"shop\",\"environment\":\"dev\",\"affectedBy\":\"/api/orders\"}}}",
                "{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"prompts/get\",\"params\":{\"name\":\"does-not-exist\"}}") + "\n";

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        server.serveStdio(
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        String[] lines = out.toString(StandardCharsets.UTF_8).strip().split("\n");
        assertEquals(6, lines.length);

        JsonObject initCaps = JsonParser.parseString(lines[0]).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonObject("capabilities");
        assertTrue(initCaps.has("prompts"));
        assertFalse(initCaps.getAsJsonObject("prompts").get("listChanged").getAsBoolean());

        JsonObject discoverCaps = JsonParser.parseString(lines[1]).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonObject("capabilities");
        assertTrue(discoverCaps.has("prompts"));

        JsonArray prompts = JsonParser.parseString(lines[2]).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonArray("prompts");
        assertEquals(List.of(
                "apiro-start",
                "apiro-smoke-test",
                "apiro-debug-failure",
                "apiro-after-change",
                "apiro-new-regression-test",
                "apiro-test-gaps"),
                List.of(
                        prompts.get(0).getAsJsonObject().get("name").getAsString(),
                        prompts.get(1).getAsJsonObject().get("name").getAsString(),
                        prompts.get(2).getAsJsonObject().get("name").getAsString(),
                        prompts.get(3).getAsJsonObject().get("name").getAsString(),
                        prompts.get(4).getAsJsonObject().get("name").getAsString(),
                        prompts.get(5).getAsJsonObject().get("name").getAsString()));

        String startText = JsonParser.parseString(lines[3]).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonArray("messages")
                .get(0).getAsJsonObject().getAsJsonObject("content").get("text").getAsString();
        assertTrue(startText.contains("apiro_overview"));
        assertTrue(startText.contains("shop"));

        String afterText = JsonParser.parseString(lines[4]).getAsJsonObject()
                .getAsJsonObject("result").getAsJsonArray("messages")
                .get(0).getAsJsonObject().getAsJsonObject("content").get("text").getAsString();
        assertTrue(afterText.contains("apiro_compare_contract"));
        assertTrue(afterText.contains("/api/orders"));
        assertTrue(afterText.contains("dev"));

        JsonObject unknownErr = JsonParser.parseString(lines[5]).getAsJsonObject().getAsJsonObject("error");
        assertEquals(-32602, unknownErr.get("code").getAsInt());
    }

    @Test
    void toolRegistryEnforcesProjectDeclaredReadOnlyEnvironmentAccess() throws Exception {
        AtomicInteger sends = new AtomicInteger();
        RequestTransport transport = (prepared, cancel, sslVerify, cookies) -> {
            sends.incrementAndGet();
            throw new AssertionError("Transport should not be invoked for read-only staging env");
        };
        McpServer server = createServer(Profile.TEST, transport);

        JsonObject args = new JsonObject();
        args.addProperty("project", "shop");
        args.addProperty("environment", "staging");
        args.addProperty("requestId", "r-ping");
        JsonObject result = callTool(server, "apiro_send_request", args);

        assertTrue(result.get("isError").getAsBoolean());
        assertEquals("POLICY_DENIED", result.getAsJsonObject("structuredContent").get("code").getAsString());
        assertEquals(0, sends.get());
    }

    private static JsonObject callTool(McpServer server, String name, JsonObject args) {
        JsonObject params = new JsonObject();
        params.addProperty("name", name);
        params.add("arguments", args);
        JsonObject request = new JsonObject();
        request.addProperty("jsonrpc", "2.0");
        request.addProperty("id", 1);
        request.addProperty("method", "tools/call");
        request.add("params", params);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        JsonObject response = server.host().handleLine(
                request.toString(), new PrintStream(err, true, StandardCharsets.UTF_8));
        return response.getAsJsonObject("result");
    }
}
