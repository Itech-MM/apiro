package io.github.itech_mm.apiro.service.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryItemsTest {

    private static HistoryItem request(String id, long at) {
        return HistoryItems.ofRequest(new RequestHistoryEntry(id, "r-" + id, "Request " + id, "GET", "/" + id,
                "Dev", at, 200, 10, 10, null));
    }

    private static HistoryItem run(String scenarioId, long at, String state) {
        RunStep passed = new RunStep("s1", "Step 1", "PASSED", 200, 5, "", "");
        RunStep failed = new RunStep("s2", "Step 2", "FAILED", 500, 5, "", "");
        return HistoryItems.ofRun(scenarioId, new RunRecord(null, at, "Checkout", "Dev", state, "", 40,
                List.of(passed, failed), ""));
    }

    @Test
    void requestKeepsItsTargetAndDetail() {
        HistoryItem item = request("a", 5);

        assertEquals(HistoryItem.Kind.REQUEST, item.kind());
        assertEquals("r-a", item.targetId());
        assertEquals("/a", item.detail());
        assertFalse(item.scenario());
    }

    @Test
    void scenarioRunSummarisesItsSteps() {
        HistoryItem item = run("sc-1", 7, "FAILED");

        assertTrue(item.scenario());
        assertEquals("sc-1", item.targetId());
        assertEquals("Checkout", item.name());
        assertEquals(HistoryItems.SCENARIO_METHOD, item.method());
        assertEquals("FAILED", item.state());
        assertEquals("1/2 steps passed", item.detail());
    }

    @Test
    void mergeSortsNewestFirst() {
        List<HistoryItem> merged = HistoryItems.merge(List.of(request("a", 10), request("b", 30)),
                List.of(run("sc-1", 20, "PASSED")));

        assertEquals(List.of(30L, 20L, 10L), merged.stream().map(HistoryItem::sentAtMillis).toList());
    }

    @Test
    void filterMatchesScenarioKeywordStateAndRequestFields() {
        List<HistoryItem> items = List.of(request("a", 10), run("sc-1", 20, "FAILED"));

        assertEquals(1, HistoryItems.matching(items, "scenario").size());
        assertEquals(1, HistoryItems.matching(items, "failed").size());
        assertEquals(1, HistoryItems.matching(items, "/a").size());
        assertEquals(2, HistoryItems.matching(items, "  ").size());
        assertTrue(HistoryItems.matching(items, "nothing").isEmpty());
    }
}
