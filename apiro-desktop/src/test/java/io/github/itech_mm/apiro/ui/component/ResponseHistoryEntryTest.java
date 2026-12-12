package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.ResponseData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResponseHistoryEntryTest {

    @Test
    void filtersByRequestIdSortsNewestFirstAndJoinsPayloads() {
        RequestHistoryEntry older = new RequestHistoryEntry(
                "e-1", "req-a", "List Users", "GET", "https://api.example.com/users",
                "Dev", 1_000L, 200, 85L, 128L, "", false, "");
        RequestHistoryEntry otherReq = new RequestHistoryEntry(
                "e-2", "req-b", "Get Order", "GET", "https://api.example.com/orders",
                "Dev", 2_000L, 200, 40L, 64L, "", false, "");
        RequestHistoryEntry newer = new RequestHistoryEntry(
                "e-3", "req-a", "List Users", "GET", "https://api.example.com/users",
                "Prod", 3_000L, 201, 110L, 256L, "", true, "Users Mock");
        RequestHistoryEntry missingPayload = new RequestHistoryEntry(
                "e-4", "req-a", "List Users", "GET", "https://api.example.com/users",
                "Dev", 2_500L, 0, 500L, 0L, "Connection refused", false, "");

        HistoryPayload olderPayload = new HistoryPayload(
                "e-1", "GET", "https://api.example.com/users", "https://api.example.com/users",
                List.of(), RequestBody.none(), 200,
                List.of(KeyValue.of("Content-Type", "application/json")), "{\"count\":1}");
        HistoryPayload newerPayload = new HistoryPayload(
                "e-3", "GET", "https://api.example.com/users", "https://api.example.com/users",
                List.of(), RequestBody.none(), 201,
                List.of(KeyValue.of("Content-Type", "application/json")), "{\"count\":2}");

        List<ResponseHistoryEntry> result = ResponseHistoryEntry.forRequest(
                "req-a",
                List.of(older, otherReq, newer, missingPayload),
                Map.of("e-1", olderPayload, "e-3", newerPayload));

        assertEquals(3, result.size());
        assertEquals("e-3", result.get(0).id());
        assertTrue(result.get(0).hasPayload());
        assertTrue(result.get(0).mocked());
        assertEquals("Users Mock", result.get(0).mockRuleName());
        assertNotNull(result.get(0).responseData());
        assertEquals(201, result.get(0).responseData().status());
        assertEquals("{\"count\":2}", result.get(0).responseData().body());
        assertEquals(1, result.get(0).responseData().headers().size());

        assertEquals("e-4", result.get(1).id());
        assertFalse(result.get(1).hasPayload());
        assertNull(result.get(1).responseData());
        assertEquals("Connection refused", result.get(1).failure());

        assertEquals("e-1", result.get(2).id());
        assertTrue(result.get(2).hasPayload());
        assertEquals("{\"count\":1}", result.get(2).responseData().body());
    }

    @Test
    void capsResultAtMaxEntries() {
        List<RequestHistoryEntry> many = new ArrayList<>();
        for (int i = 0; i < ResponseHistoryEntry.MAX_ENTRIES + 12; i++) {
            many.add(new RequestHistoryEntry(
                    "e-" + i, "req-cap", "Ping", "GET", "https://api.example.com/ping",
                    "", 1_000L + i, 200, 10L, 2L, ""));
        }
        List<ResponseHistoryEntry> result = ResponseHistoryEntry.forRequest("req-cap", many, Map.of());
        assertEquals(ResponseHistoryEntry.MAX_ENTRIES, result.size());
        assertEquals("e-" + (ResponseHistoryEntry.MAX_ENTRIES + 11), result.get(0).id());
    }

    @Test
    void detectsTruncatedPayloadAndComputesDiffSummary() {
        String full = "x".repeat(HistoryPayload.MAX_SNIPPET_CHARS + 100);
        RequestHistoryEntry entry = new RequestHistoryEntry(
                "e-big", "req-big", "Big", "GET", "https://api.example.com/big",
                "", 5_000L, 200, 90L, full.length(), "");
        HistoryPayload payload = new HistoryPayload(
                "e-big", "GET", "https://api.example.com/big", "https://api.example.com/big",
                List.of(), RequestBody.none(), 200, List.of(), full);

        List<ResponseHistoryEntry> list = ResponseHistoryEntry.forRequest(
                "req-big", List.of(entry), Map.of("e-big", payload));
        assertEquals(1, list.size());
        assertTrue(list.get(0).truncatedPayload());

        ResponseData base = new ResponseData(200, "OK", 10L, 0L, 12L, 1, List.of(), List.of(), "{\"a\":1}");
        ResponseData same = new ResponseData(200, "OK", 20L, 0L, 12L, 1, List.of(), List.of(), "{\"a\":1}");
        ResponseData changed = new ResponseData(200, "OK", 20L, 0L, 12L, 1, List.of(), List.of(), "{\"a\":2}");

        assertEquals("identical", ResponseHistoryEntry.diffSummary(base, same));
        assertEquals("+1/-1", ResponseHistoryEntry.diffSummary(base, changed));
        assertEquals("", ResponseHistoryEntry.diffSummary(null, changed));
    }
}
