package io.github.itech_mm.apiro.service.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.github.itech_mm.apiro.service.update.SemVer;
import io.github.itech_mm.apiro.service.update.UpdateCheckService;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseAsset;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseInfo;

/**
 * Installs and updates Apiro CLI into side-by-side versioned directories with a stable
 * {@code current} link so running AI agent MCP subprocesses never block updates on Windows,
 * macOS, or Linux.
 */
public final class CliInstaller {
    private static final Logger LOG = LogManager.getLogger(CliInstaller.class);
    private static final Pattern VERSION_TOKEN = Pattern.compile("v?(\\d+\\.\\d+(?:\\.\\d+)?(?:-[0-9A-Za-z.-]+)?)");
    private static final long COMMAND_TIMEOUT_SECONDS = 60;

    public record InstallResult(
            String version,
            Path executable,
            boolean pathAdded,
            String message) {
    }

    private CliInstaller() {
    }

    public static Path managedRoot(String userHome, String localAppData, boolean windows) {
        if (windows) {
            if (localAppData != null && !localAppData.isBlank()) {
                return Path.of(localAppData, "Apiro", "cli");
            }
            if (userHome != null && !userHome.isBlank()) {
                return Path.of(userHome, "AppData", "Local", "Apiro", "cli");
            }
            return Path.of("Apiro", "cli");
        }
        String home = (userHome == null || userHome.isBlank()) ? "." : userHome;
        return Path.of(home, ".local", "share", "apiro", "cli");
    }

    public static Path managedCurrentDir() {
        boolean windows = isWindows();
        return managedRoot(System.getProperty("user.home", ""), System.getenv("LOCALAPPDATA"), windows)
                .resolve("current");
    }

