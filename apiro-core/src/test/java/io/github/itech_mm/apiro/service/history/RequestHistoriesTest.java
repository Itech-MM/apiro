package io.github.itech_mm.apiro.service.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RequestHistoriesTest {

    private static RequestHistoryEntry entry(String id, String name, String method, String url, int status,
                                             String failure) {
        return new RequestHistoryEntry(id, "r-" + id, name, method, url, "Dev", 1, status, 10, 10, failure);
    }

    private static RequestHistoryEntry entry(String id) {
        return entry(id, "Request " + id, "GET", "/" + id, 200, "");
    }

    @Test
    void newestEntryComesFirst() {
        List<RequestHistoryEntry> next = RequestHistories.add(List.of(entry("a")), entry("b"), 10);

        assertEquals(List.of("b", "a"), next.stream().map(RequestHistoryEntry::id).toList());
    }

    @Test
    void oldestEntriesAreDroppedAtTheLimit() {
        List<RequestHistoryEntry> entries = List.of();
        for (int i = 0; i < 5; i++) {
            entries = RequestHistories.add(entries, entry("e" + i), 3);
        }

        assertEquals(List.of("e4", "e3", "e2"), entries.stream().map(RequestHistoryEntry::id).toList());
    }

    @Test
    void theDefaultLimitIsTwoHundred() {
        List<RequestHistoryEntry> entries = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            entries = new ArrayList<>(RequestHistories.add(entries, entry("e" + i), RequestHistories.LIMIT));
        }

        assertEquals(200, entries.size());
        assertEquals("e249", entries.get(0).id());
    }

    @Test
    void sameIdReplacesTheOlderEntry() {
        List<RequestHistoryEntry> next = RequestHistories.add(List.of(entry("a"), entry("b")), entry("a"), 10);

        assertEquals(List.of("a", "b"), next.stream().map(RequestHistoryEntry::id).toList());
    }

    @Test
    void blankFilterKeepsEverything() {
        List<RequestHistoryEntry> entries = List.of(entry("a"), entry("b"));

        assertEquals(entries, RequestHistories.matching(entries, "  "));
        assertEquals(entries, RequestHistories.matching(entries, null));
    }

    @Test
    void filterMatchesNameMethodUrlStatusAndFailureIgnoringCase() {
        RequestHistoryEntry users = entry("1", "List users", "GET", "{{baseUrl}}/users", 200, "");
        RequestHistoryEntry login = entry("2", "Login", "POST", "{{baseUrl}}/auth", 401, "");
        RequestHistoryEntry slow = entry("3", "Report", "GET", "{{baseUrl}}/report", 0, "TIMEOUT");
        List<RequestHistoryEntry> all = List.of(users, login, slow);

        assertEquals(List.of(users), RequestHistories.matching(all, "LIST"));
        assertEquals(List.of(login), RequestHistories.matching(all, "post"));
        assertEquals(List.of(login), RequestHistories.matching(all, "/auth"));
        assertEquals(List.of(login), RequestHistories.matching(all, "401"));
        assertEquals(List.of(slow), RequestHistories.matching(all, "timeout"));
        assertTrue(RequestHistories.matching(all, "nothing like this").isEmpty());
    }

    @Test
    void anEntryWithoutAnIdGetsOne() {
        assertTrue(!new RequestHistoryEntry(null, "r", "n", "GET", "/", "", 1, 200, 1, 1, null).id().isBlank());
    }

    @Test
    void negativeNumbersAreClampedAndFailureIsFlagged() {
        RequestHistoryEntry entry = new RequestHistoryEntry("a", "r", "n", "GET", "/", "", -5, -1, -2, -3, "TIMEOUT");

        assertEquals(0, entry.status());
        assertEquals(0, entry.durationMillis());
        assertEquals(0, entry.sizeBytes());
        assertTrue(entry.failed());
    }

    private static RequestItem sent() {
        return new RequestItem("r1", "List users", HttpMethod.GET, "{{baseUrl}}/users", null, null, null, null,
                null);
    }

    @Test
    void aFinishedSendKeepsStatusDurationAndSizeFromTheResponse() {
        ResponseData data = new ResponseData(201, "Created", 340, 100, 4096, 1, null, null, "secret body");
        SendOutcome outcome = new SendOutcome.Done(new ExchangeResult(data, null, null));

        RequestHistoryEntry entry = RequestHistories.of(sent(), "Dev", 1000, 999, outcome).orElseThrow();

        assertEquals("r1", entry.requestId());
        assertEquals("List users", entry.requestName());
        assertEquals("GET", entry.method());
        assertEquals("Dev", entry.environmentName());
        assertEquals(1000, entry.sentAtMillis());
        assertEquals(201, entry.status());
        assertEquals(340, entry.durationMillis());
        assertEquals(4096, entry.sizeBytes());
        assertTrue(!entry.failed());
    }

    @Test
    void theEntryKeepsTheUrlTemplateAndNeverTheResponseBody() {
        ResponseData data = new ResponseData(200, "OK", 10, 5, 11, 1, null, null, "secret body");
        SendOutcome outcome = new SendOutcome.Done(new ExchangeResult(data, null, null));

        RequestHistoryEntry entry = RequestHistories.of(sent(), "Dev", 1, 1, outcome).orElseThrow();

        assertEquals("{{baseUrl}}/users", entry.urlTemplate());
        assertTrue(!entry.toString().contains("secret body"));
    }

    @Test
    void aFailedSendKeepsTheKindAndNotTheMessage() {
        SendOutcome outcome = new SendOutcome.Failed(FailureKind.UNKNOWN_HOST, "Unknown host api.example.com");

        RequestHistoryEntry entry = RequestHistories.of(sent(), "", 1000, 75, outcome).orElseThrow();

        assertEquals(0, entry.status());
        assertEquals(75, entry.durationMillis());
        assertEquals("UNKNOWN_HOST", entry.failure());
        assertTrue(!entry.toString().contains("api.example.com"));
    }

    @Test
    void aCancelledSendIsNotRecorded() {
        assertEquals(Optional.empty(), RequestHistories.of(sent(), "Dev", 1, 1, new SendOutcome.Cancelled()));
    }
}
