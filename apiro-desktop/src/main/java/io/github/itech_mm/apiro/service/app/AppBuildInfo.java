package io.github.itech_mm.apiro.service.app;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Filtered Maven build metadata and repository URLs for Apiro Desktop.
 */
public final class AppBuildInfo {

    private static final String RESOURCE = "/apiro-desktop.properties";
    private static final AppBuildInfo INSTANCE = load();

    private final String version;
    private final String specVersion;
    private final String buildTimestamp;
    private final String repository;
    private final String docsUrl;
    private final String issuesUrl;
    private final String releasesUrl;

    private AppBuildInfo(String version, String specVersion, String buildTimestamp, String repository,
                         String docsUrl, String issuesUrl, String releasesUrl) {
        this.version = version;
        this.specVersion = specVersion;
        this.buildTimestamp = buildTimestamp;
        this.repository = repository;
        this.docsUrl = docsUrl;
        this.issuesUrl = issuesUrl;
        this.releasesUrl = releasesUrl;
    }

    public static AppBuildInfo current() {
        return INSTANCE;
    }

    public String version() {
        return version;
    }

    public String displayVersion() {
        return version.startsWith("v") ? version : "v" + version;
    }

    public String specVersion() {
        return specVersion;
    }

    public String buildTimestamp() {
        return buildTimestamp;
    }

    public String repository() {
        return repository;
    }

    public String docsUrl() {
        return docsUrl;
    }

    public String issuesUrl() {
        return issuesUrl;
    }

    public String releasesUrl() {
        return releasesUrl;
    }

    public String latestReleaseApiUrl() {
        return "https://api.github.com/repos/" + repository + "/releases/latest";
    }

    public String releaseByTagApiUrl(String tag) {
        return "https://api.github.com/repos/" + repository + "/releases/tags/" + tag;
    }

    public String userAgent() {
        return "Apiro-Desktop/" + version + " (" + System.getProperty("os.name", "unknown")
                + "; Java " + System.getProperty("java.version", "17") + ")";
    }

    public String systemSummary() {
        String fxVersion = System.getProperty("javafx.runtime.version",
                System.getProperty("javafx.version", "bundled"));
        long maxMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
        return String.join("\n",
                "Apiro Desktop: " + displayVersion() + " (spec " + specVersion + ")",
                "Build: " + buildTimestamp,
                "OS: " + System.getProperty("os.name", "unknown") + " "
                        + System.getProperty("os.version", "") + " ("
                        + System.getProperty("os.arch", "unknown") + ")",
                "Java: " + System.getProperty("java.version", "unknown") + " ("
                        + System.getProperty("java.vendor", "unknown") + ")",
                "JavaFX: " + fxVersion,
                "Max Heap: " + maxMb + " MB");
    }

    private static AppBuildInfo load() {
        Properties props = new Properties();
        try (InputStream stream = AppBuildInfo.class.getResourceAsStream(RESOURCE)) {
            if (stream != null) {
                props.load(stream);
            }
        } catch (IOException ignored) {
        }
        return new AppBuildInfo(
                clean(props.getProperty("version"), "1.0.0"),
                clean(props.getProperty("spec.version"), "1.0.0"),
                clean(props.getProperty("build.timestamp"), "local-dev"),
                clean(props.getProperty("repo"), "flexitech-mm/apiro"),
                clean(props.getProperty("docs.url"), "https://flexitech.publicvm.com/apiro/docs/desktop"),
                clean(props.getProperty("issues.url"), "https://github.com/flexitech-mm/apiro/issues/new"),
                clean(props.getProperty("releases.url"), "https://github.com/flexitech-mm/apiro/releases"));
    }

    private static String clean(String value, String fallback) {
        if (value == null || value.isBlank() || value.startsWith("${")) {
            return fallback;
        }
        return value.trim();
    }
}
