package io.github.itech_mm.apiro.service.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Checks GitHub Releases for newer stable Apiro versions and resolves the best installer asset
 * for the current operating system.
 */
public final class UpdateCheckService {

    public static final long AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final Logger LOG = LogManager.getLogger(UpdateCheckService.class);

    private UpdateCheckService() {
    }

    public enum Status {
        UPDATE_AVAILABLE,
        UP_TO_DATE,
        ERROR
    }

    public record ReleaseAsset(String name, String downloadUrl, long sizeBytes) {
    }

    public record ReleaseInfo(
            String tagName,
            String version,
            String title,
            String releaseNotes,
            String htmlUrl,
            String publishedAt,
            List<ReleaseAsset> assets) {

        public String bestDownloadUrl() {
            return selectDownloadUrl(this,
                    System.getProperty("os.name", ""),
                    System.getProperty("os.arch", ""));
        }

        public Optional<ReleaseAsset> bestAsset() {
            return selectBestAsset(this,
                    System.getProperty("os.name", ""),
                    System.getProperty("os.arch", ""));
        }
    }

    public record CheckResult(Status status, String currentVersion, ReleaseInfo release, String errorMessage) {
        public static CheckResult updateAvailable(String currentVersion, ReleaseInfo release) {
            return new CheckResult(Status.UPDATE_AVAILABLE, currentVersion, release, "");
        }

        public static CheckResult upToDate(String currentVersion, ReleaseInfo release) {
            return new CheckResult(Status.UP_TO_DATE, currentVersion, release, "");
        }

        public static CheckResult error(String currentVersion, String message) {
            return new CheckResult(Status.ERROR, currentVersion, null, message == null ? "Unknown error" : message);
        }
    }

    public static boolean shouldAutoCheck(boolean enabled, long lastCheckEpochMs, long nowEpochMs) {
        if (!enabled) {
            return false;
        }
        if (lastCheckEpochMs <= 0L) {
            return true;
        }
        return (nowEpochMs - lastCheckEpochMs) >= AUTO_CHECK_INTERVAL_MS;
    }

    public static CheckResult checkLatest() {
        AppBuildInfo info = AppBuildInfo.current();
        return checkLatest(info.version(), info.latestReleaseApiUrl(), info.userAgent());
    }

    public static CheckResult checkTag(String tagName) {
        AppBuildInfo info = AppBuildInfo.current();
        String normalizedTag = tagName == null ? "" : tagName.trim();
        if (normalizedTag.isEmpty()) {
            return CheckResult.upToDate(info.version(), null);
        }
        if (!normalizedTag.startsWith("v") && !normalizedTag.startsWith("V")) {
            normalizedTag = "v" + normalizedTag;
        }
        return checkLatest(info.version(), info.releaseByTagApiUrl(normalizedTag), info.userAgent());
    }

