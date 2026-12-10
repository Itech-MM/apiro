package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HistoryScenarioBuilderTest {

    @Test
    void wiresLoginTokenCreatedOrderIdHeadersUrlAndBodyAcrossSteps() {
        RequestItem loginReq = new RequestItem("req-login", "Login", HttpMethod.POST, "${baseUrl}/auth/login",
                null, null, null, RequestBody.of(BodyType.JSON, "{\"username\":\"alice\"}"), null);
        RequestItem createReq = new RequestItem("req-create", "Create Order", HttpMethod.POST, "${baseUrl}/orders",
                null, List.of(KeyValue.of("Authorization", "Bearer static")), null,
                RequestBody.of(BodyType.JSON, "{\"sku\":\"book\",\"qty\":1}"), null);
        RequestItem fetchReq = new RequestItem("req-get", "Get Order", HttpMethod.GET, "${baseUrl}/orders/placeholder",
                null, List.of(KeyValue.of("Authorization", "Bearer static")), null, null, null);
        RequestItem cancelReq = new RequestItem("req-cancel", "Cancel Order", HttpMethod.POST, "${baseUrl}/orders/cancel",
                null, List.of(KeyValue.of("Authorization", "Bearer static")), null,
                RequestBody.of(BodyType.JSON, "{\"orderId\":\"old\"}"), null);
        Project project = new Project(null, 0, "p1", "Shop", null, null, null, null, null, null,
                List.of(loginReq, createReq, fetchReq, cancelReq));

        RequestHistoryEntry h1 = new RequestHistoryEntry("h1", "req-login", "Login", "POST", "${baseUrl}/auth/login",
                "Dev", 100, 200, 40, 128, "");
        RequestHistoryEntry h2 = new RequestHistoryEntry("h2", "req-create", "Create Order", "POST",
                "${baseUrl}/orders", "Dev", 200, 201, 55, 256, "");
        RequestHistoryEntry h3 = new RequestHistoryEntry("h3", "req-get", "Get Order", "GET",
                "${baseUrl}/orders/placeholder", "Dev", 300, 200, 25, 190, "");
        RequestHistoryEntry h4 = new RequestHistoryEntry("h4", "req-cancel", "Cancel Order", "POST",
                "${baseUrl}/orders/cancel", "Dev", 400, 200, 30, 80, "");

        Map<String, HistoryPayload> payloads = Map.of(
                "h1", new HistoryPayload("h1", "POST", "${baseUrl}/auth/login", "https://api.test/auth/login",
                        List.of(), RequestBody.of(BodyType.JSON, "{\"username\":\"alice\"}"),
                        200, List.of(KeyValue.of("Set-Cookie", "SESSION=sess-9988; Path=/")),
                        "{\"data\":{\"access_token\":\"jwt-abc-999\"}}"),
                "h2", new HistoryPayload("h2", "POST", "${baseUrl}/orders", "https://api.test/orders",
                        List.of(KeyValue.of("Authorization", "Bearer jwt-abc-999")),
                        RequestBody.of(BodyType.JSON, "{\"sku\":\"book\",\"qty\":1}"),
                        201, List.of(KeyValue.of("Location", "https://api.test/orders/ord-4242")),
                        "{\"id\":\"ord-4242\",\"status\":\"CREATED\"}"),
                "h3", new HistoryPayload("h3", "GET", "${baseUrl}/orders/placeholder",
                        "https://api.test/orders/ord-4242?ref=ord-4242",
                        List.of(KeyValue.of("Authorization", "Bearer jwt-abc-999"),
                                KeyValue.of("Cookie", "SESSION=sess-9988")),
                        RequestBody.none(), 200, List.of(), "{\"id\":\"ord-4242\"}"),
                "h4", new HistoryPayload("h4", "POST", "${baseUrl}/orders/cancel", "https://api.test/orders/cancel",
                        List.of(KeyValue.of("Authorization", "Bearer jwt-abc-999")),
                        RequestBody.of(BodyType.JSON, "{\"orderId\":\"ord-4242\"}"),
                        200, List.of(), "{\"cancelled\":true}"));

        HistoryScenarioBuilder.Result result = HistoryScenarioBuilder.analyze("Order Flow", project,
                List.of(h1, h2, h3, h4), payloads);
        ScenarioItem scenario = result.scenario();

        assertEquals("Order Flow", scenario.name());
        assertEquals(4, scenario.steps().size());
        assertEquals(3, scenario.edges().size());
        assertFalse(result.bindings().isEmpty());

        Step s1 = scenario.steps().get(0);
        Step s2 = scenario.steps().get(1);
        Step s3 = scenario.steps().get(2);
        Step s4 = scenario.steps().get(3);

        assertTrue(s1.extractors().stream().anyMatch(e -> e.source() == Extractor.Source.JSON_PATH
                && e.expression().equals("$.data.access_token") && e.variable().equals("accessToken")));
        assertTrue(s1.extractors().stream().anyMatch(e -> e.source() == Extractor.Source.HEADER
                && e.expression().equalsIgnoreCase("Set-Cookie")));
        assertEquals(List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                s1.assertions());

        assertTrue(s2.headers().stream().anyMatch(kv -> kv.key().equalsIgnoreCase("Authorization")
                && kv.value().equals("Bearer ${accessToken}")));
        assertTrue(s2.extractors().stream().anyMatch(e -> e.source() == Extractor.Source.JSON_PATH
                && e.expression().equals("$.id") && e.variable().equals("id")));
        assertEquals("201", s2.assertions().get(0).expected());

        assertEquals("${baseUrl}/orders/${id}", s3.urlOverride());
        assertTrue(s3.query().stream().anyMatch(kv -> kv.key().equals("ref") && kv.value().equals("${id}")));
        assertTrue(s3.headers().stream().anyMatch(kv -> kv.key().equalsIgnoreCase("Authorization")
                && kv.value().equals("Bearer ${accessToken}")));

        assertNotNull(s4.bodyOverride());
        assertEquals(BodyOverride.Mode.PATCH, s4.bodyOverride().mode());
        assertEquals("${id}", s4.bodyOverride().fields().get(0).value());
    }

    @Test
    void ignoresTrivialShortLiteralsUnlessKeyMatchesAndSupportsLegacyEntriesWithoutPayload() {
        RequestItem first = new RequestItem("r1", "Step 1", HttpMethod.GET, "${baseUrl}/flags",
                null, null, null, null, null);
        RequestItem second = new RequestItem("r2", "Step 2", HttpMethod.POST, "${baseUrl}/noise",
                null, null, null, RequestBody.of(BodyType.JSON, "{\"active\":\"true\",\"page\":\"1\",\"note\":\"ok\"}"),
                null);
        Project project = new Project(null, 0, "p1", "Demo", null, null, null, null, null, null,
                List.of(first, second));

        RequestHistoryEntry h1 = new RequestHistoryEntry("h1", "r1", "Step 1", "GET", "${baseUrl}/flags",
                "Dev", 10, 200, 10, 10, "");
        RequestHistoryEntry h2 = new RequestHistoryEntry("h2", "r2", "Step 2", "POST", "${baseUrl}/noise",
                "Dev", 20, 200, 10, 10, "");
        Map<String, HistoryPayload> payloads = Map.of(
                "h1", new HistoryPayload("h1", "GET", "${baseUrl}/flags", "https://api.test/flags",
                        List.of(), RequestBody.none(), 200, List.of(), "{\"enabled\":\"true\",\"count\":\"1\"}"),
                "h2", new HistoryPayload("h2", "POST", "${baseUrl}/noise", "https://api.test/noise",
                        List.of(), RequestBody.of(BodyType.JSON, "{\"active\":\"true\",\"page\":\"1\",\"note\":\"ok\"}"),
                        200, List.of(), "{}"));

        HistoryScenarioBuilder.Result trivialResult = HistoryScenarioBuilder.analyze("Trivial", project,
                List.of(h1, h2), payloads);
        assertTrue(trivialResult.bindings().isEmpty());
        assertTrue(trivialResult.scenario().steps().get(0).extractors().isEmpty());

        ScenarioItem legacy = HistoryScenarioBuilder.build("Legacy", project, List.of(h1, h2));
        assertEquals(2, legacy.steps().size());
        assertEquals(1, legacy.edges().size());
        assertEquals("200", legacy.steps().get(0).assertions().get(0).expected());
    }
}
