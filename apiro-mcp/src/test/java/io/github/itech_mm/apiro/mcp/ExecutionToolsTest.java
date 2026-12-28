package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.mcp.audit.AuditEntry;
import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.ChainedTokenSource;
import io.github.itech_mm.apiro.mcp.license.ClaimMapping;
import io.github.itech_mm.apiro.mcp.license.ClockGuard;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.Rs256TokenVerifier;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExecutionToolsTest {

    private static final String SECRET = "sk_live_exec_secret_987654";

    @TempDir
    Path tempDir;

    private record Fixture(McpServer server, Path projectFile, String projectId, Path home, AuditLog auditLog) {
    }

    private Fixture createFixture(boolean allowUnsafe, Set<String> allowHosts, int outputBytes,
                                  ExecutionGuard guard, RequestTransport transport) throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                new Variable("apiToken", SECRET, true, true)));
        Environment prod = Environment.of("prod", List.of(
                Variable.of("baseUrl", "https://prod.example.com"),
                new Variable("apiToken", SECRET, true, true)));
        Environment mock = Environment.mock("mock-env", List.of(
                Variable.of("baseUrl", "https://mock.local")));

        RequestItem listUsers = new RequestItem(
                "r-list", "List Users", HttpMethod.GET, "${baseUrl}/users",
                List.of(), List.of(), AuthConfig.bearer("${apiToken}"), RequestBody.none(), null);
        RequestItem createUser = new RequestItem(
                "r-create", "Create User", HttpMethod.POST, "${baseUrl}/users",
                List.of(), List.of(), AuthConfig.bearer("${apiToken}"),
                RequestBody.of(BodyType.JSON, "{\"name\":\"alice\"}"), null);
        RequestItem externalGet = new RequestItem(
                "r-ext", "External Call", HttpMethod.GET, "https://other.example.org/ping",
                List.of(), List.of(), null, RequestBody.none(), null);

        Assertion expect200 = new Assertion(
                Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200");
        ScenarioItem happyFlow = new ScenarioItem(
                "s-happy", "Happy Flow", List.of(),
                List.of(new Step("st-1", "r-list", "Fetch users", List.of(), List.of(expect200),
                        List.of(), List.of(), "", 0, null, 0, 0, null, null)),
                List.of(), null, null);
        ScenarioItem mixedFlow = new ScenarioItem(
                "s-mixed", "Mixed Flow", List.of(),
                List.of(
                        new Step("st-a", "r-create", "Create step", List.of(), List.of(),
                                List.of(), List.of(), "", 0, null, 0, 0, null, null),
                        new Step("st-b", "r-ext", "External step", List.of(), List.of(),
                                List.of(), List.of(), "", 0, null, 0, 0, null, null)),
                List.of(), null, null);

        Project project = Project.create("shop")
                .withEnvironments(List.of(dev, prod, mock))
                .withItems(List.of(listUsers, createUser, externalGet, happyFlow, mixedFlow));
        Path root = Files.createTempDirectory(tempDir, "fx-");
        Path projectFile = root.resolve("shop.apiro.json");
        LocalState state = LocalState.empty().withActiveEnvironment(dev.id());
        ProjectStore.save(project, state, projectFile);

        Path home = root.resolve("home");
        ProjectWorkspace workspace = ProjectWorkspace.at(home);
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));

        DefaultEntitlementService entitlements = buildEntitlements(home);
        McpServerConfig config = new McpServerConfig(
                Profile.TEST, Set.of("shop"), allowUnsafe, allowHosts, outputBytes, home, "1.0.1");
        AuditLog auditLog = AuditLog.at(home);
        ExecutionContext execution = new ExecutionContext(transport, guard, auditLog);
        McpServer server = new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements, "env", execution);
        return new Fixture(server, projectFile, project.id(), home, auditLog);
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
        payload.addProperty("lid", "LIC-EXEC");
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

    private static SendOutcome okOutcome(int status, String body) {
        ResponseData response = new ResponseData(
                status, status == 200 ? "OK" : "ERR", 25L, 10L, body.getBytes(StandardCharsets.UTF_8).length,
                1, List.of(KeyValue.of("Authorization", "Bearer " + SECRET), KeyValue.of("X-Ok", "yes")),
                List.of(), body);
        return new SendOutcome.Done(new ExchangeResult(response, null, List.of(), false, ""));
    }

    @Test
    void sendRequestRedactsTruncatesTagsMcpOriginAndWritesMetadataOnlyAudit() throws Exception {
        String longBody = "{\"token\":\"" + SECRET + "\",\"data\":\"" + "x".repeat(400) + "\"}";
        RequestTransport fake = (req, token, ssl, cookies) -> okOutcome(200, longBody);
        Fixture fx = createFixture(false, Set.of(), 120, new ExecutionGuard(), fake);

        JsonObject args = new JsonObject();
        args.addProperty("project", "shop");
        args.addProperty("requestId", "r-list");
        args.addProperty("environment", "dev");

        ToolResult result = fx.server().registry().call("apiro_send_request", args, fx.server().context());
        assertFalse(result.isError());
        JsonObject body = result.structuredContent();
        assertEquals(200, body.get("status").getAsInt());
        assertEquals("MCP", body.get("origin").getAsString());
        assertTrue(body.get("bodyTruncated").getAsBoolean());
        assertFalse(body.toString().contains(SECRET));
        assertTrue(body.has("hint"));

        List<RequestHistoryEntry> entries = RequestHistoryStore.load(fx.projectFile(), fx.projectId());
        assertEquals(1, entries.size());
        assertEquals(RequestHistoryEntry.ORIGIN_MCP, entries.get(0).origin());
        String payloadJson = RequestHistoryPayloadStore.load(fx.projectFile(), fx.projectId()).toString();
        assertFalse(payloadJson.contains(SECRET));

        List<AuditEntry> audits = fx.auditLog().readAll();
        assertEquals(1, audits.size());
        assertEquals("apiro_send_request", audits.get(0).tool());
        assertEquals("ALLOW", audits.get(0).decision());
        assertEquals("OK", audits.get(0).outcome());
        assertFalse(Files.readString(fx.auditLog().file(), StandardCharsets.UTF_8).contains(SECRET));
    }

    @Test
    void enforcesProdReadOnlyUnsafeMethodsDisallowedHostsAndSecretRejection() throws Exception {
        AtomicInteger sends = new AtomicInteger();
        RequestTransport fake = (req, token, ssl, cookies) -> {
            sends.incrementAndGet();
            return okOutcome(200, "{}");
        };
        Fixture fx = createFixture(false, Set.of(), 4096, new ExecutionGuard(), fake);

        JsonObject prodArgs = new JsonObject();
        prodArgs.addProperty("project", "shop");
        prodArgs.addProperty("requestId", "r-list");
        prodArgs.addProperty("environment", "prod");
        ToolResult prodDeny = fx.server().registry().call("apiro_send_request", prodArgs, fx.server().context());
        assertTrue(prodDeny.isError());
        assertEquals("POLICY_DENIED", prodDeny.error().code());

        JsonObject unsafeArgs = new JsonObject();
        unsafeArgs.addProperty("project", "shop");
        unsafeArgs.addProperty("requestId", "r-create");
        unsafeArgs.addProperty("environment", "dev");
        ToolResult unsafeDeny = fx.server().registry().call("apiro_send_request", unsafeArgs, fx.server().context());
        assertTrue(unsafeDeny.isError());
        assertEquals("POLICY_DENIED", unsafeDeny.error().code());

        JsonObject hostArgs = new JsonObject();
        hostArgs.addProperty("project", "shop");
        hostArgs.addProperty("requestId", "r-ext");
        hostArgs.addProperty("environment", "dev");
        ToolResult hostDeny = fx.server().registry().call("apiro_send_request", hostArgs, fx.server().context());
        assertTrue(hostDeny.isError());
        assertEquals("POLICY_DENIED", hostDeny.error().code());

        JsonObject secretArgs = new JsonObject();
        secretArgs.addProperty("project", "shop");
        secretArgs.addProperty("requestId", "r-list");
        secretArgs.addProperty("environment", "dev");
        JsonObject vars = new JsonObject();
        vars.addProperty("apiToken", "override-value");
        secretArgs.add("vars", vars);
        ToolResult secretDeny = fx.server().registry().call("apiro_send_request", secretArgs, fx.server().context());
        assertTrue(secretDeny.isError());
        assertEquals("SECRET_REQUIRED", secretDeny.error().code());

        JsonObject scenarioArgs = new JsonObject();
        scenarioArgs.addProperty("project", "shop");
        scenarioArgs.addProperty("scenarioId", "s-mixed");
        scenarioArgs.addProperty("environment", "dev");
        ToolResult mixedDeny = fx.server().registry().call("apiro_run_scenario", scenarioArgs, fx.server().context());
        assertTrue(mixedDeny.isError());
        assertEquals("POLICY_DENIED", mixedDeny.error().code());
        assertTrue(mixedDeny.error().message().contains("Create step"));
        assertTrue(mixedDeny.error().message().contains("External step"));
        assertEquals(0, sends.get());
    }

    @Test
    void runsScenarioSuiteAndCompareRunsWithProgressAndFailedStateIsNotToolError() throws Exception {
        AtomicInteger callCount = new AtomicInteger();
        RequestTransport fake = (req, token, ssl, cookies) -> {
            int n = callCount.incrementAndGet();
            return n == 1 ? okOutcome(200, "{\"ok\":true}") : okOutcome(500, "{\"ok\":false}");
        };
        Fixture fx = createFixture(false, Set.of(), 4096, new ExecutionGuard(), fake);

        List<String> progressMessages = new ArrayList<>();
        ProgressListener listener = (progress, total, message) -> progressMessages.add(message);

        JsonObject runArgs = new JsonObject();
        runArgs.addProperty("project", "shop");
        runArgs.addProperty("scenarioId", "s-happy");
        runArgs.addProperty("environment", "dev");
        runArgs.addProperty("reportDir", "reports");

        ToolResult pass = fx.server().registry().call(
                "apiro_run_scenario", runArgs, fx.server().context().withCall(new CancelToken(), listener));
        assertFalse(pass.isError());
        assertEquals("PASSED", pass.structuredContent().get("state").getAsString());
        assertTrue(pass.structuredContent().has("reports"));
        assertTrue(pass.structuredContent().has("timing"));
        JsonObject timing = pass.structuredContent().getAsJsonObject("timing");
        assertTrue(timing.has("totalMillis"));
        assertTrue(timing.has("stepSumMillis"));
        assertTrue(timing.has("overheadMillis"));
        assertTrue(timing.has("configuredDelayMillis"));
        assertTrue(timing.has("wallMillis"));
        assertFalse(progressMessages.isEmpty());

        ToolResult fail = fx.server().registry().call("apiro_run_scenario", runArgs, fx.server().context());
        assertFalse(fail.isError());
        assertEquals("FAILED", fail.structuredContent().get("state").getAsString());
        assertEquals(2, RunHistoryStore.load(fx.projectFile(), fx.projectId(), "s-happy").size());

        JsonObject cmpArgs = new JsonObject();
        cmpArgs.addProperty("project", "shop");
        cmpArgs.addProperty("scenarioId", "s-happy");
        ToolResult cmp = fx.server().registry().call("apiro_compare_runs", cmpArgs, fx.server().context());
        assertFalse(cmp.isError());
        assertEquals(1, cmp.structuredContent().getAsJsonArray("newlyFailing").size());

        JsonObject suiteArgs = new JsonObject();
        suiteArgs.addProperty("project", "shop");
        suiteArgs.addProperty("environment", "dev");
        JsonArray ids = new JsonArray();
        ids.add("s-happy");
        suiteArgs.add("scenarioIds", ids);
        ToolResult suite = fx.server().registry().call("apiro_run_suite", suiteArgs, fx.server().context());
        assertFalse(suite.isError());
        assertEquals(1, suite.structuredContent().get("total").getAsInt());
    }

    @Test
    void enforcesCancellationProgressNotificationsRateLimitAndSendBudget() throws Exception {
        RequestTransport cancellingFake = (PreparedRequest req, CancelToken token, boolean ssl, boolean cookies) -> {
            if (token.isCancelled()) {
                return new SendOutcome.Cancelled();
            }
            return okOutcome(200, "{\"ok\":true}");
        };
        ExecutionGuard tightGuard = new ExecutionGuard(5_000L, 1, 2, 1, System::currentTimeMillis);
        Fixture fx = createFixture(false, Set.of(), 4096, tightGuard, cancellingFake);

        ByteArrayOutputStream notifBytes = new ByteArrayOutputStream();
        PrintStream notifOut = new PrintStream(notifBytes, true, StandardCharsets.UTF_8);
        String rpc = "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{"
                + "\"name\":\"apiro_run_scenario\","
                + "\"arguments\":{\"project\":\"shop\",\"scenarioId\":\"s-happy\",\"environment\":\"dev\"},"
                + "\"_meta\":{\"progressToken\":\"pt-1\"}}}";
        JsonObject resp = fx.server().host().handleLine(rpc, new PrintStream(new ByteArrayOutputStream()), notifOut);
        assertTrue(resp.has("result"));
        String notifications = notifBytes.toString(StandardCharsets.UTF_8);
        assertTrue(notifications.contains("notifications/progress"));
        assertTrue(notifications.contains("pt-1"));

        JsonObject sendArgs = new JsonObject();
        sendArgs.addProperty("project", "shop");
        sendArgs.addProperty("requestId", "r-list");
        sendArgs.addProperty("environment", "dev");
        ToolResult budgetDenied = fx.server().registry().call("apiro_send_request", sendArgs, fx.server().context());
        assertTrue(budgetDenied.isError());
        assertEquals("RATE_LIMITED", budgetDenied.error().code());

        ToolResult rateDenied = fx.server().registry().call("apiro_send_request", sendArgs, fx.server().context());
        assertTrue(rateDenied.isError());
        assertEquals("RATE_LIMITED", rateDenied.error().code());

        CancelToken preCancelled = new CancelToken();
        preCancelled.cancel();
        Fixture cancelFx = createFixture(false, Set.of(), 4096, new ExecutionGuard(), cancellingFake);
        ToolResult cancelled = cancelFx.server().registry().call(
                "apiro_send_request", sendArgs, cancelFx.server().context().withCall(preCancelled, ProgressListener.NONE));
        assertTrue(cancelled.isError());
        assertEquals("CANCELLED", cancelled.error().code());

        JsonObject badReport = new JsonObject();
        badReport.addProperty("project", "shop");
        badReport.addProperty("scenarioId", "s-happy");
        badReport.addProperty("environment", "dev");
        badReport.addProperty("reportDir", "../escape");
        ToolResult escaped = cancelFx.server().registry().call("apiro_run_scenario", badReport, cancelFx.server().context());
        assertTrue(escaped.isError());
        assertEquals("POLICY_DENIED", escaped.error().code());
        JsonObject parsedNotif = JsonParser.parseString(notifications.strip().split("\n")[0]).getAsJsonObject();
        assertEquals("notifications/progress", parsedNotif.get("method").getAsString());
    }
}
