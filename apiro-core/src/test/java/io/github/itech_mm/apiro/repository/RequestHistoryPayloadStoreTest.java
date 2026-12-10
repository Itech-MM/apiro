package io.github.itech_mm.apiro.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.RequestBody;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RequestHistoryPayloadStoreTest {

    @Test
    void upsertsAndPrunesPayloadsSafely(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        HistoryPayload p1 = new HistoryPayload("e1", "POST", "${baseUrl}/login", "https://api.test/login",
                List.of(KeyValue.of("Content-Type", "application/json")),
                RequestBody.of(BodyType.JSON, "{\"user\":\"ada\"}"), 200,
                List.of(KeyValue.of("Content-Type", "application/json")), "{\"token\":\"tok-1\"}");
        HistoryPayload p2 = new HistoryPayload("e2", "GET", "${baseUrl}/orders", "https://api.test/orders",
                List.of(KeyValue.of("Authorization", "Bearer tok-1")), RequestBody.none(), 200,
                List.of(), "[{\"id\":\"o-9\"}]");

        RequestHistoryPayloadStore.upsertAndPrune(project, "proj-1", p1, Set.of("e1"));
        RequestHistoryPayloadStore.upsertAndPrune(project, "proj-1", p2, Set.of("e2"));

        Map<String, HistoryPayload> loaded = RequestHistoryPayloadStore.load(project, "proj-1");
        assertEquals(1, loaded.size());
        assertFalse(loaded.containsKey("e1"));
        assertEquals(p2, loaded.get("e2"));

        RequestHistoryPayloadStore.delete(project, "proj-1");
        assertFalse(Files.exists(RequestHistoryPayloadStore.pathFor(project, "proj-1")));
    }

    @Test
    void truncatesOversizedSnippets() {
        String huge = "x".repeat(HistoryPayload.MAX_SNIPPET_CHARS + 500);
        HistoryPayload payload = new HistoryPayload("e1", "POST", "/big", "/big", List.of(),
                RequestBody.of(BodyType.TEXT, huge), 200, List.of(), huge);

        assertEquals(HistoryPayload.MAX_SNIPPET_CHARS, payload.responseBodySnippet().length());
        assertEquals(HistoryPayload.MAX_SNIPPET_CHARS, payload.requestBody().text().length());
        assertTrue(payload.status() == 200);
    }
}
