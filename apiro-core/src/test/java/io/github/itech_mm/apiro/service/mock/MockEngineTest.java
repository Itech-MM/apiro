package io.github.itech_mm.apiro.service.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.List;
import org.junit.jupiter.api.Test;

class MockEngineTest {

    private static PreparedRequest get(String url) {
        return new PreparedRequest(HttpMethod.GET, url, List.of(KeyValue.of("Authorization", "Bearer t")),
                RequestBody.none(), null, List.of());
    }

    private static MockEngine engine(MockRule... rules) {
        return new MockEngine(List.of(rules), "http://host/api/v1", text -> text.replace("${id}", "7"), null);
    }

    private static MockRule rule(String path, int status) {
        return MockRule.of(path, MockMatch.of(HttpMethod.GET, path), MockResponse.of(status, "{\"id\":\"${id}\"}"));
    }

    private static int status(SendOutcome outcome) {
        return ((SendOutcome.Done) outcome).result().response().status();
    }

    private static int status(MockEngine engine, String url) {
        return status(engine.respond(get(url), new CancelToken()));
    }

    @Test
    void pathsAreMatchedAfterTheBasePath() {
        MockEngine engine = engine(rule("/pets/{id}", 200));
        assertEquals(200, status(engine, "http://other/api/v1/pets/3?x=1"));
        assertEquals(200, status(engine, "${baseUrl}/pets/3/"));
        assertEquals(404, status(engine, "http://host/api/v1/pets"));
        assertEquals(404, status(engine, "http://host/api/v1/admin/pets/3"));
    }

    @Test
    void bodyAndHeadersAreResolved() {
        SendOutcome outcome = engine(rule("/a", 201)).respond(get("http://host/api/v1/a"), new CancelToken());
        var result = ((SendOutcome.Done) outcome).result();
        var response = result.response();
        assertTrue(result.mocked());
        assertEquals("/a", result.mockRuleName());
        assertEquals("{\"id\":\"7\"}", response.body());
        assertEquals("application/json", response.headers().get(0).value());
    }

    @Test
    void lowerPriorityNumberWinsAndDisabledRulesAreSkipped() {
        MockRule late = new MockRule(null, "late", true, 5, null, null, MockMatch.of(null, "/a"),
                List.of(MockResponse.of(500, "")), null, false);
        MockRule off = new MockRule(null, "off", false, 0, null, null, MockMatch.of(null, "/a"),
                List.of(MockResponse.of(418, "")), null, false);
        assertEquals(204, status(engine(late, off, rule("/a", 204)), "http://host/api/v1/a"));
    }

