package io.github.itech_mm.apiro.service.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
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

    @Test
    void buildsConditionalCaseRuleFromRequestAndResponse() {
        RequestItem request = new RequestItem(null, "Login", HttpMethod.POST, "${baseUrl}/users/${id}",
                List.of(KeyValue.of("mode", "${mode}"), new KeyValue("ignored", "1", false)),
                List.of(), null,
                RequestBody.of(BodyType.JSON, "{\"password\":\"${pw}\",\"nested\":{\"role\":\"admin\"}}"),
                null);
        ResponseData response = new ResponseData(401, "Unauthorized", 5, 4, 2, 1,
                List.of(KeyValue.of("Content-Type", "application/json")), List.of(), "{\"error\":\"bad\"}");
        UnaryOperator<String> resolver = text -> text
                .replace("${baseUrl}", "http://localhost:8080/api")
                .replace("${id}", "42")
                .replace("${mode}", "strict")
                .replace("${pw}", "wrong");
        MockRule caseRule = MockRules.fromRequestCase(request, new ExchangeResult(response, null, List.of()),
                "http://localhost:8080/api", resolver, MockRule.Source.CAPTURED);
        assertEquals("Login (401)", caseRule.name());
        assertEquals("/users/42", caseRule.match().path());
        assertEquals(List.of(KeyValue.of("mode", "strict")), caseRule.match().query());
        assertEquals(List.of(
                new Assertion(Assertion.Source.JSON_PATH, "$.password", Assertion.Operator.EQUALS, "wrong"),
                new Assertion(Assertion.Source.JSON_PATH, "$.nested.role", Assertion.Operator.EQUALS, "admin")),
                caseRule.match().body());
        assertEquals(401, caseRule.responses().get(0).status());
    }

    @Test
    void findsExistingSameTargetPreferringUnconditionalRuleAndSupportsUpdates() {
        MockRule conditional = MockRule.of("Bad login",
                new MockMatch(HttpMethod.POST, "/login", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.password", Assertion.Operator.EQUALS, "bad"))),
                MockResponse.of(401, ""));
        MockRule baseline = new MockRule("base", "Login", true, 0, MockRule.Source.MANIFEST, "ep1",
                MockMatch.of(HttpMethod.POST, "/login/"), List.of(MockResponse.of(200, "{\"ok\":true}")), "h", false);
        MockRule other = MockRule.of("Get login", MockMatch.of(HttpMethod.GET, "/login"), MockResponse.of(200, ""));

        MockRule found = MockRules.findSameTarget(List.of(conditional, baseline, other),
                MockMatch.of(HttpMethod.POST, "/login")).orElseThrow();
        assertEquals("base", found.id());

        MockRule appended = MockRules.withAppendedResponse(found, MockResponse.of(429, ""));
        assertEquals(2, appended.responses().size());
        assertTrue(appended.edited());

        MockRule replaced = MockRules.withReplacedResponse(found, MockResponse.of(500, "{}"));
        assertEquals(1, replaced.responses().size());
        assertEquals(500, replaced.responses().get(0).status());
        assertTrue(replaced.edited());

        List<MockRule> updatedList = MockRules.replaceRule(List.of(conditional, baseline), replaced);
        assertEquals(replaced, updatedList.get(1));
    }

    @Test
    void detectsShadowedRulesWithoutFlaggingHigherSpecificityCases() {
        MockRule baseline = new MockRule("base", "Login OK", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.POST, "/login"), List.of(MockResponse.of(200, "{}")), "", false);
        MockRule failureCase = new MockRule("fail", "Login 401", true, 0, MockRule.Source.CAPTURED, "",
                new MockMatch(HttpMethod.POST, "/login", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.password", Assertion.Operator.EQUALS, "wrong"))),
                List.of(MockResponse.of(401, "{}")), "", false);
        assertTrue(MockRules.shadowedBy(List.of(baseline, failureCase)).isEmpty());

        MockRule higherPriorityBaseline = baseline.withPriority(-1);
        Map<String, MockRule> blockedByPriority = MockRules.shadowedBy(List.of(higherPriorityBaseline, failureCase));
        assertEquals("base", blockedByPriority.get("fail").id());

        MockRule duplicateCatchAll = new MockRule("dup", "Login Copy", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.POST, "/login"), List.of(MockResponse.of(500, "{}")), "", false);
        assertEquals("base", MockRules.shadowedBy(List.of(baseline, duplicateCatchAll)).get("dup").id());

        MockRule disabledBroad = baseline.withEnabled(false);
        assertTrue(MockRules.shadowedBy(List.of(disabledBroad, duplicateCatchAll)).isEmpty());

        MockRule wildcard = new MockRule("wild", "Pets catch-all", true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/pets/**"), List.of(MockResponse.of(200, "{}")), "", false);
        MockRule lowerFeatured = new MockRule("feat", "Featured", true, 5, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/pets/featured"), List.of(MockResponse.of(200, "{}")), "", false);
        assertEquals("wild", MockRules.shadowedBy(List.of(wildcard, lowerFeatured)).get("feat").id());
    }

    @Test
    void normalizesTargetPathsForEndpointGrouping() {
        assertEquals("/", MockRules.normalizeTargetPath(null));
        assertEquals("/", MockRules.normalizeTargetPath(""));
        assertEquals("/", MockRules.normalizeTargetPath("/"));
        assertEquals("/login", MockRules.normalizeTargetPath("login/"));
        assertEquals("/pets/{id}", MockRules.normalizeTargetPath(" /pets/{id}// "));
    }

    @Test
    void extractsHeadersFormMultipartAndJsonArrayConditionsInRequestCases() {
        RequestItem formRequest = new RequestItem(null, "Submit", HttpMethod.POST, "http://api/submit",
                List.of(),
                List.of(KeyValue.of("X-Role", "${role}"), new KeyValue("Host", "api", true),
                        new KeyValue("Disabled", "1", false)),
                null,
                new RequestBody(BodyType.FORM, "", null, null,
                        List.of(KeyValue.of("grant_type", "password"), KeyValue.of("username", "${user}"),
                                new KeyValue("skip", "no", false)),
                        null, null),
                null);
        UnaryOperator<String> resolver = s -> s.replace("${role}", "admin").replace("${user}", "alice");
        MockRule formCase = MockRules.fromRequestCase(formRequest, null, "http://api", resolver,
                MockRule.Source.MANUAL);
        assertEquals(List.of(KeyValue.of("X-Role", "admin")), formCase.match().headers());
        assertEquals(List.of(
                new Assertion(Assertion.Source.JSON_PATH, "$.grant_type", Assertion.Operator.EQUALS, "password"),
                new Assertion(Assertion.Source.JSON_PATH, "$.username", Assertion.Operator.EQUALS, "alice")),
                formCase.match().body());

        RequestItem multipartRequest = new RequestItem(null, "Upload", HttpMethod.POST, "http://api/upload",
                List.of(), List.of(), null,
                new RequestBody(BodyType.MULTIPART, "", null, null, null,
                        List.of(FormPart.text("folder", "avatars"), FormPart.file("file", "/tmp/cat.png")), null),
                null);
        MockRule multipartCase = MockRules.fromRequestCase(multipartRequest, null, "http://api",
                UnaryOperator.identity(), MockRule.Source.MANUAL);
        assertEquals(List.of(
                new Assertion(Assertion.Source.JSON_PATH, "$.folder", Assertion.Operator.EQUALS, "avatars"),
                new Assertion(Assertion.Source.JSON_PATH, "$.file", Assertion.Operator.EQUALS, "cat.png")),
                multipartCase.match().body());

        RequestItem arrayRequest = new RequestItem(null, "Batch", HttpMethod.POST, "http://api/batch",
                List.of(), List.of(), null,
                RequestBody.of(BodyType.JSON, "[{\"id\":1,\"action\":\"create\"}]"), null);
        MockRule arrayCase = MockRules.fromRequestCase(arrayRequest, null, "http://api",
                UnaryOperator.identity(), MockRule.Source.MANUAL);
        assertEquals(List.of(
                new Assertion(Assertion.Source.JSON_PATH, "$[0].id", Assertion.Operator.EQUALS, "1"),
                new Assertion(Assertion.Source.JSON_PATH, "$[0].action", Assertion.Operator.EQUALS, "create")),
                arrayCase.match().body());
    }

    @Test
    void listsAllSameTargetCandidatesInRuleOrder() {
        MockRule first = new MockRule("c1", "First", true, 1, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.POST, "/login"), List.of(MockResponse.of(200, "{}")), "", false);
        MockRule second = new MockRule("c2", "Specific", true, 0, MockRule.Source.CAPTURED, "",
                new MockMatch(HttpMethod.POST, "/login/", List.of(), List.of(),
                        List.of(new Assertion(Assertion.Source.JSON_PATH, "$.mode", Assertion.Operator.EQUALS, "strict"))),
                List.of(MockResponse.of(401, "{}")), "", false);
        MockRule other = MockRule.of("Other", MockMatch.of(HttpMethod.GET, "/login"), MockResponse.of(200, "{}"));

        List<MockRule> candidates = MockRules.findSameTargetCandidates(List.of(first, other, second),
                MockMatch.of(HttpMethod.POST, "login"));
        assertEquals(List.of("c2", "c1"), candidates.stream().map(MockRule::id).toList());
    }
}
