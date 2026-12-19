package io.github.itech_mm.apiro.mcp.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

public final class AuditLog {

    public static final String FILE_NAME = "mcp-audit.jsonl";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final Path file;
    private final Object lock = new Object();

    private AuditLog(Path file) {
        this.file = file;
    }

    public static AuditLog at(Path workspaceHome) {
        return new AuditLog(workspaceHome == null ? null : workspaceHome.resolve(FILE_NAME));
    }

    public static AuditLog noop() {
        return new AuditLog(null);
    }

    public Path file() {
        return file;
    }

    public void append(AuditEntry entry) {
        if (file == null || entry == null) {
            return;
        }
        String line = GSON.toJson(entry) + "\n";
        synchronized (lock) {
            try {
                Path parent = file.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(
                        file,
                        line,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                return;
            }
        }
    }

    public List<AuditEntry> readAll() {
        if (file == null || !Files.exists(file)) {
            return List.of();
        }
        synchronized (lock) {
            try {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                List<AuditEntry> entries = new ArrayList<>();
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    try {
                        AuditEntry parsed = GSON.fromJson(trimmed, AuditEntry.class);
                        if (parsed != null) {
                            entries.add(parsed);
                        }
                    } catch (JsonParseException ignored) {
                        continue;
                    }
                }
                return List.copyOf(entries);
            } catch (IOException error) {
                return List.of();
            }
        }
    }

    public List<AuditEntry> readRecent(int limit) {
        List<AuditEntry> all = readAll();
        int cap = Math.max(1, limit);
        if (all.size() <= cap) {
            return all;
        }
        return all.subList(all.size() - cap, all.size());
    }

    public void clear() {
        if (file == null) {
            return;
        }
        synchronized (lock) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
            }
        }
    }
}
