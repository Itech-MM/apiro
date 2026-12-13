package io.github.itech_mm.apiro.service.logging;

import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Packages sanitized environment metadata and recent rolling log files into a single zip archive
 * suitable for attaching to support tickets or GitHub issues.
 */
public final class DiagnosticsExporter {

    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final int MAX_LOG_FILES = 5;
    private static final int MAX_LINES_PER_FILE = 15_000;

    private DiagnosticsExporter() {
    }

    public static String suggestedFileName() {
        return "apiro-diagnostics-" + FILE_STAMP.format(LocalDateTime.now()) + ".zip";
    }

    public static ExportResult export(Path destination, Path logsDirectory, Map<String, String> appMetadata)
            throws IOException {
        if (destination == null) {
            throw new IllegalArgumentException("destination is required");
        }
        Path parent = destination.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = Files.createTempFile(parent != null ? parent : Path.of("."), "apiro-diag-", ".tmp");
        int includedLogs = 0;
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temp), StandardCharsets.UTF_8)) {
                writeSystemInfo(zip, appMetadata);
                List<Path> logFiles = LoggingBootstrap.listLogFiles(logsDirectory);
                int count = Math.min(MAX_LOG_FILES, logFiles.size());
                for (int i = 0; i < count; i++) {
                    Path logFile = logFiles.get(i);
                    String entryName = "logs/" + sanitizedEntryName(logFile);
                    writeSanitizedLogEntry(zip, entryName, logFile);
                    includedLogs++;
                }
            }
            Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
            return new ExportResult(destination, includedLogs, Files.size(destination));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void writeSystemInfo(ZipOutputStream zip, Map<String, String> appMetadata) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Apiro Diagnostics Summary ===\n");
        sb.append("Generated: ").append(LocalDateTime.now()).append('\n');
        sb.append(AppBuildInfo.current().systemSummary()).append('\n');
        sb.append("Log Level: ").append(LoggingBootstrap.currentLevel()).append('\n');
        if (appMetadata != null && !appMetadata.isEmpty()) {
            sb.append("\n=== Application State (Non-Secret) ===\n");
            for (Map.Entry<String, String> entry : appMetadata.entrySet()) {
                if (entry.getKey() != null) {
                    sb.append(entry.getKey()).append(": ")
                            .append(LogSanitizer.redact(entry.getValue() == null ? "" : entry.getValue()))
                            .append('\n');
                }
            }
        }
        zip.putNextEntry(new ZipEntry("system-info.txt"));
        zip.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void writeSanitizedLogEntry(ZipOutputStream zip, String entryName, Path logFile) throws IOException {
        boolean gzip = logFile.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gz");
        zip.putNextEntry(new ZipEntry(entryName));
        try (InputStream raw = Files.newInputStream(logFile);
             InputStream decoded = gzip ? new GZIPInputStream(raw) : raw;
             BufferedReader reader = new BufferedReader(new InputStreamReader(decoded, StandardCharsets.UTF_8))) {
            String line;
            int written = 0;
            while ((line = reader.readLine()) != null && written < MAX_LINES_PER_FILE) {
                String safe = LogSanitizer.redact(line) + "\n";
                zip.write(safe.getBytes(StandardCharsets.UTF_8));
                written++;
            }
        }
        zip.closeEntry();
    }

    private static String sanitizedEntryName(Path logFile) {
        String name = logFile.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".gz")) {
            return name.substring(0, name.length() - 3);
        }
        return name;
    }

    public record ExportResult(Path archive, int logFileCount, long bytes) {
    }
}
