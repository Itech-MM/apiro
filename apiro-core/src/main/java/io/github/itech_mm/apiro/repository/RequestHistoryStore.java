package io.github.itech_mm.apiro.repository;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public final class RequestHistoryStore {

    public record Stored(List<RequestHistoryEntry> entries) {
    }

    private static final String DIRECTORY = ".apiro";
    private static final String SUFFIX = ".history.json";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private RequestHistoryStore() {
    }

    public static Path pathFor(Path projectFile, String projectId) {
        Path parent = projectFile.toAbsolutePath().getParent();
        return parent.resolve(DIRECTORY).resolve(projectId.replaceAll("[^A-Za-z0-9._-]", "_") + SUFFIX);
    }

    public static List<RequestHistoryEntry> load(Path projectFile, String projectId) {
        Path file = pathFor(projectFile, projectId);
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            Stored stored = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Stored.class);
            if (stored == null || stored.entries() == null) {
                return List.of();
            }
            return stored.entries().stream().filter(Objects::nonNull).toList();
        } catch (IOException | JsonParseException error) {
            return List.of();
        }
    }

    public static void save(Path projectFile, String projectId, List<RequestHistoryEntry> entries)
            throws IOException {
        AtomicFiles.write(pathFor(projectFile, projectId), GSON.toJson(new Stored(entries)));
    }

    public static void delete(Path projectFile, String projectId) throws IOException {
        Files.deleteIfExists(pathFor(projectFile, projectId));
    }
}
