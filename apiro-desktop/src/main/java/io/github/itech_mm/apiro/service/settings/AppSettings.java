package io.github.itech_mm.apiro.service.settings;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.core.annotations.properties.Property;
import io.github.itech_framework.core.utils.DataStorageUtil;
import io.github.itech_framework.java_fx.router.config.RouterConfig;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Values;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;

@Service
public class AppSettings {

    private static final String CONNECT_TIMEOUT_KEY = "apiro.settings.connectTimeoutMillis";
    private static final String SOCKET_TIMEOUT_KEY = "apiro.settings.socketTimeoutMillis";
    private static final String MAX_RECENT_KEY = "apiro.settings.maxRecentProjects";
    private static final String HISTORY_LIMIT_KEY = "apiro.settings.historyLimit";
    private static final String DEFAULT_LOCATION_KEY = "apiro.settings.defaultProjectLocation";

    @Property(key = "apiro.settings.connect-timeout-ms", defaultValue = "10000")
    private String configuredConnectTimeout = "10000";

    @Property(key = "apiro.settings.socket-timeout-ms", defaultValue = "30000")
    private String configuredSocketTimeout = "30000";

    @Property(key = "apiro.settings.recent-projects-limit", defaultValue = "10")
    private String configuredMaxRecentProjects = "10";

    @Property(key = "apiro.settings.history-limit", defaultValue = "200")
    private String configuredHistoryLimit = "200";

    @Property(key = "apiro.settings.default-project-location", defaultValue = "")
    private String configuredDefaultLocation = "";

    private int connectTimeoutMillis = AppSettingsValidator.DEFAULT_CONNECT_TIMEOUT_MILLIS;
    private int socketTimeoutMillis = AppSettingsValidator.DEFAULT_SOCKET_TIMEOUT_MILLIS;
    private final ReadOnlyIntegerWrapper maxRecentProjects =
            new ReadOnlyIntegerWrapper(AppSettingsValidator.DEFAULT_MAX_RECENT_PROJECTS);
    private int historyLimit = AppSettingsValidator.DEFAULT_HISTORY_LIMIT;
    private String defaultProjectLocation = "";

    @OnInit
    private void init() {
        int baseConnect = AppSettingsValidator.parseBoundedInt(configuredConnectTimeout,
                AppSettingsValidator.DEFAULT_CONNECT_TIMEOUT_MILLIS, 0, Integer.MAX_VALUE);
        int baseSocket = AppSettingsValidator.parseBoundedInt(configuredSocketTimeout,
                AppSettingsValidator.DEFAULT_SOCKET_TIMEOUT_MILLIS, 0, Integer.MAX_VALUE);
        int baseRecent = AppSettingsValidator.parseBoundedInt(configuredMaxRecentProjects,
                AppSettingsValidator.DEFAULT_MAX_RECENT_PROJECTS, 1, AppSettingsValidator.MAX_RECENT_PROJECTS);
        int baseHistory = AppSettingsValidator.parseBoundedInt(configuredHistoryLimit,
                AppSettingsValidator.DEFAULT_HISTORY_LIMIT, 1, AppSettingsValidator.MAX_HISTORY_LIMIT);
        String baseLocation = configuredDefaultLocation == null ? "" : configuredDefaultLocation.trim();

        connectTimeoutMillis = loadInt(CONNECT_TIMEOUT_KEY, baseConnect, 0, Integer.MAX_VALUE);
        socketTimeoutMillis = loadInt(SOCKET_TIMEOUT_KEY, baseSocket, 0, Integer.MAX_VALUE);
        maxRecentProjects.set(loadInt(MAX_RECENT_KEY, baseRecent, 1, AppSettingsValidator.MAX_RECENT_PROJECTS));
        historyLimit = loadInt(HISTORY_LIMIT_KEY, baseHistory, 1, AppSettingsValidator.MAX_HISTORY_LIMIT);
        defaultProjectLocation = loadString(DEFAULT_LOCATION_KEY, baseLocation);
    }

    public boolean isDarkTheme() {
        try {
            Object stored = DataStorageUtil.load(RouterConfig.getDarkModeKey());
            return Boolean.parseBoolean(String.valueOf(stored).replace("\"", "").trim());
        } catch (RuntimeException error) {
            return EditorStyle.darkProperty().get();
        }
    }

    public void setDarkTheme(boolean dark) {
        DataStorageUtil.save(RouterConfig.getDarkModeKey(), dark);
        EditorStyle.darkProperty().set(dark);
    }

    public int connectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public int socketTimeoutMillis() {
        return socketTimeoutMillis;
    }

    public int maxRecentProjects() {
        return maxRecentProjects.get();
    }

    public ReadOnlyIntegerProperty maxRecentProjectsProperty() {
        return maxRecentProjects.getReadOnlyProperty();
    }

    public int historyLimit() {
        return historyLimit;
    }

    public String defaultProjectLocation() {
        return defaultProjectLocation;
    }

    public Optional<Path> defaultProjectDirectory() {
        if (defaultProjectLocation.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = Path.of(defaultProjectLocation);
            return Files.isDirectory(path) ? Optional.of(path) : Optional.empty();
        } catch (InvalidPathException error) {
            return Optional.empty();
        }
    }

    public RequestSettings defaultRequestSettings() {
        return new RequestSettings(connectTimeoutMillis, socketTimeoutMillis, null, null, null, null);
    }

    public Values snapshot() {
        return new Values(isDarkTheme(), connectTimeoutMillis, socketTimeoutMillis,
                maxRecentProjects.get(), historyLimit, defaultProjectLocation);
    }

    public void save(Values values) {
        if (values == null) {
            return;
        }
        connectTimeoutMillis = Math.max(0, values.connectTimeoutMillis());
        socketTimeoutMillis = Math.max(0, values.socketTimeoutMillis());
        int nextRecent = Math.max(1, Math.min(AppSettingsValidator.MAX_RECENT_PROJECTS, values.maxRecentProjects()));
        historyLimit = Math.max(1, Math.min(AppSettingsValidator.MAX_HISTORY_LIMIT, values.historyLimit()));
        defaultProjectLocation = values.defaultProjectLocation();

        saveValue(CONNECT_TIMEOUT_KEY, String.valueOf(connectTimeoutMillis));
        saveValue(SOCKET_TIMEOUT_KEY, String.valueOf(socketTimeoutMillis));
        saveValue(MAX_RECENT_KEY, String.valueOf(nextRecent));
        saveValue(HISTORY_LIMIT_KEY, String.valueOf(historyLimit));
        saveValue(DEFAULT_LOCATION_KEY, defaultProjectLocation.isEmpty() ? null : defaultProjectLocation);

        maxRecentProjects.set(nextRecent);
        setDarkTheme(values.darkTheme());
    }

    private static int loadInt(String key, int fallback, int min, int max) {
        try {
            Object raw = DataStorageUtil.load(key);
            if (raw == null) {
                return fallback;
            }
            String text = String.valueOf(raw).replace("\"", "").trim();
            return AppSettingsValidator.parseBoundedInt(text, fallback, min, max);
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static String loadString(String key, String fallback) {
        try {
            String stored = DataStorageUtil.load(key, String.class);
            return stored == null ? fallback : stored.trim();
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static void saveValue(String key, Object value) {
        try {
            DataStorageUtil.save(key, value);
        } catch (RuntimeException error) {
            return;
        }
    }
}
