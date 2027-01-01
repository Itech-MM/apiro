package io.github.itech_mm.apiro.mcp.license;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

public final class UsageLedger {

    public static final String FILE_NAME = "mcp-usage.json";
    private static final String LOCK_FILE_NAME = "mcp-usage.lock";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final ConcurrentMap<Path, Object> JVM_LOCKS = new ConcurrentHashMap<>();

    public record Snapshot(
            String licenseId,
            String date,
            int sends,
            int proposals,
            long outputBytes,
            int toolCalls) {

        public Snapshot {
            licenseId = licenseId == null ? "" : licenseId;
            date = date == null ? "" : date;
            sends = Math.max(0, sends);
            proposals = Math.max(0, proposals);
            outputBytes = Math.max(0L, outputBytes);
            toolCalls = Math.max(0, toolCalls);
        }

        public static Snapshot empty(String licenseId, String date) {
            return new Snapshot(licenseId, date, 0, 0, 0L, 0);
        }

        public long estimatedTokens() {
            return outputBytes <= 0L ? 0L : (long) Math.ceil(outputBytes / 4.0);
        }
    }

    private static final String INTEGRITY_FIELD = "integrity";
    private static final String INTEGRITY_PREFIX = "apiro-usage-v1|";

    private record LoadedState(Snapshot snapshot, boolean tampered) {
    }

    private final Path file;
    private final Path lockFile;
    private final String licenseId;
    private final Clock clock;
    private final ClockGuard clockGuard;

    private UsageLedger(Path file, Path lockFile, String licenseId, Clock clock, ClockGuard clockGuard) {
        this.file = file;
        this.lockFile = lockFile;
        this.licenseId = licenseId == null ? "" : licenseId;
        this.clock = clock == null ? Clock.systemUTC() : clock.withZone(ZoneOffset.UTC);
        this.clockGuard = clockGuard;
    }

    public static UsageLedger noop() {
        return new UsageLedger(null, null, "", Clock.systemUTC(), null);
    }

    public static UsageLedger at(Path workspaceHome, String licenseId) {
        return at(workspaceHome, licenseId, Clock.systemUTC());
    }

    public static UsageLedger at(Path workspaceHome, String licenseId, Clock clock) {
        if (workspaceHome == null) {
            return noop();
        }
        Path normalized = workspaceHome.toAbsolutePath().normalize();
        return new UsageLedger(
                normalized.resolve(FILE_NAME),
                normalized.resolve(LOCK_FILE_NAME),
                licenseId,
                clock,
                new ClockGuard(normalized, Rs256TokenVerifier.DEFAULT_CLOCK_SKEW));
    }

    public static Snapshot readSnapshot(Path workspaceHome, String licenseId) {
        return at(workspaceHome, licenseId).snapshot();
    }

    public String resetsAt() {
        return todayUtc().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toString();
    }

    public Snapshot snapshot() {
        LocalDate today = effectiveTodayUtc();
        if (file == null) {
            return Snapshot.empty(licenseId, today.toString());
        }
        return withLock(state -> state.snapshot());
    }

    public boolean tryConsumeSend(int count, Integer maxSendsPerDay) {
        int delta = Math.max(1, count);
        if (file == null) {
            return maxSendsPerDay == null || delta <= maxSendsPerDay;
        }
        boolean[] allowed = {false};
        withLock(state -> {
            Snapshot current = state.snapshot();
            if (state.tampered() || (maxSendsPerDay != null && current.sends() + delta > maxSendsPerDay)) {
                allowed[0] = false;
                return current;
            }
            allowed[0] = true;
            return new Snapshot(
                    current.licenseId(),
                    current.date(),
                    current.sends() + delta,
                    current.proposals(),
                    current.outputBytes(),
                    current.toolCalls());
        });
        return allowed[0];
    }

    public boolean tryConsumeProposal(int count, Integer maxProposalsPerDay) {
        int delta = Math.max(1, count);
        if (file == null) {
            return maxProposalsPerDay == null || delta <= maxProposalsPerDay;
        }
        boolean[] allowed = {false};
        withLock(state -> {
            Snapshot current = state.snapshot();
            if (state.tampered() || (maxProposalsPerDay != null && current.proposals() + delta > maxProposalsPerDay)) {
                allowed[0] = false;
                return current;
            }
            allowed[0] = true;
            return new Snapshot(
                    current.licenseId(),
                    current.date(),
                    current.sends(),
                    current.proposals() + delta,
                    current.outputBytes(),
                    current.toolCalls());
        });
        return allowed[0];
    }