    public static CheckResult checkLatest(String currentVersion, String endpointUrl, String userAgent) {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpointUrl))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", userAgent == null || userAgent.isBlank() ? "Apiro-Desktop" : userAgent)
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = response.statusCode();
            if (code == 404) {
                LOG.info("No published GitHub release found yet at {}", endpointUrl);
                return CheckResult.upToDate(currentVersion, null);
            }
            if (code == 403 || code == 429) {
                LOG.warn("GitHub update check rate-limited (HTTP {})", code);
                return CheckResult.error(currentVersion,
                        "GitHub API rate limit reached (HTTP " + code + "). Please try again later or open Releases.");
            }
            if (code < 200 || code >= 300) {
                LOG.warn("Update check returned HTTP {}", code);
                return CheckResult.error(currentVersion, "Update server returned HTTP " + code + ".");
            }

            ReleaseInfo latest = parseGitHubReleaseJson(response.body());
            return evaluate(currentVersion, latest);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return CheckResult.error(currentVersion, "Update check was cancelled.");
        } catch (IOException | RuntimeException error) {
            String msg = error.getMessage();
            LOG.warn("Update check failed: {}", msg == null ? error.getClass().getSimpleName() : msg);
            return CheckResult.error(currentVersion,
                    "Could not reach GitHub Releases ("
                            + (msg == null || msg.isBlank() ? error.getClass().getSimpleName() : msg) + ").");
        }
    }

    public static CheckResult evaluate(String currentVersion, ReleaseInfo latest) {
        if (latest == null || latest.version().isBlank()) {
            return CheckResult.upToDate(currentVersion, latest);
        }
        Optional<SemVer> cur = SemVer.parse(currentVersion);
        Optional<SemVer> next = SemVer.parse(latest.version());
        if (cur.isPresent() && next.isPresent()) {
            if (next.get().isNewerThan(cur.get())) {
                LOG.info("New Apiro release available: {} (current: {})", latest.tagName(), currentVersion);
                return CheckResult.updateAvailable(currentVersion, latest);
            }
            LOG.debug("Apiro is up to date (current: {}, latest: {})", currentVersion, latest.tagName());
            return CheckResult.upToDate(currentVersion, latest);
        }
        if (!latest.version().equalsIgnoreCase(currentVersion == null ? "" : currentVersion.replaceFirst("^v", ""))) {
            return CheckResult.updateAvailable(currentVersion, latest);
        }
        return CheckResult.upToDate(currentVersion, latest);
    }

    public static ReleaseInfo parseGitHubReleaseJson(String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        String tag = str(obj, "tag_name");
        String version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
        String title = str(obj, "name");
        if (title.isBlank()) {
            title = tag.isBlank() ? "Apiro " + version : tag;
        }
        String body = str(obj, "body");
        String htmlUrl = str(obj, "html_url");
        if (htmlUrl.isBlank()) {
            htmlUrl = AppBuildInfo.current().releasesUrl();
        }
        String publishedAt = str(obj, "published_at");

        List<ReleaseAsset> assets = new ArrayList<>();
        if (obj.has("assets") && obj.get("assets").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("assets");
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject a = el.getAsJsonObject();
                String name = str(a, "name");
                String url = str(a, "browser_download_url");
                long size = a.has("size") && a.get("size").isJsonPrimitive() ? a.get("size").getAsLong() : 0L;
                if (!name.isBlank() && !url.isBlank()) {
                    assets.add(new ReleaseAsset(name, url, size));
                }
            }
        }
        return new ReleaseInfo(tag, version, title, body, htmlUrl, publishedAt, List.copyOf(assets));
    }

    public static String selectDownloadUrl(ReleaseInfo release, String osName, String osArch) {
        if (release == null) {
            return AppBuildInfo.current().releasesUrl();
        }
        return selectBestAsset(release, osName, osArch)
                .map(ReleaseAsset::downloadUrl)
                .filter(url -> !url.isBlank())
                .orElse(release.htmlUrl());
    }

    public static Optional<ReleaseAsset> selectBestAsset(ReleaseInfo release, String osName, String osArch) {
        if (release == null || release.assets().isEmpty()) {
            return Optional.empty();
        }
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        boolean arm = arch.contains("aarch64") || arch.contains("arm");

        List<ReleaseAsset> desktopAssets = release.assets().stream()
                .filter(a -> !a.name().toLowerCase(Locale.ROOT).contains("-cli"))
                .filter(a -> !a.name().toLowerCase(Locale.ROOT).contains("sha256"))
                .toList();
        List<ReleaseAsset> pool = desktopAssets.isEmpty() ? release.assets() : desktopAssets;

        if (os.contains("win")) {
            return pickByExtensions(pool, arm, List.of(".msi", ".exe", ".zip"));
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return pickByExtensions(pool, arm, List.of(".dmg", ".pkg", ".zip"));
        }
        if (os.contains("nux") || os.contains("nix")) {
            return pickByExtensions(pool, arm, List.of(".deb", ".appimage", ".rpm", ".tar.gz"));
        }
        return Optional.empty();
    }

    private static Optional<ReleaseAsset> pickByExtensions(List<ReleaseAsset> pool, boolean preferArm,
                                                           List<String> extensions) {
        for (String ext : extensions) {
            List<ReleaseAsset> matches = pool.stream()
                    .filter(a -> a.name().toLowerCase(Locale.ROOT).endsWith(ext))
                    .toList();
            if (matches.isEmpty()) {
                continue;
            }
            if (matches.size() == 1) {
                return Optional.of(matches.get(0));
            }
            Optional<ReleaseAsset> archMatch = matches.stream()
                    .filter(a -> {
                        String n = a.name().toLowerCase(Locale.ROOT);
                        return preferArm
                                ? (n.contains("arm64") || n.contains("aarch64"))
                                : (n.contains("x64") || n.contains("amd64") || n.contains("x86_64"));
                    })
                    .findFirst();
            return archMatch.or(() -> Optional.of(matches.get(0)));
        }
        return Optional.empty();
    }

    private static String str(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        return obj.get(key).getAsString().trim();
    }
}
