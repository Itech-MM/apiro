package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.ChainedTokenSource;
import io.github.itech_mm.apiro.mcp.license.ClaimMapping;
import io.github.itech_mm.apiro.mcp.license.ClockGuard;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.Rs256TokenVerifier;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.service.assist.ProposalBackupStore;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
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
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.service.assist.FileProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalApplier;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.project.ProjectTree;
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
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProposalToolsTest {

    @TempDir
    Path tempDir;

    private record Fixture(McpServer server, Path projectFile, Path home, Project project) {
    }

    private Fixture createFixture(Profile profile, boolean includeWriteFeature) throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com")));
        Environment mock = Environment.mock("mock-env", List.of(
                Variable.of("baseUrl", "https://mock.local")));
        RequestItem health = new RequestItem(
                "r-health", "Health", HttpMethod.GET, "${baseUrl}/health",
                List.of(), List.of(), null, RequestBody.none(), null);
        RequestItem orders = new RequestItem(
                "r-orders", "List Orders", HttpMethod.GET, "${baseUrl}/orders",
                List.of(), List.of(), null, RequestBody.none(), null);
        ScenarioItem smoke = new ScenarioItem(
                "s-smoke", "Smoke", List.of(),
                List.of(new Step("st-1", "r-health", "Check health", List.of(),
                        List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                        List.of(), List.of(), "", 0, null, 0, 0, null, null)),
                List.of(), null, null);
        MockRule healthMock = new MockRule(
                "m-health", "Health mock", true, 10, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/health"),
                List.of(MockResponse.of(200, "{\"status\":\"UP\"}")),
                "", false);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev, mock))
                .withItems(List.of(health, orders, smoke))
                .withMocks(List.of(healthMock));

        Path root = Files.createTempDirectory(tempDir, "prop-");
        Path projectFile = root.resolve("shop.apiro.json");
        ProjectStore.save(project, LocalState.empty().withActiveEnvironment(dev.id()), projectFile);
        Path home = root.resolve("home");
        ProjectWorkspace workspace = ProjectWorkspace.at(home);
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));
        DefaultEntitlementService entitlements = buildEntitlements(home, includeWriteFeature);
        McpServerConfig config = new McpServerConfig(
                profile, Set.of("shop"), false, Set.of(), 65536, home, "1.0.1");
        ExecutionContext execution = new ExecutionContext(null, new ExecutionGuard(), AuditLog.at(home));
        McpServer server = new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements, "env", execution);
        return new Fixture(server, projectFile, home, project);
    }

    private static DefaultEntitlementService buildEntitlements(Path home, boolean includeWrite) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair keys = gen.generateKeyPair();
        Instant now = Instant.now();
        JsonObject header = new JsonObject();
        header.addProperty("typ", "JWT");
        header.addProperty("alg", "RS256");
        JsonObject payload = new JsonObject();
        payload.addProperty("lid", "LIC-PROP");
        payload.addProperty("prd", "APIRO");
        payload.addProperty("pkg", "PRO");
        JsonArray feats = new JsonArray();
        feats.add("mcp");
        if (includeWrite) {
            feats.add("mcp-write");
        }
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
    void gatesAuthorToolsByProfileAndMcpWriteFeature() throws Exception {
        assertEquals(20, createFixture(Profile.EXPLORE, true).server().registry().list().size());
        assertEquals(26, createFixture(Profile.TEST, true).server().registry().list().size());
        assertEquals(26, createFixture(Profile.BUILD, false).server().registry().list().size());
        assertEquals(33, createFixture(Profile.BUILD, true).server().registry().list().size());
    }

    @Test
    void computesCoverageAndValidatesAndVerifiesProposalsAndDetectsStale() throws Exception {
        Fixture fx = createFixture(Profile.BUILD, true);

        JsonObject covArgs = new JsonObject();
        covArgs.addProperty("project", "shop");
        JsonObject cov = callTool(fx.server(), "apiro_coverage", covArgs);
        assertFalse(cov.get("isError").getAsBoolean());
        JsonObject covBody = cov.getAsJsonObject("structuredContent");
        assertEquals(2, covBody.get("totalRequests").getAsInt());
        assertEquals(1, covBody.get("coveredRequests").getAsInt());
        assertEquals(1, covBody.get("uncoveredRequests").getAsInt());
        assertFalse(covBody.get("manifestLoaded").getAsBoolean());
        assertEquals(0, covBody.get("linkedManifestEndpoints").getAsInt());
        assertTrue(covBody.has("manifestNote"));

        // Reject delete & secret proposals
        JsonArray badChanges = new JsonArray();
        JsonObject del = new JsonObject();
        del.addProperty("type", "DeleteRequest");
        del.addProperty("targetId", "r-orders");
        badChanges.add(del);

        JsonObject secret = new JsonObject();
        secret.addProperty("type", "SetVariable");
        JsonObject secretPayload = new JsonObject();
        secretPayload.addProperty("key", "apiToken");
        secretPayload.addProperty("value", "shh");
        secretPayload.addProperty("secret", true);
        secret.add("payload", secretPayload);
        badChanges.add(secret);

        JsonObject badArgs = new JsonObject();
        badArgs.addProperty("project", "shop");
        badArgs.addProperty("title", "Bad proposal");
        badArgs.add("changes", badChanges);
        JsonObject badRes = callTool(fx.server(), "apiro_propose_changes", badArgs)
                .getAsJsonObject("structuredContent");
        assertFalse(badRes.getAsJsonObject("validation").get("valid").getAsBoolean());
        assertEquals(2, badRes.getAsJsonObject("validation").getAsJsonArray("errors").size());

        // Valid proposal with in-memory verification against mock-env
        JsonArray goodChanges = new JsonArray();
        JsonObject newReq = new JsonObject();
        newReq.addProperty("id", "c-req");
        newReq.addProperty("type", "CreateRequest");
        newReq.addProperty("summary", "Add ping request");
        JsonObject reqPayload = new JsonObject();
        reqPayload.addProperty("id", "r-ping");
        reqPayload.addProperty("name", "Ping");
        reqPayload.addProperty("method", "GET");
        reqPayload.addProperty("url", "${baseUrl}/health");
        newReq.add("payload", reqPayload);
        goodChanges.add(newReq);

        JsonObject newScn = new JsonObject();
        newScn.addProperty("id", "c-scn");
        newScn.addProperty("type", "CreateScenario");
        newScn.addProperty("summary", "Add health regression scenario");
        JsonObject scnPayload = new JsonObject();
        scnPayload.addProperty("name", "Health Regression");
        JsonArray steps = new JsonArray();
        JsonObject st = new JsonObject();
        st.addProperty("requestId", "r-health");
        st.addProperty("name", "Check health");
        JsonArray asserts = new JsonArray();
        JsonObject a = new JsonObject();
        a.addProperty("source", "STATUS");
        a.addProperty("operator", "EQUALS");
        a.addProperty("expected", "200");
        asserts.add(a);
        st.add("assertions", asserts);
        steps.add(st);
        scnPayload.add("steps", steps);
        newScn.add("payload", scnPayload);
        goodChanges.add(newScn);

        JsonObject goodArgs = new JsonObject();
        goodArgs.addProperty("project", "shop");
        goodArgs.addProperty("title", "Add Ping & Regression");
        goodArgs.add("changes", goodChanges);
        goodArgs.addProperty("verifyEnvironment", "mock-env");

        JsonObject goodRes = callTool(fx.server(), "apiro_propose_changes", goodArgs)
                .getAsJsonObject("structuredContent");
        assertTrue(goodRes.getAsJsonObject("validation").get("valid").getAsBoolean());
        assertEquals("PENDING", goodRes.get("status").getAsString());
        assertTrue(goodRes.getAsJsonObject("verification").get("attempted").getAsBoolean());
        assertEquals("PASSED", goodRes.getAsJsonObject("verification").get("outcome").getAsString());
        String proposalId = goodRes.get("id").getAsString();

        // Base project file must remain untouched
        Project onDisk = ProjectStore.open(fx.projectFile()).project();
        assertTrue(onDisk.findItem("r-ping").isEmpty());

        // Partial apply on immutable copy
        ProposalSet stored = FileProposalStore.at(fx.home()).find("shop", proposalId).orElseThrow();
        Project partial = ProposalApplier.applySelected(onDisk, stored.changes(), Set.of("c-req"));
        assertTrue(partial.findItem("r-ping").isPresent());
        assertTrue(onDisk.findItem("r-ping").isEmpty());

        // Modify project on disk -> proposal automatically reports STALE
        ProjectStore.save(onDisk.withVariables(List.of(Variable.of("changed", "yes"))),
                LocalState.empty(), fx.projectFile());
        JsonObject getArgs = new JsonObject();
        getArgs.addProperty("project", "shop");
        getArgs.addProperty("id", proposalId);
        JsonObject staleRes = callTool(fx.server(), "apiro_get_proposal", getArgs)
                .getAsJsonObject("structuredContent");
        assertEquals("STALE", staleRes.get("status").getAsString());
    }

    @Test
    void suggestsScenariosFromRequestHistory() throws Exception {
        Fixture fx = createFixture(Profile.BUILD, true);
        RequestHistoryEntry entry = new RequestHistoryEntry(
                "h-1", "r-health", "Health", "GET", "${baseUrl}/health", "dev",
                System.currentTimeMillis(), 200, 12L, 15L, "", false, "", "APP");
        RequestHistoryStore.save(fx.projectFile(), fx.project().id(), List.of(entry));

        JsonObject args = new JsonObject();
        args.addProperty("project", "shop");
        args.addProperty("name", "History Draft");
        JsonObject result = callTool(fx.server(), "apiro_suggest_scenarios", args);
        assertFalse(result.get("isError").getAsBoolean());
        JsonObject body = result.getAsJsonObject("structuredContent");
        assertEquals("PENDING", body.get("status").getAsString());
        assertEquals(1, body.getAsJsonArray("changes").size());
        assertEquals(ProposedChange.CREATE_SCENARIO,
                body.getAsJsonArray("changes").get(0).getAsJsonObject().get("type").getAsString());
    }

    @Test
    void supportsStepOverridesAuthNameKeysAndShowScenarioDetails() throws Exception {
        Fixture fx = createFixture(Profile.BUILD, true);
        Project base = ProjectStore.open(fx.projectFile()).project();

        JsonObject q1 = new JsonObject();
        q1.addProperty("name", "id");
        q1.addProperty("value", "${userId}");
        q1.addProperty("enabled", true);
        JsonObject q2 = new JsonObject();
        q2.addProperty("key", "debug");
        q2.addProperty("value", "1");
        q2.addProperty("enabled", false);
        JsonArray query = new JsonArray();
        query.add(q1);
        query.add(q2);

        JsonObject h1 = new JsonObject();
        h1.addProperty("name", "X-Trace");
        h1.addProperty("value", "${traceId}");
        JsonArray headers = new JsonArray();
        headers.add(h1);

        JsonObject auth = new JsonObject();
        auth.addProperty("type", "BEARER");
        auth.addProperty("token", "${apiToken}");

        JsonObject field = new JsonObject();
        field.addProperty("path", "status");
        field.addProperty("type", "STRING");
        field.addProperty("value", "active");
        JsonArray fields = new JsonArray();
        fields.add(field);
        JsonObject bodyOverride = new JsonObject();
        bodyOverride.addProperty("mode", "PATCH");
        bodyOverride.add("fields", fields);

        JsonObject step = new JsonObject();
        step.addProperty("id", "step-1");
        step.addProperty("requestId", "r-health");
        step.addProperty("name", "Fetch with overrides");
        step.addProperty("urlOverride", "${baseUrl}/users/${userId}");
        step.add("query", query);
        step.add("headers", headers);
        step.add("auth", auth);
        step.add("bodyOverride", bodyOverride);
        step.addProperty("delayMillis", 250);
        step.addProperty("onFailure", "CONTINUE");

        JsonArray steps = new JsonArray();
        steps.add(step);
        JsonObject payload = new JsonObject();
        payload.addProperty("id", "sc-ov");
        payload.addProperty("name", "Override Scenario");
        payload.add("steps", steps);

        ProposedChange change = new ProposedChange("c-ov", ProposedChange.CREATE_SCENARIO, "Overrides", "", payload);
        Validation valid = ProposalValidator.validate(base, List.of(change));
        assertTrue(valid.valid(), "Expected valid proposal: " + valid.errors());

        Project applied = ProposalApplier.applyAll(base, List.of(change));
        ScenarioItem scenario = (ScenarioItem) applied.findItem("sc-ov").orElseThrow();
        Step saved = scenario.findStep("step-1").orElseThrow();
        assertEquals("${baseUrl}/users/${userId}", saved.urlOverride());
        assertEquals(2, saved.query().size());
        assertEquals("id", saved.query().get(0).key());
        assertTrue(saved.query().get(0).enabled());
        assertEquals("debug", saved.query().get(1).key());
        assertFalse(saved.query().get(1).enabled());
        assertEquals("X-Trace", saved.headers().get(0).key());
        assertEquals(AuthType.BEARER, saved.auth().type());
        assertEquals("${apiToken}", saved.auth().token());
        assertEquals(1, saved.bodyOverride().fields().size());

        // Reject literal secret in step auth and REPLACE without text
        JsonObject badAuth = new JsonObject();
        badAuth.addProperty("type", "BEARER");
        badAuth.addProperty("token", "hardcoded-secret-123");
        JsonObject badStep = new JsonObject();
        badStep.addProperty("requestId", "r-health");
        badStep.add("auth", badAuth);
        JsonObject badReplace = new JsonObject();
        badReplace.addProperty("mode", "REPLACE");
        badStep.add("bodyOverride", badReplace);
        Validation invalid = ProposalValidator.validate(base, List.of(
                new ProposedChange("c-bad", ProposedChange.ADD_SCENARIO_STEP, "Bad", "sc-ov", badStep)));
        assertFalse(invalid.valid());
        assertTrue(invalid.errors().stream().anyMatch(e -> e.contains("${variable}")));
        assertTrue(invalid.errors().stream().anyMatch(e -> e.contains("REPLACE")));

        // Verify ShowScenarioTool exposes overrides while preserving placeholders
        ProjectStore.save(applied, LocalState.empty(), fx.projectFile());
        JsonObject showArgs = new JsonObject();
        showArgs.addProperty("project", "shop");
        showArgs.addProperty("scenarioId", "sc-ov");
        JsonObject shown = callTool(fx.server(), "apiro_show_scenario", showArgs)
                .getAsJsonObject("structuredContent");
        JsonObject shownStep = shown.getAsJsonArray("steps").get(0).getAsJsonObject();
        assertEquals("${baseUrl}/users/${userId}", shownStep.get("urlOverride").getAsString());
        assertEquals(2, shownStep.getAsJsonArray("query").size());
        assertEquals(1, shownStep.getAsJsonArray("headers").size());
        assertEquals("BEARER", shownStep.getAsJsonObject("auth").get("type").getAsString());
        assertEquals("${apiToken}", shownStep.getAsJsonObject("auth").get("token").getAsString());
        assertEquals(1, shownStep.getAsJsonObject("bodyOverride").getAsJsonArray("fields").size());
        assertEquals(250, shownStep.get("delayMillis").getAsInt());
        assertEquals("CONTINUE", shownStep.get("onFailure").getAsString());

        // Clear auth & urlOverride via UpdateScenarioStep
        JsonObject clearPayload = new JsonObject();
        clearPayload.addProperty("scenarioId", "sc-ov");
        clearPayload.addProperty("stepId", "step-1");
        clearPayload.addProperty("urlOverride", "");
        clearPayload.add("auth", com.google.gson.JsonNull.INSTANCE);
        Project cleared = ProposalApplier.applyAll(applied, List.of(
                new ProposedChange("c-clr", ProposedChange.UPDATE_SCENARIO_STEP, "Clear", "sc-ov", clearPayload)));
        Step clearedStep = ((ScenarioItem) cleared.findItem("sc-ov").orElseThrow()).findStep("step-1").orElseThrow();
        assertEquals("", clearedStep.urlOverride());
        assertTrue(clearedStep.auth() == null);
    }

    @Test
    void newScenarioStepsSnapshotOriginalRequestDefaultsWhenOmitted() {
        RequestItem original = new RequestItem(
                "r-snap",
                "Create Item",
                HttpMethod.POST,
                "${baseUrl}/items",
                List.of(KeyValue.of("page", "1"), new KeyValue("debug", "true", false)),
                List.of(KeyValue.of("X-Req", "yes")),
                AuthConfig.inherit(),
                RequestBody.of(BodyType.JSON, "{\"name\":\"alpha\"}"),
                null);
        Folder folder = new Folder(
                "f-snap",
                "API",
                AuthConfig.bearer("${token}"),
                List.of(KeyValue.of("X-Folder", "inherited")),
                null,
                null,
                List.of(original),
                null,
                null);
        ScenarioItem scenario = new ScenarioItem(
                "sc-snap", "Snap", List.of(), List.of(), List.of(), OnFailure.STOP, null);
        Project project = new Project(
                Project.FORMAT, Project.CURRENT_VERSION, "p-snap", "Snap", "",
                null, null, List.of(), List.of(), List.of(),
                List.of(folder, scenario));

        JsonObject minimalStep = new JsonObject();
        minimalStep.addProperty("id", "step-snap");
        minimalStep.addProperty("requestId", "r-snap");
        minimalStep.addProperty("name", "Snapshot step");

        Project applied = ProposalApplier.applyAll(project, List.of(
                new ProposedChange("c-snap", ProposedChange.ADD_SCENARIO_STEP, "Add", "sc-snap", minimalStep)));
        Step saved = ((ScenarioItem) applied.findItem("sc-snap").orElseThrow()).findStep("step-snap").orElseThrow();
        assertEquals("${baseUrl}/items", saved.urlOverride());
        assertEquals(2, saved.query().size());
        assertEquals(2, saved.headers().size());
        assertEquals(BodyOverride.Mode.REPLACE, saved.bodyOverride().mode());
        assertEquals("{\"name\":\"alpha\"}", saved.bodyOverride().text());
        assertTrue(saved.auth() == null);
    }

    @Test
    void validatesJsonAndXmlBodiesInSetBodyMockRuleAndReplaceOverride() {
        RequestItem xmlReq = new RequestItem(
                "r-xml", "XML Req", HttpMethod.POST, "https://example.test/xml",
                List.of(), List.of(), null, RequestBody.of(BodyType.XML, "<root/>"), null);
        ScenarioItem sc = new ScenarioItem(
                "sc-xml", "XML Flow", List.of(),
                List.of(new Step("st-1", "r-xml", "Call", List.of(), List.of(),
                        List.of(), List.of(), "", 0, null, 0, 0, null, null)),
                List.of(), null, null);
        Project project = new Project(
                Project.FORMAT, Project.CURRENT_VERSION, "p-xml", "XML", "",
                null, null, List.of(), List.of(), List.of(),
                List.of(xmlReq, sc), List.of(), List.of(), List.of(), null);

        JsonObject badXmlBody = new JsonObject();
        badXmlBody.addProperty("bodyType", "XML");
        badXmlBody.addProperty("text", "<order><item>Book</order>");

        JsonObject badXmlVar = new JsonObject();
        badXmlVar.addProperty("bodyType", "XML");
        badXmlVar.addProperty("text", "<user><id>${}</id></user>");

        JsonObject badMock = new JsonObject();
        badMock.addProperty("name", "Bad XML Mock");
        badMock.addProperty("path", "/xml");
        badMock.addProperty("responseBody", "<root><a></root>");

        JsonObject badOverride = new JsonObject();
        badOverride.addProperty("mode", "REPLACE");
        badOverride.addProperty("text", "{\"broken\": }");
        JsonObject stepUpdate = new JsonObject();
        stepUpdate.addProperty("scenarioId", "sc-xml");
        stepUpdate.addProperty("stepId", "st-1");
        stepUpdate.add("bodyOverride", badOverride);

        Validation validation = ProposalValidator.validate(project, List.of(
                new ProposedChange("c1", ProposedChange.SET_BODY, "Bad XML", "r-xml", badXmlBody),
                new ProposedChange("c2", ProposedChange.SET_BODY, "Bad var", "r-xml", badXmlVar),
                new ProposedChange("c3", ProposedChange.ADD_MOCK_RULE, "Bad mock", "", badMock),
                new ProposedChange("c4", ProposedChange.UPDATE_SCENARIO_STEP, "Bad ov", "sc-xml", stepUpdate)));
        assertTrue(validation.valid());
        assertEquals(4, validation.warnings().size());
        assertTrue(validation.warnings().get(0).contains("Invalid XML body"));
        assertTrue(validation.warnings().get(1).contains("Invalid XML body"));
        assertTrue(validation.warnings().get(2).contains("Invalid XML body"));
        assertTrue(validation.warnings().get(3).contains("Invalid JSON body"));
    }

    @Test
    void proposeChangesAutoApplyCreatesBackupSupportsPreviewOnlyAndSkipsInvalid() throws Exception {
        Fixture f = createFixture(Profile.BUILD, true);
        String originalHash = ProposalValidator.projectHash(f.project());

        // 1. Default review mode stays PENDING and does not modify project
        JsonObject validArgs = new JsonObject();
        validArgs.addProperty("project", "shop");
        validArgs.addProperty("title", "Add health note");
        JsonArray validChanges = new JsonArray();
        JsonObject mockChange = new JsonObject();
        mockChange.addProperty("id", "c1");
        mockChange.addProperty("type", ProposedChange.ADD_MOCK_RULE);
        mockChange.addProperty("summary", "Add ping mock");
        JsonObject mockPayload = new JsonObject();
        mockPayload.addProperty("name", "Ping mock");
        mockPayload.addProperty("method", "GET");
        mockPayload.addProperty("path", "/ping");
        mockPayload.addProperty("status", 200);
        mockPayload.addProperty("responseBody", "{\"ok\":true}");
        mockChange.add("payload", mockPayload);
        validChanges.add(mockChange);
        validArgs.add("changes", validChanges);

        JsonObject reviewRes = callTool(f.server(), "apiro_propose_changes", validArgs);
        JsonObject reviewData = reviewRes.getAsJsonObject("structuredContent");
        assertEquals("PENDING", reviewData.get("status").getAsString());
        assertFalse(reviewData.get("applied").getAsBoolean());
        assertFalse(reviewData.has("autoApplySkipReason"));
        assertEquals(originalHash, ProposalValidator.projectHash(ProjectStore.open(f.projectFile()).project()));

        // 2. Enable auto-apply in mcp-policy.json (takes effect immediately without server restart)
        McpPolicyFile.setProjectWriteMode(f.home(), "shop", McpPolicyFile.WRITE_MODE_AUTO_APPLY);
        assertTrue(McpPolicyFile.isAutoApply(f.home(), "shop"));

        // 3. previewOnly: true stays PENDING even when auto-apply is enabled
        JsonObject previewArgs = validArgs.deepCopy();
        previewArgs.addProperty("previewOnly", true);
        JsonObject previewRes = callTool(f.server(), "apiro_propose_changes", previewArgs);
        JsonObject previewData = previewRes.getAsJsonObject("structuredContent");
        assertEquals("PENDING", previewData.get("status").getAsString());
        assertFalse(previewData.get("applied").getAsBoolean());
        assertEquals("preview_only", previewData.get("autoApplySkipReason").getAsString());

        // 4. Invalid proposal stays PENDING even when auto-apply is enabled
        JsonObject invalidArgs = new JsonObject();
        invalidArgs.addProperty("project", "shop");
        invalidArgs.addProperty("title", "Broken ref");
        JsonArray badChanges = new JsonArray();
        JsonObject badChange = new JsonObject();
        badChange.addProperty("id", "bad1");
        badChange.addProperty("type", ProposedChange.SET_BODY);
        badChange.addProperty("targetId", "does-not-exist");
        badChange.add("payload", new JsonObject());
        badChanges.add(badChange);
        invalidArgs.add("changes", badChanges);
        JsonObject invalidRes = callTool(f.server(), "apiro_propose_changes", invalidArgs);
        JsonObject invalidData = invalidRes.getAsJsonObject("structuredContent");
        assertEquals("PENDING", invalidData.get("status").getAsString());
        assertFalse(invalidData.get("applied").getAsBoolean());
        assertEquals("invalid_proposal", invalidData.get("autoApplySkipReason").getAsString());

        // 5. Valid proposal auto-applies, creates backup, and backup restores exact original project
        JsonObject autoRes = callTool(f.server(), "apiro_propose_changes", validArgs);
        JsonObject autoData = autoRes.getAsJsonObject("structuredContent");
        assertEquals("AUTO_APPLIED", autoData.get("status").getAsString());
        assertTrue(autoData.get("applied").getAsBoolean());
        String backupId = autoData.get("backupId").getAsString();
        assertEquals(autoData.get("id").getAsString(), backupId);

        Project modified = ProjectStore.open(f.projectFile()).project();
        assertFalse(originalHash.equals(ProposalValidator.projectHash(modified)));
        assertTrue(ProposalBackupStore.at(f.home()).exists("shop", backupId));

        ProjectStore.Opened current = ProjectStore.open(f.projectFile());
        Optional<Project> restored = ProposalBackupStore.at(f.home()).load("shop", backupId, current.state());
        assertTrue(restored.isPresent());
        assertEquals(originalHash, ProposalValidator.projectHash(restored.get()));
    }

    @Test
    void scenarioVariablesAndDatasetAreExposedAndEditableViaProposals() throws Exception {
        Fixture f = createFixture(Profile.BUILD, true);
        ScenarioItem baseScenario = new ScenarioItem(
                "s-vars", "Vars Flow",
                List.of(Variable.of("userId", "42")),
                List.of(), List.of(), null,
                DatasetConfig.ofFile("data/users.csv"));
        ProjectStore.Opened opened = ProjectStore.open(f.projectFile());
        List<io.github.itech_mm.apiro.model.ProjectItem> nextItems = new java.util.ArrayList<>(opened.project().items());
        nextItems.add(baseScenario);
        ProjectStore.save(opened.project().withItems(nextItems), opened.state(), f.projectFile());

        // apiro_list_variables includes scenario scope and filters by scenarioId
        JsonObject listArgs = new JsonObject();
        listArgs.addProperty("project", "shop");
        listArgs.addProperty("scenarioId", "s-vars");
        JsonObject listData = callTool(f.server(), "apiro_list_variables", listArgs)
                .getAsJsonObject("structuredContent");
        JsonArray vars = listData.getAsJsonArray("variables");
        boolean foundScenarioVar = false;
        for (int i = 0; i < vars.size(); i++) {
            JsonObject v = vars.get(i).getAsJsonObject();
            if ("userId".equals(v.get("name").getAsString())
                    && v.get("scope").getAsString().startsWith("scenario:")) {
                foundScenarioVar = true;
            }
        }
        assertTrue(foundScenarioVar);

        // apiro_explain_variable resolves scenario scope & notes configured dataset
        JsonObject explainArgs = new JsonObject();
        explainArgs.addProperty("project", "shop");
        explainArgs.addProperty("scenarioId", "s-vars");
        explainArgs.addProperty("name", "userId");
        JsonObject explainData = callTool(f.server(), "apiro_explain_variable", explainArgs)
                .getAsJsonObject("structuredContent");
        assertTrue(explainData.get("found").getAsBoolean());
        assertEquals("scenario:Vars Flow", explainData.get("winnerScope").getAsString());
        assertEquals("42", explainData.get("winnerValue").getAsString());
        assertTrue(explainData.getAsJsonArray("trace").toString().contains("\"dataset\""));

        // apiro_show_scenario returns full datasetConfig
        JsonObject showArgs = new JsonObject();
        showArgs.addProperty("project", "shop");
        showArgs.addProperty("scenarioId", "s-vars");
        JsonObject showData = callTool(f.server(), "apiro_show_scenario", showArgs)
                .getAsJsonObject("structuredContent");
        assertEquals("data/users.csv", showData.get("dataset").getAsString());
        assertEquals("data/users.csv", showData.getAsJsonObject("datasetConfig").get("filePath").getAsString());
        assertTrue(showData.getAsJsonObject("datasetConfig").get("hasHeader").getAsBoolean());

        // SetVariable with scenarioId updates scenario.variables() cleanly
        JsonObject payload = new JsonObject();
        payload.addProperty("scenarioId", "s-vars");
        payload.addProperty("key", "role");
        payload.addProperty("value", "admin");
        ProposedChange setScenVar = new ProposedChange("sv1", ProposedChange.SET_VARIABLE, "Set role", "s-vars", payload);
        Project current = ProjectStore.open(f.projectFile()).project();
        Validation ok = ProposalValidator.validate(current, List.of(setScenVar));
        assertTrue(ok.valid());
        Project updated = ProposalApplier.applyAll(current, List.of(setScenVar));
        ScenarioItem updatedScenario = (ScenarioItem) updated.findItem("s-vars").orElseThrow();
        assertTrue(updatedScenario.variables().stream()
                .anyMatch(v -> v.key().equals("role") && v.value().equals("admin")));
        assertEquals("data/users.csv", updatedScenario.dataset().filePath());

        // CreateScenario rejects secret variables
        JsonObject secretVar = new JsonObject();
        secretVar.addProperty("key", "apiKey");
        secretVar.addProperty("value", "raw-secret");
        secretVar.addProperty("secret", true);
        JsonArray badVars = new JsonArray();
        badVars.add(secretVar);
        JsonObject badCreate = new JsonObject();
        badCreate.addProperty("name", "Bad");
        badCreate.add("variables", badVars);
        Validation rejected = ProposalValidator.validate(current,
                List.of(new ProposedChange("cs1", ProposedChange.CREATE_SCENARIO, "Bad", "", badCreate)));
        assertFalse(rejected.valid());
    }

    @Test
    void warnsOnUndefinedVariablesAndMissingExtractorsAndSupportsScenarioDeletes() {
        RequestItem login = new RequestItem(
                "r-login", "Login", HttpMethod.POST, "https://api.example.com/login",
                List.of(), List.of(), AuthConfig.none(), RequestBody.none(), null);
        RequestItem me = new RequestItem(
                "r-me", "Me", HttpMethod.GET, "https://api.example.com/me",
                List.of(), List.of(), AuthConfig.none(), RequestBody.none(), null);
        Step s1 = new Step("st-1", "r-login", "Login", null, null, null, 0, null, 0, 0);
        Step s2 = new Step("st-2", "r-me", "Me", null, null, null, 0, null, 0, 0);
        Edge e1 = new Edge("e-1", "st-1", "st-2", EdgeCondition.ALWAYS, "next");
        ScenarioItem sc = new ScenarioItem(
                "sc-del", "Flow", List.of(), List.of(s1, s2), List.of(e1), OnFailure.CONTINUE, null);
        Project project = Project.create("shop").withItems(List.of(login, me, sc));

        JsonObject addStepPayload = new JsonObject();
        addStepPayload.addProperty("scenarioId", "sc-del");
        addStepPayload.addProperty("requestId", "r-me");
        JsonArray headers = new JsonArray();
        JsonObject authHeader = new JsonObject();
        authHeader.addProperty("key", "Authorization");
        authHeader.addProperty("value", "Bearer ${current_token}");
        headers.add(authHeader);
        addStepPayload.add("headers", headers);

        JsonObject addEdgePayload = new JsonObject();
        addEdgePayload.addProperty("scenarioId", "sc-del");
        addEdgePayload.addProperty("from", "st-1");
        addEdgePayload.addProperty("to", "st-2");
        JsonObject cond = new JsonObject();
        cond.addProperty("mode", "ALL");
        JsonArray rules = new JsonArray();
        JsonObject rule = new JsonObject();
        rule.addProperty("source", "VARIABLE");
        rule.addProperty("expression", "current_token");
        rule.addProperty("operator", "NOT_EMPTY");
        rules.add(rule);
        cond.add("rules", rules);
        addEdgePayload.add("condition", cond);

        Validation warned = ProposalValidator.validate(project, List.of(
                new ProposedChange("w1", ProposedChange.ADD_SCENARIO_STEP, "Add step", "sc-del", addStepPayload),
                new ProposedChange("w2", ProposedChange.ADD_EDGE, "Add branch", "sc-del", addEdgePayload)));
        assertTrue(warned.valid());
        assertTrue(warned.warnings().stream().anyMatch(w -> w.contains("current_token")));
        assertTrue(warned.warnings().stream().anyMatch(w -> w.contains("no extractors/captures")));

        JsonObject delEdgePayload = new JsonObject();
        delEdgePayload.addProperty("scenarioId", "sc-del");
        delEdgePayload.addProperty("edgeId", "e-1");
        ProposedChange delEdge = new ProposedChange("d1", ProposedChange.DELETE_EDGE, "Delete edge", "sc-del", delEdgePayload);
        assertTrue(ProposalValidator.validate(project, List.of(delEdge)).valid());
        Project afterEdge = ProposalApplier.applyAll(project, List.of(delEdge));
        assertTrue(((ScenarioItem) afterEdge.findItem("sc-del").orElseThrow()).edges().isEmpty());

        JsonObject delStepPayload = new JsonObject();
        delStepPayload.addProperty("scenarioId", "sc-del");
        delStepPayload.addProperty("stepId", "st-2");
        ProposedChange delStep = new ProposedChange("d2", ProposedChange.DELETE_SCENARIO_STEP, "Delete step", "sc-del", delStepPayload);
        assertTrue(ProposalValidator.validate(project, List.of(delStep)).valid());
        Project afterStep = ProposalApplier.applyAll(project, List.of(delStep));
        ScenarioItem pruned = (ScenarioItem) afterStep.findItem("sc-del").orElseThrow();
        assertEquals(1, pruned.steps().size());
        assertTrue(pruned.edges().isEmpty());

        ProposedChange delScenario = new ProposedChange("d3", ProposedChange.DELETE_SCENARIO, "Delete scenario", "sc-del", new JsonObject());
        assertTrue(ProposalValidator.validate(project, List.of(delScenario)).valid());
        Project afterScenario = ProposalApplier.applyAll(project, List.of(delScenario));
        assertTrue(afterScenario.findItem("sc-del").isEmpty());
    }

    @Test
    void validatesAndAppliesEndStepAndRejectsOutgoingEdgeFromEnd() {
        RequestItem r1 = new RequestItem(
                "r-end-1", "Login", HttpMethod.POST, "http://api.test/login",
                List.of(), List.of(), AuthConfig.inherit(), null, null);
        Project project = new Project(
                Project.FORMAT, Project.CURRENT_VERSION, "p-end", "EndTest", "",
                null, null, List.of(), List.of(), List.of(),
                List.of(r1));

        JsonObject createPayload = new JsonObject();
        createPayload.addProperty("id", "sc-end");
        createPayload.addProperty("name", "End Flow");
        JsonArray steps = new JsonArray();
        JsonObject loginStep = new JsonObject();
        loginStep.addProperty("id", "st-login");
        loginStep.addProperty("requestId", "r-end-1");
        loginStep.addProperty("name", "Login");
        steps.add(loginStep);
        JsonObject endStep = new JsonObject();
        endStep.addProperty("id", "st-end");
        endStep.addProperty("kind", "END");
        endStep.addProperty("name", "Stop failed");
        endStep.addProperty("endOutcome", "FAIL");
        endStep.addProperty("endMessage", "Login failed");
        steps.add(endStep);
        createPayload.add("steps", steps);

        JsonArray edges = new JsonArray();
        JsonObject toEnd = new JsonObject();
        toEnd.addProperty("from", "st-login");
        toEnd.addProperty("to", "st-end");
        JsonObject cond = new JsonObject();
        cond.addProperty("mode", "ALL");
        JsonArray rules = new JsonArray();
        JsonObject rule = new JsonObject();
        rule.addProperty("source", "STEP_OUTCOME");
        rule.addProperty("operator", "EQUALS");
        rule.addProperty("expected", "FAILED");
        rules.add(rule);
        cond.add("rules", rules);
        toEnd.add("condition", cond);
        edges.add(toEnd);
        createPayload.add("edges", edges);

        ProposedChange create = new ProposedChange("c-end-1", ProposedChange.CREATE_SCENARIO, "Create flow", "", createPayload);
        Validation valid = ProposalValidator.validate(project, List.of(create));
        assertTrue(valid.valid(), valid.errors().toString());
        Project applied = ProposalApplier.applyAll(project, List.of(create));
        ScenarioItem saved = (ScenarioItem) applied.findItem("sc-end").orElseThrow();
        Step savedEnd = saved.steps().get(1);
        assertTrue(savedEnd.isEnd());
        assertEquals(Step.EndOutcome.FAIL, savedEnd.endOutcome());
        assertEquals("Login failed", savedEnd.endMessage());

        JsonObject badEdge = new JsonObject();
        badEdge.addProperty("scenarioId", "sc-end");
        badEdge.addProperty("from", "st-end");
        badEdge.addProperty("to", "st-login");
        Validation invalid = ProposalValidator.validate(applied, List.of(
                new ProposedChange("c-end-2", ProposedChange.ADD_EDGE, "Bad edge", "sc-end", badEdge)));
        assertFalse(invalid.valid());
        assertTrue(invalid.errors().stream().anyMatch(e -> e.contains("outgoing")));

        // Converting a step that still has outgoing edges to END must be rejected.
        JsonObject convertWithEdge = new JsonObject();
        convertWithEdge.addProperty("scenarioId", "sc-end");
        convertWithEdge.addProperty("stepId", "st-login");
        convertWithEdge.addProperty("kind", "END");
        Validation convertRejected = ProposalValidator.validate(applied, List.of(
                new ProposedChange("c-end-3", ProposedChange.UPDATE_SCENARIO_STEP, "Convert step", "sc-end", convertWithEdge)));
        assertFalse(convertRejected.valid());
        assertTrue(convertRejected.errors().stream().anyMatch(e -> e.contains("outgoing")));

        // Removing the outgoing edge first in the same proposal allows converting to END,
        // and any subsequent ADD_EDGE from that converted step is rejected.
        JsonObject dropEdge = new JsonObject();
        dropEdge.addProperty("scenarioId", "sc-end");
        dropEdge.addProperty("from", "st-login");
        dropEdge.addProperty("to", "st-end");
        Validation deleteThenConvert = ProposalValidator.validate(applied, List.of(
                new ProposedChange("c-end-4", ProposedChange.DELETE_EDGE, "Remove outgoing", "sc-end", dropEdge),
                new ProposedChange("c-end-5", ProposedChange.UPDATE_SCENARIO_STEP, "Convert step", "sc-end", convertWithEdge)));
        assertTrue(deleteThenConvert.valid(), deleteThenConvert.errors().toString());

        JsonObject edgeAfterConvert = new JsonObject();
        edgeAfterConvert.addProperty("scenarioId", "sc-end");
        edgeAfterConvert.addProperty("from", "st-login");
        edgeAfterConvert.addProperty("to", "st-end");
        Validation addAfterConvert = ProposalValidator.validate(applied, List.of(
                new ProposedChange("c-end-6", ProposedChange.DELETE_EDGE, "Remove outgoing", "sc-end", dropEdge),
                new ProposedChange("c-end-7", ProposedChange.UPDATE_SCENARIO_STEP, "Convert step", "sc-end", convertWithEdge),
                new ProposedChange("c-end-8", ProposedChange.ADD_EDGE, "Bad outgoing", "sc-end", edgeAfterConvert)));
        assertFalse(addAfterConvert.valid());
        assertTrue(addAfterConvert.errors().stream().anyMatch(e -> e.contains("outgoing")));
    }

    @Test
    void listsFoldersSupportsCreateScenarioInFolderUpdateFolderAndMoveItem() throws Exception {
        Fixture fx = createFixture(Profile.BUILD, true);
        Folder authFolder = new Folder("f-auth", "Auth", null, List.of(), List.of(), null, List.of(), List.of());
        Folder nestedFolder = new Folder("f-oauth", "OAuth", null, List.of(), List.of(), null, List.of(), List.of());
        Folder parentFolder = authFolder.withItems(List.of(nestedFolder));
        ProjectStore.Opened opened = ProjectStore.open(fx.projectFile());
        List<io.github.itech_mm.apiro.model.ProjectItem> nextItems = new java.util.ArrayList<>(opened.project().items());
        nextItems.add(parentFolder);
        ProjectStore.save(opened.project().withItems(nextItems), opened.state(), fx.projectFile());

        JsonObject listArgs = new JsonObject();
        listArgs.addProperty("project", "shop");
        JsonObject listed = callTool(fx.server(), "apiro_list_folders", listArgs)
                .getAsJsonObject("structuredContent");
        assertEquals(2, listed.get("total").getAsInt());
        JsonArray folders = listed.getAsJsonArray("folders");
        assertEquals("f-auth", folders.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("f-oauth", folders.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals("f-auth", folders.get(1).getAsJsonObject().get("parentId").getAsString());

        Project current = ProjectStore.open(fx.projectFile()).project();

        JsonObject badParent = new JsonObject();
        badParent.addProperty("name", "Wrong Parent");
        badParent.addProperty("parentId", "r-health");
        Validation badParentResult = ProposalValidator.validate(current,
                List.of(new ProposedChange("bad-p", ProposedChange.CREATE_SCENARIO, "Bad", "", badParent)));
        assertFalse(badParentResult.valid());
        assertTrue(badParentResult.errors().stream().anyMatch(e -> e.contains("not a folder")));

        JsonObject newFolderPayload = new JsonObject();
        newFolderPayload.addProperty("id", "f-new");
        newFolderPayload.addProperty("name", "Scenarios");
        JsonObject newScenarioPayload = new JsonObject();
        newScenarioPayload.addProperty("id", "sc-nested");
        newScenarioPayload.addProperty("name", "Nested Flow");
        newScenarioPayload.addProperty("parentId", "f-new");
        List<ProposedChange> createInFolder = List.of(
                new ProposedChange("cf", ProposedChange.CREATE_FOLDER, "Create folder", "", newFolderPayload),
                new ProposedChange("cs", ProposedChange.CREATE_SCENARIO, "Create scenario", "", newScenarioPayload));
        Validation validCreate = ProposalValidator.validate(current, createInFolder);
        assertTrue(validCreate.valid(), validCreate.errors().toString());
        Project afterCreate = ProposalApplier.applyAll(current, createInFolder);
        Folder createdFolder = (Folder) afterCreate.findItem("f-new").orElseThrow();
        assertTrue(createdFolder.items().stream().anyMatch(item -> item.id().equals("sc-nested")));

        JsonObject listScenArgs = new JsonObject();
        listScenArgs.addProperty("project", "shop");
        ProjectStore.save(afterCreate, opened.state(), fx.projectFile());
        JsonArray scenarios = callTool(fx.server(), "apiro_list_scenarios", listScenArgs)
                .getAsJsonObject("structuredContent").getAsJsonArray("scenarios");
        boolean foundFolderId = false;
        for (int i = 0; i < scenarios.size(); i++) {
            JsonObject s = scenarios.get(i).getAsJsonObject();
            if ("sc-nested".equals(s.get("id").getAsString())) {
                foundFolderId = "f-new".equals(s.get("folderId").getAsString());
            }
        }
        assertTrue(foundFolderId);

        JsonObject badMove = new JsonObject();
        badMove.addProperty("folderId", "f-auth");
        badMove.addProperty("parentId", "f-oauth");
        Validation cycleRejected = ProposalValidator.validate(afterCreate,
                List.of(new ProposedChange("cyc", ProposedChange.UPDATE_FOLDER, "Cycle", "f-auth", badMove)));
        assertFalse(cycleRejected.valid());

        JsonObject updateFolder = new JsonObject();
        updateFolder.addProperty("folderId", "f-new");
        updateFolder.addProperty("name", "Member Scenarios");
        updateFolder.addProperty("parentId", "f-auth");
        JsonObject header = new JsonObject();
        header.addProperty("key", "X-Scope");
        header.addProperty("value", "members");
        JsonArray headers = new JsonArray();
        headers.add(header);
        updateFolder.add("headers", headers);
        ProposedChange updateChange = new ProposedChange("uf", ProposedChange.UPDATE_FOLDER, "Rename & move", "f-new", updateFolder);
        assertTrue(ProposalValidator.validate(afterCreate, List.of(updateChange)).valid());
        Project afterUpdate = ProposalApplier.applyAll(afterCreate, List.of(updateChange));
        Folder updatedAuth = (Folder) afterUpdate.findItem("f-auth").orElseThrow();
        Folder movedFolder = updatedAuth.items().stream()
                .filter(Folder.class::isInstance)
                .map(Folder.class::cast)
                .filter(f -> f.id().equals("f-new"))
                .findFirst()
                .orElseThrow();
        assertEquals("Member Scenarios", movedFolder.name());
        assertEquals("X-Scope", movedFolder.headers().get(0).key());

        JsonObject moveToRoot = new JsonObject();
        moveToRoot.addProperty("itemId", "sc-nested");
        moveToRoot.addProperty("parentId", "");
        ProposedChange moveChange = new ProposedChange("mv", ProposedChange.MOVE_ITEM, "Move to root", "sc-nested", moveToRoot);
        assertTrue(ProposalValidator.validate(afterUpdate, List.of(moveChange)).valid());
        Project afterMove = ProposalApplier.applyAll(afterUpdate, List.of(moveChange));
        assertTrue(afterMove.items().stream().anyMatch(item -> item.id().equals("sc-nested")));
    }

    @Test
    void reportsCopiedStepFieldsAndWarnsOnTokenMismatch() throws Exception {
        Fixture f = createFixture(Profile.BUILD, true);
        Project base = ProjectStore.open(f.projectFile()).project();
        RequestItem memberReq = new RequestItem(
                "r-member-tok",
                "Member Token Check",
                HttpMethod.GET,
                "https://api.example.com/member",
                List.of(KeyValue.of("token", "${access_token}")),
                List.of(),
                AuthConfig.none(),
                RequestBody.none(),
                null);
        ProjectStore.save(
                ProjectTree.withAdded(base, "", memberReq),
                LocalState.empty(),
                f.projectFile());

        JsonObject step = new JsonObject();
        step.addProperty("id", "st-check");
        step.addProperty("name", "Check member");
        step.addProperty("requestId", "r-member-tok");
        JsonObject auth = new JsonObject();
        auth.addProperty("type", "BEARER");
        auth.addProperty("token", "${current_token}");
        step.add("auth", auth);
        JsonArray steps = new JsonArray();
        steps.add(step);

        JsonObject scenarioPayload = new JsonObject();
        scenarioPayload.addProperty("id", "sc-tok-check");
        scenarioPayload.addProperty("name", "Token Check");
        scenarioPayload.add("steps", steps);

        JsonObject change = new JsonObject();
        change.addProperty("id", "c-tok");
        change.addProperty("type", ProposedChange.CREATE_SCENARIO);
        change.addProperty("summary", "Create token check scenario");
        change.add("payload", scenarioPayload);
        JsonArray changes = new JsonArray();
        changes.add(change);

        JsonObject args = new JsonObject();
        args.addProperty("project", "shop");
        args.addProperty("title", "Token check");
        args.addProperty("previewOnly", true);
        args.add("changes", changes);

        JsonObject result = callTool(f.server(), "apiro_propose_changes", args)
                .getAsJsonObject("structuredContent");
        JsonArray warnings = result.getAsJsonObject("validation").getAsJsonArray("warnings");
        assertTrue(warnings.toString().contains("current_token"));
        assertTrue(warnings.toString().contains("access_token"));

        JsonArray resolvedSteps = result.getAsJsonArray("resolvedSteps");
        assertEquals(1, resolvedSteps.size());
        JsonObject resolved = resolvedSteps.get(0).getAsJsonObject();
        assertTrue(resolved.getAsJsonArray("copiedFields").toString().contains("urlOverride"));
        assertTrue(resolved.getAsJsonArray("copiedFields").toString().contains("query"));
        assertTrue(resolved.getAsJsonArray("query").toString().contains("${access_token}"));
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
