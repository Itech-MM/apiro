package io.github.itech_mm.apiro.service.app;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Detects whether the 'apiro' CLI binary is installed and runnable on this system.
 * Always call {@link #detect()} off the JavaFX application thread.
 */
public final class CliDetector {

    private static final long TIMEOUT_SECONDS = 3;

    public record Status(boolean installed, String version, String resolvedPath, String message) {
        public static Status missing(String message) {
            return new Status(false, "", "", message);
        }
    }

    private CliDetector() {
    }

    public static Status detect() {
        String pathEnv = System.getenv("PATH");
        String userHome = System.getProperty("user.home", "");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean windows = os.contains("win");

        Path found = findExecutable(pathEnv, userHome, windows);
        if (found != null) {
            String version = readVersion(found.toString());
            if (version != null) {
                return new Status(true, version, found.toString(),
                        version.isBlank() ? "Apiro CLI is installed." : "Apiro CLI " + version + " is installed.");
            }
        }

        // Fallback: try invoking 'apiro' directly via PATH (handles shell shims/wrappers)
        String fallbackVersion = readVersion(windows ? "apiro.exe" : "apiro");
        if (fallbackVersion != null) {
            return new Status(true, fallbackVersion, found == null ? "apiro" : found.toString(),
                    fallbackVersion.isBlank()
                            ? "Apiro CLI is installed."
                            : "Apiro CLI " + fallbackVersion + " is installed.");
        }

        return Status.missing(
                "Apiro CLI ('apiro') was not found on your PATH. MCP runs through the CLI — install Apiro CLI and click Check again.");
    }

    public static Path findExecutable(String pathEnv, String userHome, boolean windows) {
        return findExecutable(pathEnv, userHome,
                System.getenv("LOCALAPPDATA"), System.getenv("ProgramFiles"), windows);
    }

    public static Path findExecutable(String pathEnv, String userHome, String localAppData, String programFiles,
                                      boolean windows) {
        List<String> names = windows
                ? List.of("apiro.exe", "apiro.cmd", "apiro.bat", "apiro")
                : List.of("apiro");

        List<Path> searchDirs = new ArrayList<>();
        if (pathEnv != null && !pathEnv.isBlank()) {
            for (String entry : pathEnv.split(File.pathSeparator)) {
                String trimmed = entry.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        searchDirs.add(Path.of(trimmed));
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        }
        if (windows) {
            if (localAppData != null && !localAppData.isBlank()) {
                searchDirs.add(Path.of(localAppData, "Apiro"));
                searchDirs.add(Path.of(localAppData, "Programs", "Apiro"));
            }
            if (programFiles != null && !programFiles.isBlank()) {
                searchDirs.add(Path.of(programFiles, "Apiro"));
            }
        } else {
            searchDirs.add(Path.of("/opt/homebrew/bin"));
            searchDirs.add(Path.of("/usr/local/bin"));
            if (userHome != null && !userHome.isBlank()) {
                searchDirs.add(Path.of(userHome, ".local", "bin"));
                searchDirs.add(Path.of(userHome, ".apiro", "bin"));
            }
        }

        for (Path dir : searchDirs) {
            for (String name : names) {
                Path candidate = dir.resolve(name);
                if (Files.isRegularFile(candidate) && (windows || Files.isExecutable(candidate))) {
                    return candidate.toAbsolutePath().normalize();
                }
            }
        }
        return null;
    }

    public static String parseVersionOutput(String raw) {
        if (raw == null) {
            return "";
        }
        String firstLine = raw.strip().lines().findFirst().orElse("").trim();
        if (firstLine.length() > 64) {
            return firstLine.substring(0, 64).trim();
        }
        return firstLine;
    }

    private static String readVersion(String executable) {
        Process process = null;
        try {
            process = new ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return parseVersionOutput(output);
        } catch (IOException | InterruptedException | SecurityException ignored) {
            if (ignored instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}