    public static String normalizeVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        Matcher matcher = VERSION_TOKEN.matcher(raw.trim());
        return matcher.find() ? matcher.group(1) : "";
    }

    public static boolean shouldOfferMatchingPreRelease(String desktopVersionRaw, String installedVersionRaw) {
        Optional<SemVer> desktop = SemVer.parse(normalizeVersion(desktopVersionRaw));
        if (desktop.isEmpty() || !desktop.get().isPreRelease()) {
            return false;
        }
        String installedNorm = normalizeVersion(installedVersionRaw);
        if (installedNorm.isBlank()) {
            return true;
        }
        Optional<SemVer> installed = SemVer.parse(installedNorm);
        return installed.isPresent() && desktop.get().isNewerThan(installed.get());
    }

    public static UpdateCheckService.CheckResult checkPreferredRelease(String installedVersionRaw) {
        AppBuildInfo info = AppBuildInfo.current();
        if (shouldOfferMatchingPreRelease(info.version(), installedVersionRaw)) {
            UpdateCheckService.CheckResult tagCheck = UpdateCheckService.checkTag(info.displayVersion());
            if (tagCheck.status() == UpdateCheckService.Status.ERROR || tagCheck.release() != null) {
                return tagCheck;
            }
        }
        return UpdateCheckService.checkLatest();
    }

    public static boolean isUpdateAvailable(String installedVersionRaw, ReleaseInfo latest) {
        if (latest == null || latest.version() == null || latest.version().isBlank()) {
            return false;
        }
        String installedNorm = normalizeVersion(installedVersionRaw);
        String latestNorm = normalizeVersion(latest.version());
        Optional<SemVer> cur = SemVer.parse(installedNorm);
        Optional<SemVer> next = SemVer.parse(latestNorm);
        if (cur.isPresent() && next.isPresent()) {
            return next.get().isNewerThan(cur.get());
        }
        return !latestNorm.isBlank() && !installedNorm.isBlank() && !latestNorm.equalsIgnoreCase(installedNorm);
    }

    public static Optional<ReleaseAsset> selectCliAsset(ReleaseInfo release, String osName, String osArch) {
        if (release == null || release.assets().isEmpty()) {
            return Optional.empty();
        }
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        boolean arm = arch.contains("aarch64") || arch.contains("arm");
        String expectedExt = os.contains("win") ? ".zip" : ".tar.gz";
        String osToken = os.contains("win") ? "windows"
                : (os.contains("mac") || os.contains("darwin")) ? "macos"
                : (os.contains("nux") || os.contains("nix")) ? "linux"
                : "";
        if (osToken.isEmpty()) {
            return Optional.empty();
        }
        List<ReleaseAsset> candidates = release.assets().stream()
                .filter(a -> {
                    String n = a.name().toLowerCase(Locale.ROOT);
                    return n.contains("apiro-cli")
                            && !n.contains("sha256")
                            && n.contains(osToken)
                            && n.endsWith(expectedExt);
                })
                .toList();
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        if (candidates.size() == 1) {
            return Optional.of(candidates.get(0));
        }
        return candidates.stream()
                .filter(a -> {
                    String n = a.name().toLowerCase(Locale.ROOT);
                    return arm
                            ? (n.contains("arm64") || n.contains("aarch64"))
                            : (n.contains("x64") || n.contains("amd64") || n.contains("x86_64"));
                })
                .findFirst()
                .or(() -> Optional.of(candidates.get(0)));
    }

    public static Optional<ReleaseAsset> selectChecksumAsset(ReleaseInfo release) {
        if (release == null || release.assets().isEmpty()) {
            return Optional.empty();
        }
        return release.assets().stream()
                .filter(a -> a.name().equalsIgnoreCase("SHA256SUMS.txt"))
                .findFirst();
    }

    public static Map<String, String> parseSha256Sums(String content) {
        Map<String, String> sums = new LinkedHashMap<>();
        if (content == null || content.isBlank()) {
            return sums;
        }
        for (String line : content.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int sep = trimmed.indexOf(' ');
            if (sep <= 0) {
                sep = trimmed.indexOf('\t');
            }
            if (sep <= 0) {
                continue;
            }
            String hash = trimmed.substring(0, sep).trim().toLowerCase(Locale.ROOT);
            String name = trimmed.substring(sep + 1).trim();
            if (name.startsWith("*")) {
                name = name.substring(1).trim();
            }
            if (hash.length() == 64 && !name.isEmpty()) {
                sums.put(name, hash);
            }
        }
        return sums;
    }

    public static String sha256Hex(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    public static InstallResult installLatest(ReleaseInfo providedRelease, Consumer<String> progress)
            throws IOException, InterruptedException {
        Consumer<String> report = progress == null ? msg -> { } : progress;
        boolean windows = isWindows();
        String osName = System.getProperty("os.name", "");
        String osArch = System.getProperty("os.arch", "");

        ReleaseInfo release = providedRelease;
        if (release == null) {
            report.accept("Checking matching Apiro CLI release…");
            UpdateCheckService.CheckResult check = checkPreferredRelease(null);
            if (check.status() == UpdateCheckService.Status.ERROR) {
                throw new IOException(check.errorMessage());
            }
            release = check.release();
        }
        if (release == null) {
            throw new IOException("No published Apiro CLI release was found.");
        }

        String version = normalizeVersion(release.version());
        if (version.isBlank()) {
            throw new IOException("Could not determine the release version.");
        }

        String tagName = release.tagName();
        ReleaseAsset asset = selectCliAsset(release, osName, osArch)
                .orElseThrow(() -> new IOException(
                        "No Apiro CLI package found for " + osName + " (" + osArch + ") in " + tagName + "."));

        Path root = managedRoot(System.getProperty("user.home", ""), System.getenv("LOCALAPPDATA"), windows);
        Path versionsDir = root.resolve("versions");
        Path currentLink = root.resolve("current");
        Path targetDir = versionsDir.resolve(version);
        Path stagingDir = versionsDir.resolve(".staging-" + version + "-" + System.currentTimeMillis());
        Files.createDirectories(versionsDir);

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        Path tempArchive = Files.createTempFile("apiro-cli-", windows ? ".zip" : ".tar.gz");
        try {
            report.accept("Downloading Apiro CLI v" + version + "…");
            downloadHttps(client, asset.downloadUrl(), tempArchive);

            Optional<ReleaseAsset> sumsAsset = selectChecksumAsset(release);
            if (sumsAsset.isPresent()) {
                report.accept("Verifying SHA-256 checksum…");
                String sumsText = downloadHttpsText(client, sumsAsset.get().downloadUrl());
                String expected = parseSha256Sums(sumsText).get(asset.name());
                if (expected == null || expected.isBlank()) {
                    throw new IOException("SHA256SUMS.txt does not list '" + asset.name() + "'.");
                }
                String actual = sha256Hex(tempArchive);
                if (!expected.equalsIgnoreCase(actual)) {
                    throw new IOException("Checksum mismatch for " + asset.name() + ". Download aborted.");
                }
            }

            report.accept("Extracting Apiro CLI v" + version + "…");
            Files.createDirectories(stagingDir);
            if (windows) {
                extractZipStrippingTopLevel(tempArchive, stagingDir);
            } else {
                extractTarGzStrippingTopLevel(tempArchive, stagingDir);
            }

            String binaryName = windows ? "apiro.exe" : "apiro";
            Path stagedBin = stagingDir.resolve(binaryName);
            if (!Files.isRegularFile(stagedBin)) {
                throw new IOException("Extracted archive did not contain '" + binaryName + "'.");
            }
            if (!windows) {
                stagedBin.toFile().setExecutable(true, false);
            }

            Path activeVersionDir = targetDir;
            if (Files.exists(targetDir, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    deleteRecursively(targetDir);
                    Files.move(stagingDir, targetDir);
                } catch (IOException locked) {
                    // Existing version folder is still in use by a live agent; keep both side-by-side.
                    activeVersionDir = versionsDir.resolve(version + "-" + System.currentTimeMillis());
                    Files.move(stagingDir, activeVersionDir);
                }
            } else {
                Files.move(stagingDir, targetDir);
            }

            report.accept("Activating Apiro CLI v" + version + "…");
            if (windows) {
                switchWindowsCurrent(currentLink, activeVersionDir);
            } else {
                switchUnixCurrent(currentLink, activeVersionDir);
            }

            boolean pathAdded = windows
                    ? ensureWindowsUserPath(currentLink)
                    : ensureUnixLocalBinLink(currentLink.resolve("apiro"));

            cleanupOldVersions(versionsDir, activeVersionDir);

            Path activeExecutable = currentLink.resolve(binaryName);
            String msg = pathAdded
                    ? "Installed Apiro CLI v" + version + " and added it to your PATH. Restart any running AI agents to pick it up."
                    : "Apiro CLI v" + version + " is ready. Restart any running AI agents to use the new version.";
            return new InstallResult(version, activeExecutable, pathAdded, msg);
        } finally {
            try {
                Files.deleteIfExists(tempArchive);
            } catch (IOException ignored) {
            }
            if (Files.exists(stagingDir, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    deleteRecursively(stagingDir);
                } catch (IOException ignored) {
                }
            }
        }
    }

    static void extractZipStrippingTopLevel(Path zipFile, Path destDir) throws IOException {
        Path normalizedDest = destDir.toAbsolutePath().normalize();
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String rawName = entry.getName().replace('\\', '/');
                String stripped = stripTopSegment(rawName);
                if (stripped.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                Path target = normalizedDest.resolve(stripped).normalize();
                if (!target.startsWith(normalizedDest)) {
                    throw new IOException("Refusing to extract unsafe zip entry: " + rawName);
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    Files.copy(zis, target, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private static String stripTopSegment(String name) throws IOException {
        if (name == null || name.isBlank()) {
            return "";
        }
        if (name.startsWith("/") || name.contains("..") || (name.length() >= 2 && name.charAt(1) == ':')) {
            throw new IOException("Refusing to extract unsafe archive path: " + name);
        }
        int slash = name.indexOf('/');
        if (slash < 0) {
            return "";
        }
        return name.substring(slash + 1);
    }

    private static void extractTarGzStrippingTopLevel(Path archive, Path destDir)
            throws IOException, InterruptedException {
        String listing = runCommand(List.of("tar", "-tzf", archive.toString()), null);
        for (String line : listing.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("/") || trimmed.contains("..")) {
                throw new IOException("Refusing to extract unsafe tar entry: " + trimmed);
            }
        }
        runCommand(List.of("tar", "-xzf", archive.toString(), "--strip-components=1", "-C", destDir.toString()), null);
    }

    private static void switchWindowsCurrent(Path currentLink, Path versionDir)
            throws IOException, InterruptedException {
        String linkStr = currentLink.toAbsolutePath().normalize().toString();
        String targetStr = versionDir.toAbsolutePath().normalize().toString();
        validateWindowsPathArg(linkStr);
        validateWindowsPathArg(targetStr);

        if (Files.exists(currentLink, LinkOption.NOFOLLOW_LINKS)) {
            if (isReparseOrLink(currentLink)) {
                runCommand(List.of("cmd.exe", "/c", "rmdir", linkStr), null);
            } else {
                Path backup = currentLink.resolveSibling("current.bak-" + System.currentTimeMillis());
                Files.move(currentLink, backup);
            }
        }
        runCommand(List.of("cmd.exe", "/c", "mklink", "/J", linkStr, targetStr), null);
    }

    private static boolean isReparseOrLink(Path path) {
        if (Files.isSymbolicLink(path)) {
            return true;
        }
        try {
            Path real = path.toRealPath();
            Path abs = path.toAbsolutePath().normalize();
            return !real.equals(abs);
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void validateWindowsPathArg(String path) throws IOException {
        if (path.indexOf('"') >= 0 || path.indexOf('\r') >= 0 || path.indexOf('\n') >= 0 || path.indexOf('\0') >= 0) {
            throw new IOException("Unsupported characters in install path: " + path);
        }
    }

    private static void switchUnixCurrent(Path currentLink, Path versionDir) throws IOException {
        Path tmpLink = currentLink.resolveSibling("current.tmp-" + System.currentTimeMillis());
        try {
            Files.createSymbolicLink(tmpLink, versionDir.toAbsolutePath().normalize());
            try {
                Files.move(tmpLink, currentLink, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException fallback) {
                Files.deleteIfExists(currentLink);
                Files.move(tmpLink, currentLink, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmpLink);
        }
    }

    private static boolean ensureWindowsUserPath(Path currentDir) {
        String target = currentDir.toAbsolutePath().normalize().toString();
        String script = "$target = $env:APIRO_CLI_DIR.TrimEnd('\\');"
                + "$cur = [Environment]::GetEnvironmentVariable('Path', 'User');"
                + "if ($null -eq $cur) { $cur = '' }"
                + "$parts = @($cur -split ';' | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' });"
                + "$exists = $false;"
                + "foreach ($p in $parts) { if ($p.TrimEnd('\\').Equals($target, [StringComparison]::OrdinalIgnoreCase)) { $exists = $true; break } }"
                + "if (-not $exists) { $parts += $env:APIRO_CLI_DIR; [Environment]::SetEnvironmentVariable('Path', ($parts -join ';'), 'User'); Write-Output 'ADDED' }";
        try {
            String output = runCommand(
                    List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script),
                    Map.of("APIRO_CLI_DIR", target));
            return output.contains("ADDED");
        } catch (IOException | InterruptedException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.warn("Could not update Windows user PATH: {}", error.getMessage());
            return false;
        }
    }

    private static boolean ensureUnixLocalBinLink(Path currentBinary) {
        String home = System.getProperty("user.home", "");
        if (home.isBlank()) {
            return false;
        }
        Path localBin = Path.of(home, ".local", "bin");
        Path link = localBin.resolve("apiro");
        try {
            Files.createDirectories(localBin);
            if (Files.exists(link, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(link)) {
                return false;
            }
            Path tmp = localBin.resolve(".apiro.tmp-" + System.currentTimeMillis());
            Files.createSymbolicLink(tmp, currentBinary.toAbsolutePath().normalize());
            try {
                Files.move(tmp, link, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException fallback) {
                Files.deleteIfExists(link);
                Files.move(tmp, link, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException error) {
            LOG.warn("Could not link {}: {}", link, error.getMessage());
            return false;
        }
    }

    public static void cleanupOldVersions(Path versionsDir, Path keepDir) {
        if (versionsDir == null || !Files.isDirectory(versionsDir)) {
            return;
        }
        Path keepNorm = keepDir == null ? null : keepDir.toAbsolutePath().normalize();
        try (Stream<Path> children = Files.list(versionsDir)) {
            for (Path child : children.toList()) {
                if (keepNorm != null && child.toAbsolutePath().normalize().equals(keepNorm)) {
                    continue;
                }
                if (child.getFileName() != null && child.getFileName().toString().startsWith(".staging-")) {
                    continue;
                }
                try {
                    deleteRecursively(child);
                } catch (IOException locked) {
                    LOG.debug("Deferred cleanup of locked CLI directory {}: {}", child, locked.getMessage());
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> walk = Files.walk(path)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        } else {
            Files.deleteIfExists(path);
        }
    }

    private static void downloadHttps(HttpClient client, String url, Path target)
            throws IOException, InterruptedException {
        URI uri = validateHttpsUri(url);
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(3))
                .header("User-Agent", AppBuildInfo.current().userAgent())
                .GET()
                .build();
        HttpResponse<Path> res = client.send(req, HttpResponse.BodyHandlers.ofFile(target));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("Download failed with HTTP " + res.statusCode() + ".");
        }
    }

    private static String downloadHttpsText(HttpClient client, String url)
            throws IOException, InterruptedException {
        URI uri = validateHttpsUri(url);
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", AppBuildInfo.current().userAgent())
                .GET()
                .build();
        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("Checksum download failed with HTTP " + res.statusCode() + ".");
        }
        return res.body();
    }

    private static URI validateHttpsUri(String raw) throws IOException {
        if (raw == null || raw.isBlank()) {
            throw new IOException("Missing download URL.");
        }
        URI uri = URI.create(raw.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Refusing non-HTTPS download URL: " + raw);
        }
        return uri;
    }

    private static String runCommand(List<String> command, Map<String, String> env)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        if (env != null && !env.isEmpty()) {
            pb.environment().putAll(env);
        }
        Process process = pb.start();
        boolean finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + command.get(0));
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.exitValue() != 0) {
            throw new IOException("Command failed (" + command.get(0) + "): " + output.trim());
        }
        return output;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
