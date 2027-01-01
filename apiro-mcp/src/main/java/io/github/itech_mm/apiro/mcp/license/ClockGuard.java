package io.github.itech_mm.apiro.mcp.license;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public final class ClockGuard {

    private static final String FILE_NAME = "mcp-clock.json";
    private static final Gson GSON = new Gson();

    private final Path file;
    private final Duration skew;

    public ClockGuard(Path workspaceHome, Duration skew) {
        this.file = workspaceHome == null ? null : workspaceHome.resolve(FILE_NAME);
        this.skew = skew == null ? Duration.ofMinutes(5) : skew;
    }

    public boolean checkAndRecord(Instant now) {
        if (file == null || now == null) {
            return true;
        }
        Optional<Instant> lastSeen = readLastSeen();
        if (lastSeen.isPresent() && now.plus(skew).isBefore(lastSeen.get())) {
            return false;
        }
        if (lastSeen.isEmpty() || now.isAfter(lastSeen.get())) {
            writeLastSeen(now);
        }
        return true;
    }

    public Optional<Instant> lastSeen() {
        if (file == null) {
            return Optional.empty();
        }
        return readLastSeen();
    }

    private Optional<Instant> readLastSeen() {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            if (!obj.has("lastSeenEpochSeconds") || !obj.get("lastSeenEpochSeconds").isJsonPrimitive()) {
                return Optional.empty();
            }
            return Optional.of(Instant.ofEpochSecond(obj.get("lastSeenEpochSeconds").getAsLong()));
        } catch (IOException | JsonParseException | IllegalStateException | NumberFormatException error) {
            return Optional.empty();
        }
    }

    private void writeLastSeen(Instant instant) {
        JsonObject obj = new JsonObject();
        obj.addProperty("lastSeenEpochSeconds", instant.getEpochSecond());
        try {
            AtomicFiles.write(file, GSON.toJson(obj));
        } catch (IOException ignored) {
        }
    }
}
