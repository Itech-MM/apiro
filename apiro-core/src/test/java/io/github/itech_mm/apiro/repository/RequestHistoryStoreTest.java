package io.github.itech_mm.apiro.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RequestHistoryStoreTest {

    private static RequestHistoryEntry entry(String id, long at, int status) {
        return new RequestHistoryEntry(id, "r1", "List users", "GET", "{{baseUrl}}/users", "Dev", at, status, 120,
                2048, "");
    }

    @Test
    void savedEntriesComeBackEqual(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        List<RequestHistoryEntry> entries = List.of(entry("b", 2, 500), entry("a", 1, 200));

        RequestHistoryStore.save(project, "p1", entries);

        assertEquals(entries, RequestHistoryStore.load(project, "p1"));
    }

    @Test
    void historyLivesNextToTheProjectInTheLocalFolder(@TempDir Path dir) {
        Path project = dir.resolve("shop.apiro.json");

        assertEquals(dir.resolve(".apiro").resolve("p1.history.json"), RequestHistoryStore.pathFor(project, "p1"));
    }

    @Test
    void missingFileGivesAnEmptyList(@TempDir Path dir) {
        assertTrue(RequestHistoryStore.load(dir.resolve("shop.apiro.json"), "p1").isEmpty());
    }

    @Test
    void damagedFileGivesAnEmptyList(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        Path file = RequestHistoryStore.pathFor(project, "p1");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{ not json");

        assertTrue(RequestHistoryStore.load(project, "p1").isEmpty());
    }

    @Test
    void projectsKeepSeparateHistories(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        RequestHistoryStore.save(project, "p1", List.of(entry("a", 1, 200)));
        RequestHistoryStore.save(project, "p2", List.of(entry("b", 2, 404)));

        assertEquals(200, RequestHistoryStore.load(project, "p1").get(0).status());
        assertEquals(404, RequestHistoryStore.load(project, "p2").get(0).status());
    }

    @Test
    void projectIdCannotLeaveTheFolder(@TempDir Path dir) {
        Path project = dir.resolve("shop.apiro.json");

        assertEquals(dir.resolve(".apiro"), RequestHistoryStore.pathFor(project, "../../evil").getParent());
    }

    @Test
    void deleteRemovesTheFile(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        RequestHistoryStore.save(project, "p1", List.of(entry("a", 1, 200)));

        RequestHistoryStore.delete(project, "p1");

        assertFalse(Files.exists(RequestHistoryStore.pathFor(project, "p1")));
    }

    @Test
    void deleteIsQuietWhenThereIsNothing(@TempDir Path dir) throws IOException {
        RequestHistoryStore.delete(dir.resolve("shop.apiro.json"), "p1");
    }

    @Test
    void theUrlIsStoredAsTheTemplate(@TempDir Path dir) throws IOException {
        Path project = dir.resolve("shop.apiro.json");
        RequestHistoryStore.save(project, "p1", List.of(entry("a", 1, 200)));

        String json = Files.readString(RequestHistoryStore.pathFor(project, "p1"));

        assertTrue(json.contains("{{baseUrl}}/users"));
    }
}
