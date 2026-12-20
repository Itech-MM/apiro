package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScenarioStepAuthTest {

    private static AuthConfig bearer(String token) {
        return new AuthConfig(AuthType.BEARER, "", "", token, "", "");
    }

    private static Step step(String name, AuthConfig auth, Extractor... extractors) {
        return new Step(name, "r", name, List.of(extractors), null, null, null, "", 0, null, 0, 0, null, auth);
    }

    private static Project project() {
        RequestItem request = new RequestItem("r", "r", HttpMethod.GET, "http://x", null,
                List.of(KeyValue.of("Authorization", "own")), null, null, null);
        return Project.create("p").withItems(List.of(request));
    }

    private static List<String> sentAuthorization(Step... steps) {
        List<String> sent = new ArrayList<>();
        ScenarioRunner runner = new ScenarioRunner((request, token) -> {
            sent.add(request.headers().stream().filter(h -> h.key().equalsIgnoreCase("Authorization"))
                    .map(KeyValue::value).findFirst().orElse(""));
            String body = "{\"t\":\"abc\"}";
            return new SendOutcome.Done(new ExchangeResult(
                    new ResponseData(200, "", 1, 1, body.length(), 1, List.of(), List.of(), body), null, List.of()));
        });
        ScenarioItem scenario = new ScenarioItem("s", "s", List.of(), List.of(steps), List.of(), null);
        runner.run(project(), "", scenario, new CancelToken());
        return sent;
    }

    @Test
    void laterStepsInheritFromTheStepBeforeThem() {
        assertEquals(List.of("own", "Bearer abc", "Bearer abc", ""), sentAuthorization(
                step("login", null, new Extractor("token", Extractor.Source.JSON_PATH, "$.t")),
                step("first", bearer("${token}")),
                step("second", null),
                step("open", new AuthConfig(AuthType.NONE, "", "", "", "", ""))));
    }

    @Test
    void stepAuthIsSavedWithTheProject() {
        Project project = project().withItems(List.of(new ScenarioItem("s", "s", List.of(),
                List.of(step("a", bearer("x"))), List.of(), null)));
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project));
        assertEquals(Project.STEP_AUTH_VERSION, loaded.version());
        assertEquals(bearer("x"), ((ScenarioItem) loaded.items().get(0)).steps().get(0).auth());
    }

    @Test
    void apiKeyStepAuthReplacesRequestApiKeyHeader() {
        RequestItem request = new RequestItem("r", "r", HttpMethod.GET, "http://x", null,
                List.of(KeyValue.of("X-API-Key", "old-key")), null, null, null);
        Project project = Project.create("p").withItems(List.of(request));
        List<String> sent = new ArrayList<>();
        ScenarioRunner runner = new ScenarioRunner((prepared, token) -> {
            sent.add(prepared.headers().stream().filter(h -> h.key().equalsIgnoreCase("X-API-Key"))
                    .map(KeyValue::value).findFirst().orElse(""));
            String body = "{}";
            return new SendOutcome.Done(new ExchangeResult(
                    new ResponseData(200, "", 1, 1, body.length(), 1, List.of(), List.of(), body), null, List.of()));
        });
        ScenarioItem scenario = new ScenarioItem("s", "s", List.of(),
                List.of(
                        step("override", AuthConfig.apiKey("X-API-Key", "step-key")),
                        step("inherit", null)),
                List.of(), null);
        runner.run(project, "", scenario, new CancelToken());
        assertEquals(List.of("step-key", "step-key"), sent);
    }
}
