package io.github.itech_mm.apiro.service.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Category;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Issue;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Report;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProjectDoctorTest {

    @Test
    void detectsMissingBaseUrlEmptySecretUnresolvedVarsAndShadowedMocks() {
        Environment dev = Environment.of("dev", List.of(Variable.secret("apiToken")));
        RequestItem listUsers = new RequestItem(
                "req-users",
                "List Users",
                HttpMethod.GET,
                "${baseUrl}/users/${tenantId}",
                List.of(KeyValue.of("trace", "${$uuid}"), KeyValue.of("sig", "${signedToken}")),
                List.of(KeyValue.of("X-Extracted", "${sessionId}")),
                AuthConfig.bearer("${apiToken}"),
                null,
                null);
        ScenarioItem flow = new ScenarioItem(
                "sc-1",
                "Login Flow",
                null,
                List.of(new Step(
                        "step-1",
                        "req-users",
                        "Fetch users",
                        List.of(new Extractor("sessionId", Extractor.Source.JSON_PATH, "$.sessionId")),
                        List.of(),
                        List.of(),
                        0,
                        null,
                        0,
                        0)),
                null,
                null,
                null);
        MockRule first = new MockRule(
                "m1", "First", true, 0, MockRule.Source.MANUAL, "",
                new MockMatch(HttpMethod.GET, "/users", List.of(), List.of(), List.of()),
                List.of(MockResponse.of(200, "{}")), null, false);
        MockRule second = new MockRule(
                "m2", "Shadowed", true, 0, MockRule.Source.MANUAL, "",
                new MockMatch(HttpMethod.GET, "/users", List.of(), List.of(), List.of()),
                List.of(MockResponse.of(200, "{}")), null, false);
        ComputedVariable signed = ComputedVariable.of("signedToken", "template", Map.of("template", "ok"));

        Project project = Project.create("shop-api")
                .withEnvironments(List.of(dev))
                .withItems(List.of(listUsers, flow))
                .withComputed(List.of(signed))
                .withMocks(List.of(first, second));

        Report report = ProjectDoctor.diagnose(project, LocalState.empty(), dev.id());

        assertFalse(report.isHealthy());
        assertTrue(hasIssue(report, Category.BASE_URL, "baseUrl"));
        assertTrue(hasIssue(report, Category.AUTH_SECRET, "apiToken"));
        assertTrue(hasIssue(report, Category.UNRESOLVED_VAR, "tenantId"));
        assertFalse(hasIssue(report, Category.UNRESOLVED_VAR, "$uuid"));
        assertFalse(hasIssue(report, Category.UNRESOLVED_VAR, "signedToken"));
        assertFalse(hasIssue(report, Category.UNRESOLVED_VAR, "sessionId"));
        assertTrue(report.issues().stream().anyMatch(i -> i.category() == Category.MOCK_SHADOW));
    }

    @Test
    void mergesSecretsFromLocalStateAndReportsHealthyWhenResolved() {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                Variable.secret("apiToken"),
                Variable.of("tenantId", "acme")));
        RequestItem req = new RequestItem(
                "r1",
                "Get",
                HttpMethod.GET,
                "${baseUrl}/t/${tenantId}",
                List.of(),
                List.of(),
                AuthConfig.bearer("${apiToken}"),
                null,
                null);
        Project project = Project.create("clean-api")
                .withEnvironments(List.of(dev))
                .withItems(List.of(req));

        LocalState state = new LocalState(dev.id(), Map.of(dev.id(), Map.of("apiToken", "live-secret")), null, null, null);
        Report report = ProjectDoctor.diagnose(project, state, dev.id());

        assertTrue(report.isHealthy());
        assertEquals(0, report.errorCount());
        assertEquals(0, report.warningCount());
    }

    @Test
    void detectsInvalidBodiesMissingFilesAndBrokenScenarioOverrides() {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                Variable.of("uploadPath", "/dynamic/file.bin")));
        RequestItem badJson = new RequestItem("r-json", "Bad JSON", HttpMethod.POST, "${baseUrl}/j",
                List.of(), List.of(), null, RequestBody.of(BodyType.JSON, "{\"a\": 1,}"), null);
        RequestItem badXml = new RequestItem("r-xml", "Bad XML", HttpMethod.POST, "${baseUrl}/x",
                List.of(), List.of(), null, RequestBody.of(BodyType.XML, "<root><x></root>"), null);
        RequestItem missingBin = new RequestItem("r-bin", "Missing Bin", HttpMethod.POST, "${baseUrl}/b",
                List.of(), List.of(), null,
                new RequestBody(BodyType.BINARY, "", "", "UTF-8", List.of(), List.of(), "/no/such/apiro-file.bin"),
                null);
        RequestItem dynamicBin = new RequestItem("r-dyn", "Dynamic Bin", HttpMethod.POST, "${baseUrl}/d",
                List.of(), List.of(), null,
                new RequestBody(BodyType.BINARY, "", "", "UTF-8", List.of(), List.of(), "${uploadPath}"),
                null);
        RequestItem missingMultipart = new RequestItem("r-mp", "Missing Part", HttpMethod.POST, "${baseUrl}/m",
                List.of(), List.of(), null,
                new RequestBody(BodyType.MULTIPART, "", "", "UTF-8", List.of(),
                        List.of(new FormPart("avatar", PartKind.FILE, "", "/no/such/avatar.png", true)), ""),
                null);
        ScenarioItem scenario = new ScenarioItem("sc-bad", "Bad Overrides", null, List.of(
                new Step("s1", "r-xml", "Patch XML", List.of(), List.of(), List.of(), List.of(), "", 0, null, 0, 0,
                        BodyOverride.patch(List.of(FieldOverride.of("$.a", FieldOverride.ValueType.STRING, "1")))),
                new Step("s2", "r-json", "Replace Bad JSON", List.of(), List.of(), List.of(), List.of(), "", 0, null,
                        0, 0, BodyOverride.replace("{bad: 1}"))),
                null, null, null);
        Project project = Project.create("hardening-api")
                .withEnvironments(List.of(dev))
                .withItems(List.of(badJson, badXml, missingBin, dynamicBin, missingMultipart, scenario));

        Report report = ProjectDoctor.diagnose(project, LocalState.empty(), dev.id());

        assertFalse(report.isHealthy());
        assertEquals(2, report.issues().stream().filter(i -> i.category() == Category.INVALID_BODY).count());
        assertEquals(2, report.issues().stream().filter(i -> i.category() == Category.MISSING_FILE).count());
        assertTrue(report.issues().stream()
                .noneMatch(i -> i.category() == Category.MISSING_FILE && "r-dyn".equals(i.itemId())));
        assertEquals(2, report.issues().stream().filter(i -> i.category() == Category.INVALID_OVERRIDE).count());
    }

    private static boolean hasIssue(Report report, Category category, String varName) {
        return report.issues().stream()
                .anyMatch(i -> i.category() == category && varName.equals(i.variableName()));
    }
}
