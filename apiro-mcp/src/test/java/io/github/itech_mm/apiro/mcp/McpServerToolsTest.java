package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.mcp.license.ChainedTokenSource;
import io.github.itech_mm.apiro.mcp.license.ClaimMapping;
import io.github.itech_mm.apiro.mcp.license.ClockGuard;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.Rs256TokenVerifier;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.io.ByteArrayInputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McpServerToolsTest {

    private static final String SECRET_VALUE = "sk_live_ultra_secret_987654";

    @TempDir
    Path tempDir;

    private McpServer createServer(Profile profile, Set<String> exposed) throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                new Variable("apiToken", SECRET_VALUE, true, true)));
        Environment prod = Environment.of("prod", List.of(
                Variable.of("baseUrl", "https://prod.example.com")));
        Environment mock = Environment.mock("mock", List.of(
                Variable.of("baseUrl", "http://localhost:8080")));

        RequestItem listUsers = new RequestItem(
                "r-users",
                "List Users",
                HttpMethod.GET,
                "${baseUrl}/users",
                List.of(KeyValue.of("limit", "10")),
                List.of(KeyValue.of("Authorization", "Bearer " + SECRET_VALUE),
                        KeyValue.of("X-Note", "uses " + SECRET_VALUE)),
                AuthConfig.bearer("${apiToken}"),
                RequestBody.of(BodyType.NONE, ""),
                null);
        RequestItem createUser = new RequestItem(
                "r-create",
                "Create User",
                HttpMethod.POST,
                "${baseUrl}/users",
                List.of(),
                List.of(),
                AuthConfig.none(),
                RequestBody.of(BodyType.JSON, "{\"token\":\"" + SECRET_VALUE + "\"}"),
                null);
        Folder usersFolder = new Folder("f-users", "Users", null, List.of(), List.of(), null,
                List.of(listUsers, createUser));

        Step step = new Step(
                "st-1",
                "r-users",
                "Fetch users",
                List.of(new Extractor("userId", Extractor.Source.JSON_PATH, "$.items[0].id")),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                List.of(),
                List.of(),
                "",
                0,
                null,
                0,
                0,
                null,
                null);
        ScenarioItem smoke = new ScenarioItem(
                "s-smoke", "Smoke", List.of(), List.of(step), List.of(), null, null);

        MockRule createUserMock = MockRule.of(
                "Create User Mock",
                MockMatch.of(HttpMethod.POST, "/users"),
                MockResponse.of(201, "{\"data\":{\"userId\":\"u-1\",\"token\":\"" + SECRET_VALUE + "\"}}"));

        Project project = Project.create("shop")
                .withVariables(List.of(Variable.of("appName", "ApiroShop")))
                .withEnvironments(List.of(dev, prod, mock))
                .withItems(List.of(usersFolder, smoke))
                .withMocks(List.of(createUserMock));

        Path projectFile = tempDir.resolve("shop.apiro.json");
        LocalState state = LocalState.empty()
                .withActiveEnvironment(dev.id())
                .withSecret(dev.id(), "apiToken", SECRET_VALUE);
        ProjectStore.save(project, state, projectFile);
        RequestHistoryEntry historyEntry = new RequestHistoryEntry(
                "h-1",
                "r-users",
                "List Users",
                "GET",
                "${baseUrl}/users",
                "dev",
                1_700_000_000_000L,
                200,
                42L,
                64L,
                "",
                false,
                "");
        HistoryPayload historyPayload = new HistoryPayload(
                "h-1",
                "GET",
                "${baseUrl}/users",
                "https://api.example.com/users",
                List.of(),
                RequestBody.none(),
                200,
                List.of(KeyValue.of("Content-Type", "application/json")),
                "{\"items\":[{\"id\":\"1\",\"email\":\"a@example.com\"}],\"total\":1}");
        RequestHistoryStore.save(projectFile, project.id(), List.of(historyEntry));
        RequestHistoryPayloadStore.save(projectFile, project.id(), Map.of("h-1", historyPayload));

        Path home = tempDir.resolve("home");
        ProjectWorkspace workspace = ProjectWorkspace.at(home);
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        Instant now = Instant.now();
        JsonObject header = new JsonObject();
        header.addProperty("typ", "JWT");
        header.addProperty("alg", "RS256");
        JsonObject payload = new JsonObject();
        payload.addProperty("lid", "LIC-TEST");
        payload.addProperty("prd", "APIRO");
        payload.addProperty("pkg", "PRO");
        JsonArray features = new JsonArray();
        features.add("mcp");
        features.add("mcp-write");
        payload.add("features", features);
        payload.addProperty("validFrom", now.minus(Duration.ofDays(1)).getEpochSecond());
        payload.addProperty("validUntil", now.plus(Duration.ofDays(30)).getEpochSecond());
        payload.addProperty("graceDays", 7);
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String signingInput = encoder.encodeToString(header.toString().getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(payload.toString().getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String token = signingInput + "." + encoder.encodeToString(signer.sign());

        Rs256TokenVerifier verifier = new Rs256TokenVerifier(
                Map.of(), List.of(keys.getPublic()), ClaimMapping.prime(),
                Clock.systemUTC(), Duration.ofMinutes(5), null);
        DefaultEntitlementService entitlements = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(() -> Optional.of(token))),
                verifier,
                new ClockGuard(home, Duration.ofMinutes(5)),
                Clock.systemUTC(),
                Duration.ofMinutes(5));
        McpServerConfig config = new McpServerConfig(
                profile, exposed, false, Set.of(), 65536, home, "1.0.1");
        return new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements, "env");
    }

    @Test
    void servesClassicAndLatestDiscoveryAndOnlyJsonRpcOnStdout() throws Exception {
        McpServer server = createServer(Profile.EXPLORE, Set.of("shop"));
        String input = String.join("\n",
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2024-11-05\"}}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"server/discover\",\"params\":{}}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\",\"params\":{}}",
                "{malformed-json",
                "") ;
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        server.serveStdio(
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String[] lines = outBytes.toString(StandardCharsets.UTF_8).strip().split("\n");
        assertEquals(4, lines.length);

        JsonObject init = JsonParser.parseString(lines[0]).getAsJsonObject();
        assertEquals("2024-11-05", init.getAsJsonObject("result").get("protocolVersion").getAsString());

        JsonObject discover = JsonParser.parseString(lines[1]).getAsJsonObject();
        assertEquals(StdioMcpHost.PROTOCOL_LATEST,
                discover.getAsJsonObject("result").get("protocolVersion").getAsString());
        assertEquals("explore", discover.getAsJsonObject("result").get("profile").getAsString());

        JsonObject list = JsonParser.parseString(lines[2]).getAsJsonObject();
        JsonArray tools = list.getAsJsonObject("result").getAsJsonArray("tools");
        assertEquals(20, tools.size());
        assertTrue(list.getAsJsonObject("result").has("_cache"));
        String previousName = "";
        for (int i = 0; i < tools.size(); i++) {
            String name = tools.get(i).getAsJsonObject().get("name").getAsString();
            assertTrue(name.compareTo(previousName) > 0);
            previousName = name;
        }

        JsonObject parseError = JsonParser.parseString(lines[3]).getAsJsonObject();
        assertEquals(-32700, parseError.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void executesAllOrientAndInspectToolsWithRedactionAndPagination() throws Exception {
        McpServer server = createServer(Profile.EXPLORE, Set.of("shop"));

        JsonObject license = callTool(server, "apiro_license_status", new JsonObject());
        assertFalse(license.get("isError").getAsBoolean());
        assertTrue(license.getAsJsonObject("structuredContent").get("allowed").getAsBoolean());
        assertEquals("PRO", license.getAsJsonObject("structuredContent").get("tier").getAsString());

        JsonObject overview = callTool(server, "apiro_overview", new JsonObject());
        assertFalse(overview.get("isError").getAsBoolean());
        JsonObject projectSummary = overview.getAsJsonObject("structuredContent")
                .getAsJsonArray("projects").get(0).getAsJsonObject();
        assertEquals(2, projectSummary.get("requestCount").getAsInt());
        assertEquals(1, projectSummary.get("scenarioCount").getAsInt());
        assertEquals(1, projectSummary.get("untestedRequestCount").getAsInt());

        JsonObject projects = callTool(server, "apiro_list_projects", new JsonObject());
        assertEquals(1, projects.getAsJsonObject("structuredContent").get("total").getAsInt());

        JsonObject listArgs = new JsonObject();
        listArgs.addProperty("project", "shop");
        listArgs.addProperty("limit", 1);
        JsonObject firstPage = callTool(server, "apiro_list_requests", listArgs)
                .getAsJsonObject("structuredContent");
        assertEquals(2, firstPage.get("total").getAsInt());
        assertEquals(1, firstPage.getAsJsonArray("requests").size());
        assertTrue(firstPage.has("nextCursor"));

        JsonObject secondArgs = new JsonObject();
        secondArgs.addProperty("project", "shop");
        secondArgs.addProperty("cursor", firstPage.get("nextCursor").getAsString());
        JsonObject secondPage = callTool(server, "apiro_list_requests", secondArgs)
                .getAsJsonObject("structuredContent");
        assertEquals(1, secondPage.getAsJsonArray("requests").size());

        JsonObject showReqArgs = new JsonObject();
        showReqArgs.addProperty("project", "shop");
        showReqArgs.addProperty("requestId", "r-users");
        showReqArgs.addProperty("environment", "dev");
        JsonObject reqResult = callTool(server, "apiro_show_request", showReqArgs);
        assertFalse(reqResult.get("isError").getAsBoolean());
        assertFalse(reqResult.toString().contains(SECRET_VALUE));

        JsonObject createArgs = new JsonObject();
        createArgs.addProperty("project", "shop");
        createArgs.addProperty("requestId", "r-create");
        JsonObject createResult = callTool(server, "apiro_show_request", createArgs);
        assertFalse(createResult.toString().contains(SECRET_VALUE));
        assertTrue(createResult.getAsJsonObject("structuredContent").getAsJsonObject("body").get("text").getAsString()
                .contains("\"token\":\"***\""));

        JsonObject scenListArgs = new JsonObject();
        scenListArgs.addProperty("project", "shop");
        JsonObject scenarios = callTool(server, "apiro_list_scenarios", scenListArgs)
                .getAsJsonObject("structuredContent");
        assertEquals(1, scenarios.get("total").getAsInt());

        JsonObject showScenArgs = new JsonObject();
        showScenArgs.addProperty("project", "shop");
        showScenArgs.addProperty("scenarioId", "s-smoke");
        JsonObject scenario = callTool(server, "apiro_show_scenario", showScenArgs)
                .getAsJsonObject("structuredContent");
        assertEquals(1, scenario.getAsJsonArray("steps").size());

        JsonObject envArgs = new JsonObject();
        envArgs.addProperty("project", "shop");
        JsonArray envs = callTool(server, "apiro_list_environments", envArgs)
                .getAsJsonObject("structuredContent").getAsJsonArray("environments");
        assertEquals(3, envs.size());
        assertEquals("execute", envs.get(0).getAsJsonObject().get("access").getAsString());
        assertFalse(envs.get(0).getAsJsonObject().get("allowUnsafe").getAsBoolean());
        JsonArray devMethods = envs.get(0).getAsJsonObject().getAsJsonArray("allowedMethods");
        assertTrue(devMethods.toString().contains("GET"));
        assertFalse(devMethods.toString().contains("POST"));
        assertEquals("read", envs.get(1).getAsJsonObject().get("access").getAsString());
        assertEquals(0, envs.get(1).getAsJsonObject().getAsJsonArray("allowedMethods").size());
        assertEquals("execute", envs.get(2).getAsJsonObject().get("access").getAsString());
        assertFalse(envs.get(2).getAsJsonObject().get("allowUnsafe").getAsBoolean());
        JsonArray mockMethods = envs.get(2).getAsJsonObject().getAsJsonArray("allowedMethods");
        assertTrue(mockMethods.toString().contains("GET"));
        assertFalse(mockMethods.toString().contains("POST"));

        String scenarioText = callTool(server, "apiro_show_scenario", showScenArgs)
                .getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(scenarioText.contains("$.items[0].id"));
        assertTrue(scenarioText.contains("captures"));

        String reqText = reqResult.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(reqText.contains("lastResponseExample"));
        assertTrue(reqText.contains("$.items[0].id"));
        assertFalse(reqText.contains(SECRET_VALUE));

        JsonObject createStructured = createResult.getAsJsonObject("structuredContent");
        JsonArray mockResponses = createStructured.getAsJsonArray("mockResponses");
        assertEquals(1, mockResponses.size());
        assertEquals(201, mockResponses.get(0).getAsJsonObject().get("status").getAsInt());
        assertFalse(mockResponses.toString().contains(SECRET_VALUE));
        assertTrue(mockResponses.toString().contains("$.data.userId"));
        assertTrue(createResult.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString()
                .contains("mockResponses"));

        JsonObject varArgs = new JsonObject();
        varArgs.addProperty("project", "shop");
        JsonObject varsResult = callTool(server, "apiro_list_variables", varArgs);
        assertFalse(varsResult.toString().contains(SECRET_VALUE));
        assertTrue(varsResult.toString().contains("apiToken"));
    }

    @Test
    void deniesUnexposedProjectViaPolicy() throws Exception {
        McpServer server = createServer(Profile.EXPLORE, Set.of("shop"));
        JsonObject args = new JsonObject();
        args.addProperty("project", "other");
        JsonObject result = callTool(server, "apiro_list_requests", args);
        assertTrue(result.get("isError").getAsBoolean());
        assertTrue(result.toString().contains("POLICY_DENIED"));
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
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        JsonObject response = server.host().handleLine(
                request.toString(), new PrintStream(errBytes, true, StandardCharsets.UTF_8));
        return response.getAsJsonObject("result");
    }
}
