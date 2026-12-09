package io.github.itech_mm.apiro.service.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.FailureKind;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class MockHttpServerTest {
    @Test
    void servesMatchedMockRulesCorsFailuresAndHotReloadsOverHttp() throws Exception {
        MockRule getPet = MockRule.of("Get Pet",
                new MockMatch(HttpMethod.GET, "/pets/{id}", List.of(KeyValue.of("expand", "true")),
                        List.of(), List.of(), List.of()),
                MockResponse.of(200, "{\"id\":42,\"greeting\":\"${greet}\"}"),
                MockResponse.of(200, "{\"id\":42,\"turn\":2}"));
        MockRule missingAuth = new MockRule("unauth", "Unauthorized", true, 0, MockRule.Source.MANUAL, "",
                new MockMatch(HttpMethod.GET, "/secure", List.of(), List.of(), List.of(), List.of("Authorization")),
                List.of(MockResponse.of(401, "{\"error\":\"missing auth\"}")), "", false);
        MockRule authOk = MockRule.of("Secure OK", MockMatch.of(HttpMethod.GET, "/secure"),
                MockResponse.of(200, "{\"ok\":true}"));
        MockRule forcedCase = MockRule.of("Forced Timeout Case",
                new MockMatch(HttpMethod.GET, "/secure", List.of(),
                        List.of(KeyValue.of("X-Mock-Case", "rate-limit")), List.of(), List.of()),
                new MockResponse(429, List.of(), "{\"error\":\"limited\"}", 30, null));
        MockRule loginForm = MockRule.of("Form Login",
                new MockMatch(HttpMethod.POST, "/token", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.username",
                                Assertion.Operator.EQUALS, "locked")),
                        List.of()),
                MockResponse.of(423, "{\"locked\":true}"));
        MockRule createOrder = MockRule.of("Create Order",
                new MockMatch(HttpMethod.POST, "/orders", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.sku",
                                Assertion.Operator.EQUALS, "BOOK-1")),
                        List.of()),
                MockResponse.of(201, "{\"created\":true}"));
        MockRule dropConn = MockRule.of("Connection Failure", MockMatch.of(HttpMethod.GET, "/drop"),
                new MockResponse(200, List.of(), "", 0, FailureKind.CONNECTION));

        Environment env = Environment.mock("Mock",
                List.of(Variable.of("baseUrl", "http://localhost:9000/api"), Variable.of("greet", "hello")));
        Project project = Project.create("Demo")
                .withEnvironments(List.of(env))
                .withMocks(List.of(getPet, missingAuth, authOk, forcedCase, loginForm, createOrder, dropConn));

        List<MockServerLog> observed = new CopyOnWriteArrayList<>();
        try (MockHttpServer server = new MockHttpServer("127.0.0.1", 0, true)) {
            server.update(project, env.id());
            server.addListener(observed::add);
            int port = server.start();
            assertTrue(port > 0);
            assertTrue(server.isRunning());
            assertEquals(7, server.enabledRuleCount());

            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            String base = "http://127.0.0.1:" + port;

            HttpResponse<String> r1 = client.send(HttpRequest.newBuilder(URI.create(base + "/api/pets/42?expand=true"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, r1.statusCode());
            assertEquals("{\"id\":42,\"greeting\":\"hello\"}", r1.body());
            assertEquals("*", r1.headers().firstValue("Access-Control-Allow-Origin").orElse(""));

            HttpResponse<String> r2 = client.send(HttpRequest.newBuilder(URI.create(base + "/api/pets/42?expand=true"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals("{\"id\":42,\"turn\":2}", r2.body());

            HttpResponse<String> unauth = client.send(HttpRequest.newBuilder(URI.create(base + "/api/secure"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(401, unauth.statusCode());

            HttpResponse<String> authed = client.send(HttpRequest.newBuilder(URI.create(base + "/api/secure"))
                    .header("Authorization", "Bearer abc").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, authed.statusCode());

            HttpResponse<String> forced = client.send(HttpRequest.newBuilder(URI.create(base + "/api/secure"))
                    .header("Authorization", "Bearer abc").header("X-Mock-Case", "rate-limit")
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(429, forced.statusCode());

            HttpResponse<String> formResp = client.send(HttpRequest.newBuilder(URI.create(base + "/api/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("username=locked&grant_type=password")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(423, formResp.statusCode());

            HttpResponse<String> jsonResp = client.send(HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"sku\":\"BOOK-1\"}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(201, jsonResp.statusCode());

            HttpResponse<String> cors = client.send(HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(204, cors.statusCode());
            assertEquals("*", cors.headers().firstValue("Access-Control-Allow-Origin").orElse(""));

            HttpResponse<String> notFound = client.send(HttpRequest.newBuilder(URI.create(base + "/api/unknown"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(404, notFound.statusCode());

            assertThrows(IOException.class, () -> client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/drop")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()));

            MockRule swapped = MockRule.of("Hot Swapped", MockMatch.of(HttpMethod.GET, "/unknown"),
                    MockResponse.of(200, "{\"hot\":true}"));
            server.update(project.withMocks(List.of(swapped)), env.id());
            assertEquals(1, server.enabledRuleCount());

            HttpResponse<String> afterSwap = client.send(HttpRequest.newBuilder(URI.create(base + "/api/unknown"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, afterSwap.statusCode());
            assertEquals("{\"hot\":true}", afterSwap.body());

            assertTrue(server.hitCount() >= 10);
            assertFalse(server.recentLogs().isEmpty());
            assertTrue(observed.stream().anyMatch(log -> "Hot Swapped".equals(log.ruleName())));
        }
    }
}