    @Test
    void queryHeaderAndBodyConditions() {
        MockMatch match = new MockMatch(null, "/a", List.of(KeyValue.of("q", "x y")),
                List.of(KeyValue.of("authorization", "")), null);
        MockEngine engine = engine(MockRule.of("r", match, MockResponse.of(200, "")));
        assertEquals(200, status(engine, "http://host/api/v1/a?q=x+y"));
        assertEquals(404, status(engine, "http://host/api/v1/a?q=z"));
        MockMatch body = new MockMatch(null, "/a", null, null,
                List.of(new Assertion(Assertion.Source.JSON_PATH, "$.name", Assertion.Operator.EQUALS, "tom")));
        PreparedRequest post = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/a", List.of(),
                new RequestBody(io.github.itech_mm.apiro.model.BodyType.JSON, "{\"name\":\"tom\"}", null, null, null,
                        null, null), null, List.of());
        assertTrue(engine(MockRule.of("r", body, MockResponse.of(200, ""))).find(post).isPresent());
        assertFalse(engine(MockRule.of("r", body, MockResponse.of(200, ""))).find(get("/a")).isPresent());
    }

    @Test
    void responsesCycleUntilTheStateIsReset() {
        MockRule rule = MockRule.of("r", MockMatch.of(null, "/a"), MockResponse.of(200, ""),
                MockResponse.of(429, ""));
        MockState state = new MockState();
        MockEngine engine = new MockEngine(List.of(rule), "", null, state);
        assertEquals(200, status(engine, "http://h/a"));
        assertEquals(429, status(engine, "http://h/a"));
        assertEquals(200, status(engine, "http://h/a"));
        state.reset();
        assertEquals(200, status(engine, "http://h/a"));
    }

    @Test
    void failuresCanBeSimulated() {
        MockRule rule = MockRule.of("r", MockMatch.of(null, "/a"),
                new MockResponse(0, null, null, 0, FailureKind.TIMEOUT));
        SendOutcome outcome = new MockEngine(List.of(rule), "", null, null)
                .respond(get("http://h/a"), new CancelToken());
        assertEquals(FailureKind.TIMEOUT, ((SendOutcome.Failed) outcome).kind());
    }

    @Test
    void mocksAndTheMockFlagAreSaved() {
        Project plain = Project.create("p")
                .withItems(List.of(RequestItem.of("a", HttpMethod.GET, "http://x")));
        assertTrue(ProjectJson.fromJson(ProjectJson.toJson(plain)).version() < Project.MOCKS_VERSION);
        MockRule rule = rule("/a", 200);
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(plain.withMocks(List.of(rule))
                .withEnvironments(List.of(new Environment("m", "Mock", List.of(), true)))));
        assertEquals(Project.MOCKS_VERSION, loaded.version());
        assertEquals(List.of(rule), loaded.mocks());
        assertTrue(loaded.environments().get(0).mock());
    }

    @Test
    void olderProjectVersionIsBumpedWhenMocksAreAdded() {
        Project v1 = ProjectJson.fromJson(ProjectJson.toJson(Project.create("legacy")));
        assertEquals(Project.BASE_VERSION, v1.version());
        Project withMockRule = ProjectJson.fromJson(ProjectJson.toJson(v1.withMocks(List.of(rule("/a", 200)))));
        assertEquals(Project.MOCKS_VERSION, withMockRule.version());
        Project withMockEnv = ProjectJson.fromJson(
                ProjectJson.toJson(v1.withEnvironments(List.of(Environment.mock("Mock", List.of())))));
        assertEquals(Project.MOCKS_VERSION, withMockEnv.version());
    }

    @Test
    void nullRulesAndTrailingQuestionMarkAreHandledSafely() {
        MockEngine empty = new MockEngine(null, "", null, null);
        assertEquals(404, status(empty, "http://host/a?"));
    }

    @Test
    void moreSpecificRuleWinsAtEqualPriority() {
        MockRule catchAll = new MockRule("catch", "Catch all", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/pets/**"), List.of(MockResponse.of(200, "{\"all\":true}")), "", false);
        MockRule wildcard = new MockRule("wild", "Wildcard", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/pets/{id}"), List.of(MockResponse.of(200, "{\"wild\":true}")), "", false);
        MockRule literal = new MockRule("lit", "Literal", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/pets/featured"), List.of(MockResponse.of(200, "{\"featured\":true}")), "", false);
        MockEngine pathEngine = engine(catchAll, wildcard, literal);
        assertEquals(200, status(pathEngine, "http://host/api/v1/pets/featured"));
        assertEquals("Literal", ((SendOutcome.Done) pathEngine.respond(get("http://host/api/v1/pets/featured"), new CancelToken())).result().mockRuleName());
        assertEquals("Wildcard", ((SendOutcome.Done) pathEngine.respond(get("http://host/api/v1/pets/42"), new CancelToken())).result().mockRuleName());

        MockRule fallback = MockRule.of("Login OK", MockMatch.of(HttpMethod.POST, "/login"), MockResponse.of(200, "{}"));
        MockRule badPassword = MockRule.of("Login 401",
                new MockMatch(HttpMethod.POST, "/login", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.password", Assertion.Operator.EQUALS, "wrong"))),
                MockResponse.of(401, "{\"error\":\"invalid\"}"));
        MockEngine authEngine = engine(fallback, badPassword);
        PreparedRequest wrongPost = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/login", List.of(),
                new RequestBody(io.github.itech_mm.apiro.model.BodyType.JSON, "{\"password\":\"wrong\"}", null, null, null, null, null),
                null, List.of());
        PreparedRequest rightPost = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/login", List.of(),
                new RequestBody(io.github.itech_mm.apiro.model.BodyType.JSON, "{\"password\":\"secret\"}", null, null, null, null, null),
                null, List.of());
        assertEquals(401, status(authEngine.respond(wrongPost, new CancelToken())));
        assertEquals(200, status(authEngine.respond(rightPost, new CancelToken())));

        MockRule anyMethod = MockRule.of("Any", MockMatch.of(null, "/status"), MockResponse.of(503, ""));
        MockRule exactGet = MockRule.of("Exact GET", MockMatch.of(HttpMethod.GET, "/status"), MockResponse.of(200, ""));
        assertEquals(200, status(engine(anyMethod, exactGet), "http://host/api/v1/status"));
    }

    @Test
    void lowerExplicitPriorityStillOverridesSpecificity() {
        MockRule broadUrgent = new MockRule("broad", "Maintenance", true, -1, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.POST, "/login"), List.of(MockResponse.of(503, "")), "", false);
        MockRule conditional = new MockRule("cond", "Bad pass", true, 0, MockRule.Source.MANUAL, "",
                new MockMatch(HttpMethod.POST, "/login", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.password", Assertion.Operator.EQUALS, "wrong"))),
                List.of(MockResponse.of(401, "")), "", false);
        PreparedRequest wrongPost = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/login", List.of(),
                new RequestBody(io.github.itech_mm.apiro.model.BodyType.JSON, "{\"password\":\"wrong\"}", null, null, null, null, null),
                null, List.of());
        assertEquals(503, status(engine(conditional, broadUrgent).respond(wrongPost, new CancelToken())));
    }

    @Test
    void matchesFormAndMultipartBodiesWithJsonPathConditions() {
        MockRule formOk = MockRule.of("Form OK", MockMatch.of(HttpMethod.POST, "/token"),
                MockResponse.of(200, "{\"ok\":true}"));
        MockRule formLocked = MockRule.of("Form Locked",
                new MockMatch(HttpMethod.POST, "/token", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.username", Assertion.Operator.EQUALS, "locked"))),
                MockResponse.of(423, "{\"error\":\"locked\"}"));
        MockEngine formEngine = engine(formOk, formLocked);

        PreparedRequest lockedReq = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/token", List.of(),
                new RequestBody(BodyType.FORM, "", null, null,
                        List.of(KeyValue.of("username", "locked"), KeyValue.of("grant_type", "password")), null, null),
                null, List.of());
        PreparedRequest normalReq = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/token", List.of(),
                new RequestBody(BodyType.FORM, "", null, null,
                        List.of(KeyValue.of("username", "alice"), KeyValue.of("grant_type", "password")), null, null),
                null, List.of());
        assertEquals(423, status(formEngine.respond(lockedReq, new CancelToken())));
        assertEquals(200, status(formEngine.respond(normalReq, new CancelToken())));

        MockRule uploadRule = MockRule.of("Upload PNG",
                new MockMatch(HttpMethod.POST, "/upload", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.file", Assertion.Operator.EQUALS, "cat.png"))),
                MockResponse.of(201, "{\"uploaded\":true}"));
        PreparedRequest uploadReq = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/upload", List.of(),
                new RequestBody(BodyType.MULTIPART, "", null, null, null,
                        List.of(FormPart.file("file", "/Users/alice/Pictures/cat.png")), null),
                null, List.of());
        assertEquals(201, status(engine(uploadRule).respond(uploadReq, new CancelToken())));
    }

    @Test
    void revokesTokensOnLogoutUntilStateIsReset() {
        MockRule login = MockRule.of("Login", MockMatch.of(HttpMethod.POST, "/login"),
                MockResponse.of(200, "{\"accessToken\":\"t-1\",\"refreshToken\":\"r-1\"}"));
        MockRule profile = MockRule.of("Profile", MockMatch.of(HttpMethod.GET, "/profile"),
                MockResponse.of(200, "{\"ok\":true}"));
        MockRule logout = MockRule.of("Logout", MockMatch.of(HttpMethod.POST, "/logout"),
                MockResponse.of(200, "{\"loggedOut\":true}"));
        MockRule refresh = MockRule.of("Refresh", MockMatch.of(HttpMethod.POST, "/refresh"),
                MockResponse.of(200, "{\"accessToken\":\"t-2\"}"));

        MockState state = new MockState();
        MockEngine mock = new MockEngine(List.of(login, profile, logout, refresh), "http://host/api/v1", null, state);

        PreparedRequest useTok1 = new PreparedRequest(HttpMethod.GET, "http://host/api/v1/profile",
                List.of(KeyValue.of("Authorization", "Bearer tok-1")), RequestBody.none(), null, List.of());
        PreparedRequest useTok2 = new PreparedRequest(HttpMethod.GET, "http://host/api/v1/profile",
                List.of(KeyValue.of("Authorization", "Bearer tok-2")), RequestBody.none(), null, List.of());
        PreparedRequest logoutReq = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/logout",
                List.of(KeyValue.of("Authorization", "Bearer tok-1")),
                RequestBody.of(BodyType.JSON, "{\"refreshToken\":\"ref-1\"}"), null, List.of());
        PreparedRequest refreshRevoked = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/refresh",
                List.of(), RequestBody.of(BodyType.JSON, "{\"refreshToken\":\"ref-1\"}"), null, List.of());
        PreparedRequest loginAgain = new PreparedRequest(HttpMethod.POST, "http://host/api/v1/login",
                List.of(KeyValue.of("Authorization", "Bearer tok-1")), RequestBody.none(), null, List.of());

        assertEquals(200, status(mock.respond(useTok1, new CancelToken())));
        assertEquals(200, status(mock.respond(logoutReq, new CancelToken())));
        assertEquals(401, status(mock.respond(useTok1, new CancelToken())));
        assertEquals(401, status(mock.respond(refreshRevoked, new CancelToken())));
        assertEquals(200, status(mock.respond(useTok2, new CancelToken())));
        assertEquals(200, status(mock.respond(loginAgain, new CancelToken())));

        state.reset();
        assertEquals(200, status(mock.respond(useTok1, new CancelToken())));
        assertEquals(200, status(mock.respond(refreshRevoked, new CancelToken())));
    }
}
