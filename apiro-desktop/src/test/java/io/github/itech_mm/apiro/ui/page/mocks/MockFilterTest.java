package io.github.itech_mm.apiro.ui.page.mocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.LogFilter;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.LogSummary;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.RuleFilter;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.RuleSummary;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MockFilterTest {

    @Test
    void filtersAndSummarizesRulesIncludingIssues() {
        MockRule active = MockRule.of("Get Users", MockMatch.of(HttpMethod.GET, "/users"), MockResponse.of(200, "[]"));
        MockRule disabled = MockRule.of("Disabled", MockMatch.of(HttpMethod.POST, "/users"),
                MockResponse.of(201, "{}")).withEnabled(false);
        MockRule shadowed = MockRule.of("Shadowed", MockMatch.of(HttpMethod.GET, "/users"), MockResponse.of(200, "{}"));

        List<MockRule> rules = List.of(active, disabled, shadowed);
        Set<String> shadowedIds = Set.of(shadowed.id());

        assertTrue(MockFilter.matchesRuleFilter(active, false, RuleFilter.ENABLED));
        assertFalse(MockFilter.matchesRuleFilter(disabled, false, RuleFilter.ENABLED));
        assertTrue(MockFilter.matchesRuleFilter(disabled, false, RuleFilter.DISABLED));
        assertTrue(MockFilter.matchesRuleFilter(shadowed, true, RuleFilter.ISSUES));
        assertFalse(MockFilter.matchesRuleFilter(active, false, RuleFilter.ISSUES));

        RuleSummary summary = MockFilter.summarizeRules(rules, shadowedIds);
        assertEquals(3, summary.totalRules());
        assertEquals(2, summary.enabledRules());
        assertEquals(1, summary.disabledRules());
        assertEquals(1, summary.issueRules());
    }

    @Test
    void filtersAndSummarizesMockServerLogs() {
        List<MockServerLog> logs = List.of(
                new MockServerLog(1000L, "GET", "/api/users", 200, 4L, "Get Users", true, ""),
                new MockServerLog(2000L, "POST", "/api/orders?dryRun=true", 404, 2L, "", false, ""),
                new MockServerLog(3000L, "DELETE", "/api/users/42", 500, 1L, "", false, "TIMEOUT")
        );

        LogSummary summary = MockFilter.summarizeLogs(logs);
        assertEquals(3, summary.totalLogs());
        assertEquals(1, summary.matchedLogs());
        assertEquals(2, summary.unmatchedLogs());

        assertEquals(1, MockFilter.filterLogs(logs, LogFilter.MATCHED, "").size());
        assertEquals(2, MockFilter.filterLogs(logs, LogFilter.UNMATCHED, "").size());
        assertEquals(1, MockFilter.filterLogs(logs, LogFilter.UNMATCHED, "orders").size());
    }

    @Test
    void normalizesHitPathAndMethodForRuleCreation() {
        assertEquals(HttpMethod.POST, MockFilter.parseMethod("post"));
        assertEquals(HttpMethod.GET, MockFilter.parseMethod("UNKNOWN"));
        assertEquals("/api/orders", MockFilter.normalizeHitPath("/api/orders?dryRun=true"));
        assertEquals("/health", MockFilter.normalizeHitPath("health"));
        assertEquals("/", MockFilter.normalizeHitPath(""));
        assertEquals("POST /api/orders", MockFilter.defaultRuleNameForHit("post", "/api/orders?x=1"));
    }
}
