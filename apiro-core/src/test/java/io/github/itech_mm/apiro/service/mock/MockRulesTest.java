package io.github.itech_mm.apiro.service.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import java.util.List;
import org.junit.jupiter.api.Test;

class MockRulesTest {

    @Test
    void extractsRelativePathAndConvertsPathVariables() {
        assertEquals("/pets/{id}", MockRules.extractPath("${baseUrl}/pets/${id}?expand=true", "http://localhost:8080/api"));
        assertEquals("/pets/42", MockRules.extractPath("http://localhost:8080/api/pets/42", "http://localhost:8080/api"));
        assertEquals("/", MockRules.extractPath("", ""));
    }

    @Test
    void buildsCapturedRuleWithoutHopByHopHeaders() {
        RequestItem request = RequestItem.of("Get Pet", HttpMethod.GET, "${baseUrl}/pets/${id}");
        ResponseData response = new ResponseData(201, "Created", 12, 10, 11, 1,
                List.of(KeyValue.of("Content-Type", "application/json"), KeyValue.of("Content-Length", "11")),
                List.of(), "{\"id\":1}");
        MockRule rule = MockRules.fromRequest(request, new ExchangeResult(response, null, List.of()), "",
                MockRule.Source.CAPTURED);
        assertEquals("Get Pet", rule.name());
        assertEquals(MockRule.Source.CAPTURED, rule.source());
        assertEquals("/pets/{id}", rule.match().path());
        assertEquals(201, rule.responses().get(0).status());
        assertEquals(List.of(KeyValue.of("Content-Type", "application/json")), rule.responses().get(0).headers());
        assertEquals("{\"id\":1}", rule.responses().get(0).body());
    }

    @Test
    void detectsTokenLikeValuesInMockBodies() {
        assertTrue(MockRules.looksLikeSecret("{\"token\":\"eyJhbGciOiJIUzI1NiJ9.abcdefghijkl.mnop\"}").isPresent());
        assertTrue(MockRules.looksLikeSecret("{\"apiKey\":\"super-secret-value-123456\"}").isPresent());
        assertFalse(MockRules.looksLikeSecret("{\"token\":\"${mockToken}\",\"name\":\"Pet\"}").isPresent());
    }

    @Test
    void treatsCrlfAndLfBodiesAsEquivalentWhenComparingRules() {
        MockRule crlf = new MockRule("r1", "Pets", true, 0, MockRule.Source.CAPTURED, "",
                MockMatch.of(HttpMethod.GET, "/pets"),
                List.of(MockResponse.of(200, "{\r\n  \"ok\": true\r\n}")), "", false);
        MockRule lf = new MockRule("r1", "Pets", true, 0, MockRule.Source.CAPTURED, "",
                MockMatch.of(HttpMethod.GET, "/pets"),
                List.of(MockResponse.of(200, "{\n  \"ok\": true\n}")), "", false);
        MockRule changed = new MockRule("r1", "Pets", true, 0, MockRule.Source.CAPTURED, "",
                MockMatch.of(HttpMethod.GET, "/pets"),
                List.of(MockResponse.of(200, "{\n  \"ok\": false\n}")), "", false);
        assertTrue(MockRules.sameRules(List.of(crlf), List.of(lf)));
        assertFalse(MockRules.sameRules(List.of(crlf), List.of(changed)));
    }
}
