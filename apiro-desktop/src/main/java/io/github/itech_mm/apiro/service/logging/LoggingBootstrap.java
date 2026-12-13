package io.github.itech_mm.apiro.service.logging;

import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.config.Configurator;

/**
 * Configures Apiro Desktop's rolling file logging directory, uncaught exception hooks,
 * runtime log level switching, and safe log file reading.
 */
public final class LoggingBootstrap {

    public static final String LOG_DIR_PROPERTY = "apiro.log.dir";
    public static final String ACTIVE_LOG_NAME = "apiro.log";
    private static final String LOGGER_ROOT_PACKAGE = "io.github.itech_mm.apiro";
    private static final List<String> SUPPORTED_LEVELS = List.of("INFO", "DEBUG", "WARN");

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static volatile String currentLevel = "INFO";

    private LoggingBootstrap() {
    }

    /**
     * Must be invoked before Log4j2 initializes (from {@code AppLauncher.main}).
     */
    public static void initialize() {
        if (!INITIALIZED.compareAndSet(false, true)) {
            return;
        }
        Path dir = logsDirectory();
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        System.setProperty(LOG_DIR_PROPERTY, dir.toAbsolutePath().normalize().toString());

        Logger logger = LogManager.getLogger(LoggingBootstrap.class);
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) ->
                logger.error("Uncaught exception on thread [{}]", thread == null ? "unknown" : thread.getName(), throwable));

        AppBuildInfo info = AppBuildInfo.current();
        logger.info("Starting Apiro Desktop {} (OS: {} {}, Java: {}, Logs: {})",
                info.displayVersion(),
                System.getProperty("os.name", "unknown"),
                System.getProperty("os.version", ""),
                System.getProperty("java.version", "unknown"),
                dir);
    }

    public static void installCurrentThreadUncaughtHandler() {
        Logger logger = LogManager.getLogger(LoggingBootstrap.class);
        Thread.currentThread().setUncaughtExceptionHandler((thread, throwable) ->
                logger.error("Uncaught UI exception on thread [{}]", thread.getName(), throwable));
    }

    public static Path logsDirectory() {
        String configured = System.getProperty(LOG_DIR_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured.trim());
        }
        return Path.of(System.getProperty("user.home"), ".apiro", "logs");
    }

    public static Path activeLogFile() {
        return logsDirectory().resolve(ACTIVE_LOG_NAME);
    }

    public static List<String> supportedLevels() {
        return SUPPORTED_LEVELS;
    }

    public static String normalizeLevel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "INFO";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return SUPPORTED_LEVELS.contains(upper) ? upper : "INFO";
    }

    public static String currentLevel() {
        return currentLevel;
    }

    public static void applyLevel(String levelName) {
        String normalized = normalizeLevel(levelName);
        currentLevel = normalized;
        try {
            Level level = Level.toLevel(normalized, Level.INFO);
            Configurator.setLevel(LOGGER_ROOT_PACKAGE, level);
            LogManager.getLogger(LoggingBootstrap.class).info("Log level set to {}", normalized);
        } catch (RuntimeException ignored) {
        }
    }

    public static List<Path> listLogFiles() {
        return listLogFiles(logsDirectory());
    }

    public static List<Path> listLogFiles(Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return List.of();
        }
        List<Path> found = new ArrayList<>();
        try (Stream<Path> stream = Files.list(directory)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".log") || name.endsWith(".log.gz");
                    })
                    .sorted(Comparator
                            .<Path, Boolean>comparing(p -> !ACTIVE_LOG_NAME.equalsIgnoreCase(p.getFileName().toString()))
                            .thenComparing(LoggingBootstrap::lastModifiedMillis, Comparator.reverseOrder()))
                    .forEach(found::add);
        } catch (IOException ignored) {
        }
        return List.copyOf(found);
    }

    public static List<String> readTailLines(Path file, int maxLines) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return List.of();
        }
        int cap = Math.max(1, maxLines);
        Deque<String> ring = new ArrayDeque<>(Math.min(cap, 2048));
        boolean gzip = file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gz");
        try (InputStream raw = Files.newInputStream(file);
             InputStream decoded = gzip ? new GZIPInputStream(raw) : raw;
             BufferedReader reader = new BufferedReader(new InputStreamReader(decoded, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (ring.size() == cap) {
                    ring.removeFirst();
                }
                ring.addLast(LogSanitizer.redact(line));
            }
        }
        return new ArrayList<>(ring);
    }

    private static long lastModifiedMillis(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ignored) {
            return 0L;
        }
    }
}
