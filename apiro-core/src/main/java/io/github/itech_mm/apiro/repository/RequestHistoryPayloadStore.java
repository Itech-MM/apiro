package io.github.itech_mm.apiro.repository;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.model.HistoryPayload;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class RequestHistoryPayloadStore {

    public record Stored(Map<String, HistoryPayload> payloads) {
    }

    private static final String DIRECTORY = ".apiro";
    private static final String SUFFIX = ".history-payloads.json";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private RequestHistoryPayloadStore() {
    }

    public static Path pathFor(Path projectFile, String projectId) {
        Path parent = projectFile.toAbsolutePath().getParent();
        return parent.resolve(DIRECTORY).resolve(projectId.replaceAll("[^A-Za-z0-9._-]", "_") + SUFFIX);
    }

    public static Map<String, HistoryPayload> load(Path projectFile, String projectId) {
        Path file = pathFor(projectFile, projectId);
        if (!Files.exists(file)) {
            return Map.of();
        }
        try {
            Stored stored = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Stored.class);
            if (stored == null || stored.payloads() == null) {
                return Map.of();
            }
            Map<String, HistoryPayload> clean = new LinkedHashMap<>();
            stored.payloads().forEach((key, value) -> {
                if (key != null && !key.isBlank() && value != null) {
                    clean.put(key, value);
                }
            });
            return Collections.unmodifiableMap(clean);
        } catch (IOException | JsonParseException error) {
            return Map.of();
        }
    }

    public static void save(Path projectFile, String projectId, Map<String, HistoryPayload> payloads)
            throws IOException {
        Map<String, HistoryPayload> safe = new LinkedHashMap<>();
        if (payloads != null) {
            payloads.forEach((key, value) -> {
                if (key != null && !key.isBlank() && value != null) {
                    safe.put(key, value);
                }
            });
        }
        AtomicFiles.write(pathFor(projectFile, projectId), GSON.toJson(new Stored(safe)));
    }

    public static void upsertAndPrune(Path projectFile, String projectId, HistoryPayload payload, Set<String> keepIds)
            throws IOException {
        if (payload == null || payload.entryId().isBlank()) {
            return;
        }
        Map<String, HistoryPayload> next = new LinkedHashMap<>(load(projectFile, projectId));
        if (keepIds != null && !keepIds.isEmpty()) {
            next.keySet().retainAll(keepIds);
        }
        next.put(payload.entryId(), payload);
        save(projectFile, projectId, next);
    }

    public static void delete(Path projectFile, String projectId) throws IOException {
        Files.deleteIfExists(pathFor(projectFile, projectId));
    }
}
