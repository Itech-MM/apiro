package io.github.itech_mm.apiro.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.assist.Redactor;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InsightServicesTest {

    @Test
    void tracesVariablePrecedenceAndMasksSecrets() {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://dev.example.com"),
                new Variable("apiToken", "super-secret", true, true)));
        RequestItem req = new RequestItem(
                "r-1", "Get", HttpMethod.GET, "${baseUrl}/items",
                List.of(), List.of(), AuthConfig.bearer("${apiToken}"), RequestBody.of(BodyType.NONE, ""), null);
        Folder folder = new Folder("f-1", "Items", null, List.of(),
                List.of(Variable.of("baseUrl", "https://folder.example.com")), null, List.of(req));
        Project project = Project.create("shop")
                .withVariables(List.of(Variable.of("baseUrl", "https://root.example.com")))
                .withEnvironments(List.of(dev))
                .withItems(List.of(folder));
        LocalState state = LocalState.empty()
                .withActiveEnvironment(dev.id())
                .withSecret(dev.id(), "apiToken", "super-secret");

        VariableTrace.Result folderWin = VariableTrace.explain(project, state, dev.id(), "r-1", "${baseUrl}", Map.of());
        assertTrue(folderWin.found());
        assertEquals("folder:Items", folderWin.winnerScope());
        assertEquals("https://folder.example.com", folderWin.winnerValue());

        VariableTrace.Result overrideWin = VariableTrace.explain(
                project, state, dev.id(), "r-1", "baseUrl", Map.of("baseUrl", "https://override.example.com"));
        assertEquals("override", overrideWin.winnerScope());

        VariableTrace.Result secretTrace = VariableTrace.explain(project, state, dev.id(), "r-1", "apiToken", Map.of());
        assertTrue(secretTrace.secret());
        assertEquals("***", secretTrace.winnerValue());
        assertFalse(secretTrace.steps().toString().contains("super-secret"));

        VariableTrace.Result missing = VariableTrace.explain(project, state, dev.id(), "r-1", "nope", Map.of());
        assertFalse(missing.found());
        assertTrue(missing.reason().contains("not defined"));
    }

    @Test
    void diffsJsonStructuresAndRedactsSecrets() {
        Redactor redactor = Redactor.of(Map.of("tok", "secret-val-123"));
        JsonDiff.Result result = JsonDiff.diff(
                "{\"id\":1,\"name\":\"old\",\"token\":\"secret-val-123\",\"drop\":true}",
                "{\"id\":1,\"name\":\"new\",\"token\":\"secret-val-123\",\"added\":\"x\"}",
                redactor);
        assertTrue(result.jsonCompared());
        assertFalse(result.equal());
        assertFalse(result.differences().toString().contains("secret-val-123"));
        assertEquals(3, result.differences().size());
    }

    @Test
    void checksDuplicatesMissingRequestsUnusedCapturesAndUnresolvedVars() {
        Environment dev = Environment.of("dev", List.of(Variable.of("baseUrl", "https://dev.example.com")));
        RequestItem a = new RequestItem("r-a", "Users", HttpMethod.GET, "${baseUrl}/${missingVar}",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null);
        RequestItem b = new RequestItem("r-b", "Users", HttpMethod.GET, "${baseUrl}/users",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null);
        Step broken = new Step("s-1", "r-gone", "Broken",
                List.of(new Extractor("unusedId", Extractor.Source.JSON_PATH, "$.id")),
                List.of(), List.of(), List.of(), "", 0, null, 0, 0, null, null);
        ScenarioItem scenario = new ScenarioItem("sc-1", "Flow", List.of(), List.of(broken), List.of(), null, null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(a, b, scenario));

        ProjectCheck.Report report = ProjectCheck.check(project, LocalState.empty(), dev.id());
        assertTrue(report.errors() >= 1);
        assertTrue(report.findings().stream().anyMatch(f -> "DUPLICATE_REQUEST_NAME".equals(f.code())));
        assertTrue(report.findings().stream().anyMatch(f -> "MISSING_STEP_REQUEST".equals(f.code())));
        assertTrue(report.findings().stream().anyMatch(f -> "UNUSED_CAPTURE".equals(f.code())));
        assertTrue(report.findings().stream().anyMatch(f -> "UNRESOLVED_VARIABLE".equals(f.code())));
    }

    @Test
    void ignoresEndStepsForMissingStepRequestCheck() {
        Environment dev = Environment.of("dev", List.of(Variable.of("baseUrl", "https://dev.example.com")));
        RequestItem login = new RequestItem("r-login", "Login", HttpMethod.POST, "${baseUrl}/login",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null);
        Step okStep = Step.of("r-login", "Login");
        Step endStep = Step.end("e-1", "Ground: Login failed", Step.EndOutcome.FAIL, "Stopped", 0, 0);
        ScenarioItem validScenario = new ScenarioItem("sc-ok", "Valid Flow", List.of(),
                List.of(okStep, endStep), List.of(), null, null);
        Step missingStep = Step.of("r-missing", "Missing");
        ScenarioItem brokenScenario = new ScenarioItem("sc-bad", "Broken Flow", List.of(),
                List.of(missingStep), List.of(), null, null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(login, validScenario, brokenScenario));

        ProjectCheck.Report report = ProjectCheck.check(project, LocalState.empty(), dev.id());
        long missingCount = report.findings().stream()
                .filter(f -> "MISSING_STEP_REQUEST".equals(f.code()))
                .count();
        assertEquals(1, missingCount);
    }

    @Test
    void countsCaptureUsedThroughInheritedFolderAuthAsUsed() {
        Environment dev = Environment.of("dev", List.of(Variable.of("baseUrl", "https://dev.example.com")));
        RequestItem login = new RequestItem("r-login", "Login", HttpMethod.POST, "${baseUrl}/login",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null);
        RequestItem profile = new RequestItem("r-profile", "Profile", HttpMethod.GET, "${baseUrl}/profile",
                List.of(), List.of(), AuthConfig.inherit(), RequestBody.of(BodyType.NONE, ""), null);
        Folder protectedFolder = new Folder("f-auth", "Protected", AuthConfig.bearer("${current_token}"),
                List.of(), List.of(), null, List.of(profile));
        Step loginStep = new Step("s-1", "r-login", "Login",
                List.of(
                        new Extractor("current_token", Extractor.Source.JSON_PATH, "$.token"),
                        new Extractor("truly_unused", Extractor.Source.JSON_PATH, "$.extra")),
                List.of(), List.of(), List.of(), "", 0, null, 0, 0, null, null);
        Step profileStep = Step.of("r-profile", "Profile");
        ScenarioItem scenario = new ScenarioItem("sc-auth", "Auth Flow", List.of(),
                List.of(loginStep, profileStep), List.of(), null, null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(login, protectedFolder, scenario));

        ProjectCheck.Report report = ProjectCheck.check(project, LocalState.empty(), dev.id());
        List<String> unusedMessages = report.findings().stream()
                .filter(f -> "UNUSED_CAPTURE".equals(f.code()))
                .map(ProjectCheck.Finding::title)
                .toList();
        assertFalse(unusedMessages.stream().anyMatch(msg -> msg.contains("current_token")), unusedMessages.toString());
        assertTrue(unusedMessages.stream().anyMatch(msg -> msg.contains("truly_unused")), unusedMessages.toString());
    }

    @Test
    void reportsMissingManifestCountsLinkedEndpointsAndExcludesDocRoutes() {
        RequestItem login = new RequestItem("r-login", "Login", HttpMethod.POST, "${baseUrl}/login",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null, "ep-login", null);
        RequestItem docs = new RequestItem("r-docs", "OpenAPI JSON", HttpMethod.GET, "${baseUrl}/v3/api-docs",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null, "ep-docs", null);
        RequestItem swagger = new RequestItem("r-swagger", "Swagger UI", HttpMethod.GET, "${baseUrl}/swagger-ui/index.html",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null, null, null);
        RequestItem health = new RequestItem("r-health", "Health", HttpMethod.GET, "${baseUrl}/internal/health",
                List.of(), List.of(), AuthConfig.none(), RequestBody.of(BodyType.NONE, ""), null, null, null);
        ScenarioItem scenario = new ScenarioItem("sc-1", "Smoke", List.of(),
                List.of(Step.of("r-login", "Login")), List.of(), null, null);
        Project project = Project.create("shop").withItems(List.of(login, docs, swagger, health, scenario));

        CoverageReport full = CoverageReport.analyze(project, null);
        assertFalse(full.manifestLoaded());
        assertEquals(0, full.manifestEndpointsTotal());
        assertEquals(2, full.linkedManifestEndpoints());
        assertEquals(4, full.totalRequests());
        assertEquals(3, full.uncoveredRequests());
        assertEquals(0, full.excludedRequests());

        CoverageReport filtered = CoverageReport.analyze(project, null, true, List.of("/internal/"));
        assertFalse(filtered.manifestLoaded());
        assertEquals(1, filtered.linkedManifestEndpoints());
        assertEquals(1, filtered.totalRequests());
        assertEquals(1, filtered.coveredRequests());
        assertEquals(0, filtered.uncoveredRequests());
        assertEquals(3, filtered.excludedRequests());
    }
}
