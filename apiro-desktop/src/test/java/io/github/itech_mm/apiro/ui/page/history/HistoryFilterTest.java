package io.github.itech_mm.apiro.ui.page.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.KindFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.StatusFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.Summary;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryFilterTest {

    private static List<HistoryItem> sampleItems() {
        return List.of(
                new HistoryItem(HistoryItem.Kind.REQUEST, "r1", "Get Users", "GET", "https://api.example/users",
                        "Prod", 1000L, 200, "", "", 120L, 1024L, false, "", "e1"),
                new HistoryItem(HistoryItem.Kind.REQUEST, "r2", "Create Order", "POST", "https://api.example/orders",
                        "Mock", 2000L, 422, "", "", 40L, 256L, true, "Invalid Order", "e2"),
                new HistoryItem(HistoryItem.Kind.REQUEST, "r3", "Health", "GET", "https://api.example/health",
                        "Prod", 3000L, 0, "", "TIMEOUT", 5000L, 0L, false, "", "e3"),
                new HistoryItem(HistoryItem.Kind.SCENARIO, "s1", "Checkout Flow", "RUN", "3/3 steps passed",
                        "Prod", 4000L, 0, "PASSED", "", 400L, 0L, false, "", "run1"),
                new HistoryItem(HistoryItem.Kind.SCENARIO, "s2", "Refund Flow", "RUN", "1/2 steps passed",
                        "Prod", 5000L, 0, "FAILED", "", 200L, 0L, false, "", "run2")
        );
    }

    @Test
    void filtersByKindStatusMethodAndQuery() {
        List<HistoryItem> all = sampleItems();

        assertEquals(3, HistoryFilter.filter(all, "", KindFilter.REQUESTS, StatusFilter.ALL, "All methods").size());
        assertEquals(2, HistoryFilter.filter(all, "", KindFilter.SCENARIOS, StatusFilter.ALL, "All methods").size());
        assertEquals(1, HistoryFilter.filter(all, "", KindFilter.MOCKED, StatusFilter.ALL, "All methods").size());

        List<HistoryItem> ok = HistoryFilter.filter(all, "", KindFilter.ALL, StatusFilter.SUCCESS, "All methods");
        assertEquals(2, ok.size());
        assertTrue(ok.stream().anyMatch(i -> i.entryId().equals("e1")));
        assertTrue(ok.stream().anyMatch(i -> i.entryId().equals("run1")));

        List<HistoryItem> clientErr = HistoryFilter.filter(all, "", KindFilter.ALL, StatusFilter.CLIENT_ERROR, "POST");
        assertEquals(1, clientErr.size());
        assertEquals("e2", clientErr.get(0).entryId());

        List<HistoryItem> serverOrErr = HistoryFilter.filter(all, "", KindFilter.ALL, StatusFilter.SERVER_OR_ERROR, "");
        assertEquals(2, serverOrErr.size());
        assertTrue(serverOrErr.stream().anyMatch(i -> i.entryId().equals("e3")));
        assertTrue(serverOrErr.stream().anyMatch(i -> i.entryId().equals("run2")));
    }

    @Test
    void summarizesCountsErrorsAndAverageLatency() {
        List<HistoryItem> all = sampleItems();
        List<HistoryItem> requests = HistoryFilter.filter(all, "", KindFilter.REQUESTS, StatusFilter.ALL, "");
        Summary summary = HistoryFilter.summarize(all, requests);

        assertEquals(5, summary.totalCount());
        assertEquals(3, summary.shownCount());
        assertEquals(2, summary.errorCount());
        assertEquals(1720L, summary.averageMillis());
        assertFalse(HistoryFilter.isError(all.get(0)));
        assertTrue(HistoryFilter.isError(all.get(1)));
        assertTrue(HistoryFilter.isError(all.get(2)));
    }

    @Test
    void convertsHistoryPayloadToResponseDataForDiffing() {
        HistoryItem item = sampleItems().get(0);
        HistoryPayload payload = new HistoryPayload("e1", "GET", "${base}/users", "https://api.example/users",
                List.of(), RequestBody.none(), 200,
                List.of(KeyValue.of("Content-Type", "application/json")),
                "{\"ok\":true}");

        ResponseData data = HistoryFilter.toResponseData(item, payload);
        assertEquals(200, data.status());
        assertEquals(120L, data.totalMillis());
        assertEquals(1024L, data.sizeBytes());
        assertEquals(1, data.headers().size());
        assertEquals("{\"ok\":true}", data.body());
    }
}
