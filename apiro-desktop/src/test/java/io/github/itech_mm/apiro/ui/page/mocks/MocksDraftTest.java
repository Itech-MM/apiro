package io.github.itech_mm.apiro.ui.page.mocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import java.util.List;
import org.junit.jupiter.api.Test;

class MocksDraftTest {

    private static MockRule rule(String id, String name, String body) {
        return new MockRule(id, name, true, 0, MockRule.Source.MANUAL, "",
                MockMatch.of(HttpMethod.GET, "/" + id), List.of(MockResponse.of(200, body)), "", false);
    }

    @Test
    void preservesRulesAddedViaSaveAsMockWhenRestoringUnsavedDraft() {
        MockRule original = rule("r1", "Original", "{\"v\":1}");
        MockRule edited = rule("r1", "Edited", "{\"v\":2}");
        MockRule savedFromResponse = rule("r2", "Saved", "{\r\n  \"saved\": true\r\n}");

        MocksDraft draft = new MocksDraft();
        draft.keep("p1", List.of(original), List.of(edited));

        List<MockRule> restored = draft.take("p1", List.of(original, savedFromResponse)).orElseThrow();
        assertEquals(List.of(edited, savedFromResponse), restored);
        assertTrue(draft.take("p1", List.of(original, savedFromResponse)).isEmpty());
    }

    @Test
    void keepsUnsavedDeletionsWhileAppendingNewlyAddedRules() {
        MockRule r1 = rule("r1", "One", "{}");
        MockRule r2 = rule("r2", "Two", "{}");
        MockRule r3 = rule("r3", "Added Later", "{}");

        List<MockRule> merged = MocksDraft.merge(List.of(r1, r2), List.of(r1), List.of(r1, r2, r3));
        assertEquals(List.of(r1, r3), merged);
    }
}
