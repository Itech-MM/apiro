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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class CliDetector {

    private static final long TIMEOUT_SECONDS = 10;
    private static final long MAX_CONFIG_BYTES = 65_536;
    private static final String DESKTOP_MAIN_CLASS = "io.github.itech_mm.apiro.applauncher";
    private static final String DESKTOP_ARTIFACT = "apiro-desktop";
    private static final Pattern ANSI_ESCAPE = Pattern.compile("\u001B\\[[;\\d]*m");
    private static final Pattern BANNER_VERSION = Pattern.compile(
            "::\\s*Apiro CLI\\s*::.*?\\(v?([0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:-[0-9A-Za-z.-]+)?)\\)",
            Pattern.CASE_INSENSITIVE);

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
        Path currentExecutable = resolveCurrentExecutable();

        Path found = findExecutable(
                pathEnv,
                userHome,
                System.getenv("LOCALAPPDATA"),
                System.getenv("ProgramFiles"),
                windows,
                currentExecutable);
        if (found != null) {
            Status status = probe(found.toString(), found.toString(), windows);
            if (status != null) {
                return status;
            }
            return new Status(true, "", found.toString(), "Apiro CLI is installed.");
        }

        return Status.missing(
                "Apiro CLI ('apiro') was not found on your PATH. MCP runs through the CLI — install Apiro CLI and click Check again.");
    }

    private static Status probe(String executable, String resolvedPath, boolean windows) {
        String help = runProbe(executable, "help", true, windows);
        if (help != null) {
            String version = parseHelpVersion(help);
            return new Status(true, version, resolvedPath,
                    version.isBlank() ? "Apiro CLI is installed." : "Apiro CLI " + version + " is installed.");
        }
        String version = runProbe(executable, "--version", true, windows);
        if (version != null) {
            String parsed = parseVersionOutput(version);
            return new Status(true, parsed, resolvedPath,
                    parsed.isBlank() ? "Apiro CLI is installed." : "Apiro CLI " + parsed + " is installed.");
        }
        return null;
    }

    public static Path findExecutable(String pathEnv, String userHome, boolean windows) {
        return findExecutable(pathEnv, userHome,
                System.getenv("LOCALAPPDATA"), System.getenv("ProgramFiles"), windows);
    }

    public static Path findExecutable(String pathEnv, String userHome, String localAppData, String programFiles,
                                      boolean windows) {
        return findExecutable(pathEnv, userHome, localAppData, programFiles, windows, resolveCurrentExecutable());
    }

    static Path findExecutable(String pathEnv, String userHome, String localAppData, String programFiles,
                               boolean windows, Path currentExecutable) {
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
                searchDirs.add(Path.of(localAppData, "Apiro", "cli", "current"));
            }
        } else {
            searchDirs.add(Path.of("/opt/homebrew/bin"));
            searchDirs.add(Path.of("/usr/local/bin"));
            if (userHome != null && !userHome.isBlank()) {
                searchDirs.add(Path.of(userHome, ".local", "bin"));
                searchDirs.add(Path.of(userHome, ".local", "share", "apiro", "cli", "current"));
                searchDirs.add(Path.of(userHome, ".apiro", "bin"));
            }
        }

        for (Path dir : searchDirs) {
            for (String name : names) {
                Path candidate = dir.resolve(name);
                if (Files.isRegularFile(candidate) && (windows || Files.isExecutable(candidate))) {
                    Path normalized = candidate.toAbsolutePath().normalize();
                    if (isDesktopAppCandidate(normalized, currentExecutable, windows)) {
                        continue;
                    }
                    return normalized;
                }
            }
        }
        return null;
    }

    static boolean isDesktopAppCandidate(Path candidate, Path currentExecutable, boolean windows) {
        if (candidate == null) {
            return false;
        }
        Path realCandidate = resolveRealPath(candidate);
        if (currentExecutable != null) {
            Path realCurrent = resolveRealPath(currentExecutable);
            if (isSameExecutable(candidate, currentExecutable, windows)
                    || isSameExecutable(realCandidate, realCurrent, windows)) {
                return true;
            }
            if (windows && isSameDesktopDirectory(realCandidate, realCurrent)) {
                return true;
            }
        }
        return hasDesktopAppConfig(realCandidate) || hasDesktopAppConfig(candidate);
    }

    private static Path resolveCurrentExecutable() {
        return ProcessHandle.current().info().command()
                .filter(cmd -> !cmd.isBlank())
                .map(cmd -> {
                    try {
                        return Path.of(cmd).toAbsolutePath().normalize();
                    } catch (RuntimeException ignored) {
                        return null;
                    }
                })
                .orElse(null);
    }

    private static Path resolveRealPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException | SecurityException ignored) {
            return path.toAbsolutePath().normalize();
        }
    }

    private static boolean isSameExecutable(Path first, Path second, boolean windows) {
        if (first == null || second == null) {
            return false;
        }
        try {
            if (Files.isSameFile(first, second)) {
                return true;
            }
        } catch (IOException | SecurityException ignored) {
        }
        String firstText = first.toAbsolutePath().normalize().toString();
        String secondText = second.toAbsolutePath().normalize().toString();
        return windows ? firstText.equalsIgnoreCase(secondText) : firstText.equals(secondText);
    }

    private static boolean isSameDesktopDirectory(Path candidate, Path currentExecutable) {
        Path currentFileName = currentExecutable.getFileName();
        if (currentFileName == null || !currentFileName.toString().equalsIgnoreCase("apiro.exe")) {
            return false;
        }
        Path candidateDir = candidate.getParent();
        Path currentDir = currentExecutable.getParent();
        if (candidateDir == null || currentDir == null) {
            return false;
        }
        return candidateDir.toAbsolutePath().normalize().toString()
                .equalsIgnoreCase(currentDir.toAbsolutePath().normalize().toString());
    }

    private static boolean hasDesktopAppConfig(Path executable) {
        Path dir = executable.getParent();
        if (dir == null) {
            return false;
        }
        if (containsDesktopConfig(dir.resolve("app"))) {
            return true;
        }
        Path dirName = dir.getFileName();
        if (dirName != null && dirName.toString().equalsIgnoreCase("MacOS") && dir.getParent() != null) {
            return containsDesktopConfig(dir.getParent().resolve("app"));
        }
        return false;
    }

    private static boolean containsDesktopConfig(Path appDir) {
        if (appDir == null || !Files.isDirectory(appDir)) {
            return false;
        }
        try (Stream<Path> entries = Files.list(appDir)) {
            for (Path entry : entries.toList()) {
                Path name = entry.getFileName();
                if (name == null || !Files.isRegularFile(entry)) {
                    continue;
                }
                if (!name.toString().toLowerCase(Locale.ROOT).endsWith(".cfg")) {
                    continue;
                }
                if (Files.size(entry) > MAX_CONFIG_BYTES) {
                    continue;
                }
                String content = Files.readString(entry, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
                if (content.contains(DESKTOP_MAIN_CLASS) || content.contains(DESKTOP_ARTIFACT)) {
                    return true;
                }
            }
        } catch (IOException | SecurityException ignored) {
        }
        return false;
    }

    public static String parseHelpVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = ANSI_ESCAPE.matcher(raw).replaceAll("");
        Matcher matcher = BANNER_VERSION.matcher(cleaned);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return "";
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

    private static String runProbe(String executable, String arg, boolean captureOutput, boolean windows) {
        String lower = executable.toLowerCase(Locale.ROOT);
        List<String> command = windows && (lower.endsWith(".cmd") || lower.endsWith(".bat"))
                ? List.of("cmd.exe", "/c", executable, arg)
                : List.of(executable, arg);
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
            builder.environment().put("NO_COLOR", "1");
            builder.environment().put("APIRO_BANNER", "on");
            if (!captureOutput) {
                builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            }
            process = builder.start();
            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            if (!captureOutput) {
                return "";
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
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
