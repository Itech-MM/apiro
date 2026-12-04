package io.github.itech_mm.apiro.service.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

public final class PluginInstaller {
    public record InstallResult(PluginManifest manifest, Path installedDirectory) {
    }

    static final long MAX_DOWNLOAD_BYTES = 25L * 1024 * 1024;
    static final long MAX_EXTRACTED_BYTES = 50L * 1024 * 1024;
    static final int MAX_ENTRIES = 512;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_REDIRECTS = 5;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private static final int BUFFER_SIZE = 8192;

    private PluginInstaller() {
    }

    public static URI validateDownloadUrl(String address) {
        String text = address == null ? "" : address.trim();
        if (text.isEmpty()) {
            throw new PluginException("Enter the URL of a plugin .zip archive");
        }
        try {
            URI uri = URI.create(text);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((!scheme.equals("http") && !scheme.equals("https"))
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new PluginException("Plugin URL must start with http:// or https://");
            }
            return uri;
        } catch (IllegalArgumentException error) {
            throw new PluginException("Plugin URL is invalid: " + error.getMessage(), error);
        }
    }

    public static InstallResult downloadAndInstall(String address, Path pluginsDirectory) {
        URI current = validateDownloadUrl(address);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        Path tempZip = null;
        try {
            tempZip = Files.createTempFile("apiro-plugin-", ".zip");
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                HttpResponse<InputStream> response = send(client, current);
                try (InputStream body = response.body()) {
                    int status = response.statusCode();
                    if (REDIRECTS.contains(status)) {
                        String location = response.headers().firstValue("Location").orElse("");
                        if (location.isBlank()) {
                            throw new PluginException("Download redirect had no target address");
                        }
                        current = validateDownloadUrl(current.resolve(location.trim()).toString());
                        continue;
                    }
                    if (status < 200 || status >= 300) {
                        throw new PluginException("Download failed with HTTP " + status);
                    }
                    copyBounded(body, tempZip, MAX_DOWNLOAD_BYTES,
                            "Plugin archive exceeds the 25 MB download limit");
                    return installZip(tempZip, pluginsDirectory);
                }
            }
            throw new PluginException("Plugin URL redirects too many times");
        } catch (IOException error) {
            throw new PluginException("Could not download plugin: " + error.getMessage(), error);
        } finally {
            deleteQuietly(tempZip);
        }
    }

    public static InstallResult installZip(Path archiveFile, Path pluginsDirectory) {
        if (archiveFile == null || !Files.isRegularFile(archiveFile)) {
            throw new PluginException("Choose an existing plugin .zip file");
        }
        if (pluginsDirectory == null) {
            throw new PluginException("Plugins directory is missing");
        }
        try {
            if (Files.size(archiveFile) > MAX_DOWNLOAD_BYTES) {
                throw new PluginException("Plugin archive exceeds the 25 MB limit");
            }
        } catch (IOException error) {
            throw new PluginException("Could not read plugin archive: " + error.getMessage(), error);
        }
        Path staging = null;
        try {
            staging = Files.createTempDirectory("apiro-plugin-stage-");
            int fileCount = extractSafely(archiveFile, staging);
            if (fileCount == 0) {
                throw new PluginException("Plugin archive is empty");
            }
            Path pluginRoot = locatePluginRoot(staging);
            PluginManifest manifest = parseAndValidateManifest(pluginRoot);
            Path destination = resolvePluginDestination(pluginsDirectory, manifest.id());
            installDirectory(pluginRoot, destination);
            return new InstallResult(manifest, destination);
        } catch (PluginException error) {
            throw error;
        } catch (IOException error) {
            throw new PluginException("Could not install plugin archive: " + error.getMessage(), error);
        } finally {
            deleteTree(staging);
        }
    }

    public static void setEnabled(Path pluginFolder, Path pluginsDirectory, boolean enabled) {
        Path resolved = resolveManagedPluginFolder(pluginFolder, pluginsDirectory);
        Path marker = resolved.resolve(PluginLoader.DISABLED_MARKER);
        try {
            if (enabled) {
                Files.deleteIfExists(marker);
            } else {
                Files.writeString(marker, "disabled\n", StandardCharsets.UTF_8);
            }
        } catch (IOException error) {
            throw new PluginException("Could not " + (enabled ? "enable" : "disable")
                    + " plugin: " + error.getMessage(), error);
        }
    }

    public static void uninstall(Path pluginFolder, Path pluginsDirectory) {
        Path resolved = resolveManagedPluginFolder(pluginFolder, pluginsDirectory);
        try {
            if (Files.isSymbolicLink(resolved)) {
                Files.deleteIfExists(resolved);
            } else {
                try (Stream<Path> walk = Files.walk(resolved)) {
                    List<Path> entries = walk.sorted(Comparator.reverseOrder()).toList();
                    for (Path entry : entries) {
                        Files.deleteIfExists(entry);
                    }
                }
            }
        } catch (IOException error) {
            throw new PluginException("Could not uninstall plugin: " + error.getMessage(), error);
        }
        if (Files.exists(resolved)) {
            throw new PluginException("Could not remove plugin folder: " + resolved.getFileName());
        }
    }

    private static Path resolveManagedPluginFolder(Path pluginFolder, Path pluginsDirectory) {
        if (pluginsDirectory == null) {
            throw new PluginException("Plugins directory is missing");
        }
        if (pluginFolder == null) {
            throw new PluginException("Plugin folder is missing");
        }
        Path base = pluginsDirectory.toAbsolutePath().normalize();
        Path resolved = pluginFolder.toAbsolutePath().normalize();
        if (resolved.equals(base) || !base.equals(resolved.getParent())) {
            throw new PluginException("Plugin folder is outside the plugins directory");
        }
        if (!Files.isDirectory(resolved)) {
            throw new PluginException("Plugin folder does not exist");
        }
        return resolved;
    }

    private static HttpResponse<InputStream> send(HttpClient client, URI uri) {
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(REQUEST_TIMEOUT)
                    .GET()
                    .header("Accept", "application/zip, application/octet-stream, */*")
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new PluginException("Downloading the plugin was interrupted", error);
        } catch (IOException | RuntimeException error) {
            String reason = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            throw new PluginException("Could not reach " + uri.getAuthority() + ": " + reason, error);
        }
    }

    private static void copyBounded(InputStream input, Path target, long limit, String limitMessage) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(target)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw new PluginException(limitMessage);
                }
                out.write(buffer, 0, read);
            }
        }
    }

    private static int extractSafely(Path archiveFile, Path staging) throws IOException {
        Path normalizedRoot = staging.toAbsolutePath().normalize();
        long totalBytes = 0;
        int entryCount = 0;
        int fileCount = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream fileStream = Files.newInputStream(archiveFile);
             ZipInputStream zip = new ZipInputStream(fileStream, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    throw new PluginException("Plugin archive contains more than " + MAX_ENTRIES + " entries");
                }
                String name = sanitizeEntryName(entry.getName());
                if (shouldSkipEntry(name)) {
                    zip.closeEntry();
                    continue;
                }
                Path target = resolveZipEntry(normalizedRoot, name);
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (OutputStream out = Files.newOutputStream(target)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            totalBytes += read;
                            if (totalBytes > MAX_EXTRACTED_BYTES) {
                                throw new PluginException("Extracted plugin exceeds the 50 MB limit");
                            }
                            out.write(buffer, 0, read);
                        }
                    }
                    fileCount++;
                }
                zip.closeEntry();
            }
        } catch (ZipException error) {
            throw new PluginException("File is not a valid .zip archive: " + error.getMessage(), error);
        }
        return fileCount;
    }

    private static String sanitizeEntryName(String raw) {
        if (raw == null || raw.indexOf('\0') >= 0) {
            throw new PluginException("Plugin archive contains an invalid entry name");
        }
        String normalized = raw.replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")) {
            throw new PluginException("Plugin archive contains an unsafe absolute path: " + raw);
        }
        for (String segment : normalized.split("/")) {
            if (segment.equals("..")) {
                throw new PluginException("Plugin archive contains a disallowed parent path: " + raw);
            }
        }
        return normalized;
    }

    private static boolean shouldSkipEntry(String name) {
        if (name.isEmpty()) {
            return true;
        }
        return name.equals("__MACOSX") || name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")
                || name.equals(".DS_Store");
    }

    private static Path resolveZipEntry(Path stagingRoot, String relativeName) {
        Path resolved = stagingRoot.resolve(relativeName).normalize();
        if (!resolved.startsWith(stagingRoot) || resolved.equals(stagingRoot)) {
            throw new PluginException("Plugin archive entry escapes target folder: " + relativeName);
        }
        return resolved;
    }

    private static Path locatePluginRoot(Path staging) throws IOException {
        if (Files.isRegularFile(staging.resolve(PluginLoader.MANIFEST_FILE))) {
            return staging;
        }
        List<Path> children;
        try (Stream<Path> entries = Files.list(staging)) {
            children = entries
                    .filter(Files::isDirectory)
                    .filter(path -> !path.getFileName().toString().equals("__MACOSX"))
                    .toList();
        }
        if (children.size() == 1 && Files.isRegularFile(children.get(0).resolve(PluginLoader.MANIFEST_FILE))) {
            return children.get(0);
        }
        throw new PluginException("Plugin archive must contain " + PluginLoader.MANIFEST_FILE
                + " at the root or inside a single top-level folder");
    }

    private static PluginManifest parseAndValidateManifest(Path pluginRoot) throws IOException {
        Path manifestFile = pluginRoot.resolve(PluginLoader.MANIFEST_FILE);
        String rawManifest = Files.readString(manifestFile, StandardCharsets.UTF_8);
        PluginManifest manifest = PluginManifestJson.parse(rawManifest).manifest();
        manifest.themes().forEach(theme -> PluginPaths.resolveInside(pluginRoot, theme.file()));
        manifest.iconPacks().forEach(pack -> PluginPaths.resolveInside(pluginRoot, pack.file()));
        manifest.fonts().forEach(font -> font.files().forEach(file -> PluginPaths.resolveInside(pluginRoot, file)));
        return manifest;
    }

    private static Path resolvePluginDestination(Path pluginsDirectory, String pluginId) {
        Path normalizedBase = pluginsDirectory.toAbsolutePath().normalize();
        Path resolved = normalizedBase.resolve(pluginId).normalize();
        if (!resolved.startsWith(normalizedBase) || resolved.equals(normalizedBase)) {
            throw new PluginException("Invalid target plugin folder for id: " + pluginId);
        }
        return resolved;
    }

    private static void installDirectory(Path source, Path destination) throws IOException {
        Path parent = destination.getParent();
        Files.createDirectories(parent);
        Path backup = null;
        if (Files.exists(destination)) {
            backup = Files.createTempDirectory(parent, ".apiro-plugin-backup-");
            deleteTree(backup);
            Files.move(destination, backup, StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            copyTree(source, destination);
            deleteTree(backup);
        } catch (IOException | RuntimeException error) {
            deleteTree(destination);
            if (backup != null && Files.exists(backup)) {
                try {
                    Files.move(backup, destination, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException suppressed) {
                    error.addSuppressed(suppressed);
                }
            }
            throw error;
        }
    }

    private static void copyTree(Path source, Path destination) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path entry : walk.toList()) {
                Path relative = source.relativize(entry);
                Path target = destination.resolve(relative);
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(entry, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(PluginInstaller::deleteQuietly);
        } catch (IOException error) {
            return;
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            return;
        }
    }
}