    public boolean tryRecordToolOutput(long outputBytesDelta, Integer maxDailyOutputBytes) {
        long delta = Math.max(0L, outputBytesDelta);
        if (file == null) {
            return maxDailyOutputBytes == null || delta <= maxDailyOutputBytes;
        }
        boolean[] allowed = {false};
        withLock(state -> {
            Snapshot current = state.snapshot();
            if (state.tampered()) {
                allowed[0] = false;
                return current;
            }
            if (maxDailyOutputBytes != null && current.outputBytes() + delta > maxDailyOutputBytes) {
                allowed[0] = false;
                return new Snapshot(
                        current.licenseId(),
                        current.date(),
                        current.sends(),
                        current.proposals(),
                        current.outputBytes(),
                        current.toolCalls() + 1);
            }
            allowed[0] = true;
            return new Snapshot(
                    current.licenseId(),
                    current.date(),
                    current.sends(),
                    current.proposals(),
                    current.outputBytes() + delta,
                    current.toolCalls() + 1);
        });
        return allowed[0];
    }

    public void recordToolCall() {
        if (file == null) {
            return;
        }
        withLock(state -> {
            Snapshot current = state.snapshot();
            if (state.tampered()) {
                return current;
            }
            return new Snapshot(
                    current.licenseId(),
                    current.date(),
                    current.sends(),
                    current.proposals(),
                    current.outputBytes(),
                    current.toolCalls() + 1);
        });
    }

    private Snapshot withLock(Function<LoadedState, Snapshot> updater) {
        LocalDate today = effectiveTodayUtc();
        Object monitor = JVM_LOCKS.computeIfAbsent(lockFile, ignored -> new Object());
        synchronized (monitor) {
            try {
                Path parent = lockFile.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                try (FileChannel channel = FileChannel.open(
                        lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                     FileLock ignored = channel.lock()) {
                    LoadedState state = readEffective(today);
                    Snapshot next = updater.apply(state);
                    if (!state.tampered() && !next.equals(state.snapshot())) {
                        writeSnapshot(next);
                    }
                    return next;
                }
            } catch (IOException error) {
                LoadedState state = readEffective(today);
                return updater.apply(state);
            }
        }
    }

    private LoadedState readEffective(LocalDate today) {
        String todayStr = today.toString();
        if (file == null || !Files.isRegularFile(file)) {
            return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            String storedLicense = stringField(obj, "licenseId");
            String storedDate = stringField(obj, "date");
            if (!licenseId.equals(storedLicense)) {
                return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
            }
            if (!storedDate.isEmpty()) {
                try {
                    LocalDate parsedDate = LocalDate.parse(storedDate);
                    if (parsedDate.isBefore(today)) {
                        return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
                    }
                    Snapshot snapshot = new Snapshot(
                            licenseId,
                            storedDate,
                            intField(obj, "sends"),
                            intField(obj, "proposals"),
                            longField(obj, "outputBytes"),
                            intField(obj, "toolCalls"));
                    String storedIntegrity = stringField(obj, INTEGRITY_FIELD);
                    boolean tampered = !storedIntegrity.isEmpty()
                            && !MessageDigest.isEqual(
                                    storedIntegrity.getBytes(StandardCharsets.UTF_8),
                                    computeIntegrity(snapshot).getBytes(StandardCharsets.UTF_8));
                    return new LoadedState(snapshot, tampered);
                } catch (DateTimeParseException ignored) {
                    return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
                }
            }
            return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
        } catch (IOException | JsonParseException | IllegalStateException error) {
            return new LoadedState(Snapshot.empty(licenseId, todayStr), false);
        }
    }

    private void writeSnapshot(Snapshot snapshot) throws IOException {
        JsonObject obj = new JsonObject();
        obj.addProperty("licenseId", snapshot.licenseId());
        obj.addProperty("date", snapshot.date());
        obj.addProperty("sends", snapshot.sends());
        obj.addProperty("proposals", snapshot.proposals());
        obj.addProperty("outputBytes", snapshot.outputBytes());
        obj.addProperty("toolCalls", snapshot.toolCalls());
        obj.addProperty(INTEGRITY_FIELD, computeIntegrity(snapshot));
        AtomicFiles.write(file, GSON.toJson(obj) + "\n");
    }

    private static String computeIntegrity(Snapshot snapshot) {
        String canonical = INTEGRITY_PREFIX
                + snapshot.licenseId() + "|"
                + snapshot.date() + "|"
                + snapshot.sends() + "|"
                + snapshot.proposals() + "|"
                + snapshot.outputBytes() + "|"
                + snapshot.toolCalls();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is not available.", error);
        }
    }

    private LocalDate effectiveTodayUtc() {
        LocalDate nowDate = todayUtc();
        if (clockGuard == null) {
            return nowDate;
        }
        Optional<Instant> lastSeen = clockGuard.lastSeen();
        if (lastSeen.isEmpty()) {
            return nowDate;
        }
        LocalDate guardDate = lastSeen.get().atZone(ZoneOffset.UTC).toLocalDate();
        return guardDate.isAfter(nowDate) ? guardDate : nowDate;
    }

    private LocalDate todayUtc() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    private static String stringField(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return "";
        }
        return obj.get(key).getAsString();
    }

    private static int intField(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return 0;
        }
        try {
            return Math.max(0, obj.get(key).getAsInt());
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static long longField(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return 0L;
        }
        try {
            return Math.max(0L, obj.get(key).getAsLong());
        } catch (NumberFormatException error) {
            return 0L;
        }
    }
}
