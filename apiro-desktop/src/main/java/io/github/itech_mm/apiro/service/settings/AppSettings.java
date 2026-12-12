package io.github.itech_mm.apiro.service.settings;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.core.annotations.properties.Property;
import io.github.itech_framework.core.utils.DataStorageUtil;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemePreference;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Values;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.SimpleBooleanProperty;

@Service
public class AppSettings {

    private static final String CONNECT_TIMEOUT_KEY = "apiro.settings.connectTimeoutMillis";
    private static final String SOCKET_TIMEOUT_KEY = "apiro.settings.socketTimeoutMillis";
    private static final String MAX_RECENT_KEY = "apiro.settings.maxRecentProjects";
    private static final String HISTORY_LIMIT_KEY = "apiro.settings.historyLimit";
    private static final String DEFAULT_LOCATION_KEY = "apiro.settings.defaultProjectLocation";
    private static final String SSL_VERIFICATION_KEY = "apiro.settings.sslVerification";
    private static final String COOKIES_ENABLED_KEY = "apiro.settings.cookiesEnabled";
    private static final String QUICK_PANEL_KEY = "apiro.settings.quickPanelVisible";
    private static final String QUICK_PANEL_WIDTH_KEY = "apiro.settings.quickPanelWidth";
    private static final String WORKSPACE_SPLIT_HORIZONTAL_KEY = "apiro.settings.workspaceSplitHorizontal";
    private static final String SIDEBAR_VISIBLE_KEY = "apiro.settings.sidebarVisible";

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

    @Property(key = "apiro.settings.ssl-verification", defaultValue = "true")
    private String configuredSslVerification = "true";

    @Property(key = "apiro.settings.cookies-enabled", defaultValue = "true")
    private String configuredCookiesEnabled = "true";

    private int connectTimeoutMillis = AppSettingsValidator.DEFAULT_CONNECT_TIMEOUT_MILLIS;
    private int socketTimeoutMillis = AppSettingsValidator.DEFAULT_SOCKET_TIMEOUT_MILLIS;
    private final ReadOnlyIntegerWrapper maxRecentProjects =
            new ReadOnlyIntegerWrapper(AppSettingsValidator.DEFAULT_MAX_RECENT_PROJECTS);
    private int historyLimit = AppSettingsValidator.DEFAULT_HISTORY_LIMIT;
    private String defaultProjectLocation = "";
    private final ReadOnlyBooleanWrapper sslVerification =
            new ReadOnlyBooleanWrapper(AppSettingsValidator.DEFAULT_SSL_VERIFICATION);
    private final ReadOnlyBooleanWrapper cookiesEnabled =
            new ReadOnlyBooleanWrapper(AppSettingsValidator.DEFAULT_COOKIES_ENABLED);
    private final BooleanProperty quickPanelVisible = new SimpleBooleanProperty(false);
    private int quickPanelWidth = 320;
    private final BooleanProperty workspaceSplitHorizontal = new SimpleBooleanProperty(false);
    private final BooleanProperty sidebarVisible = new SimpleBooleanProperty(true);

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
        boolean baseSsl = parseBoolean(configuredSslVerification, AppSettingsValidator.DEFAULT_SSL_VERIFICATION);
        boolean baseCookies = parseBoolean(configuredCookiesEnabled, AppSettingsValidator.DEFAULT_COOKIES_ENABLED);

        connectTimeoutMillis = loadInt(CONNECT_TIMEOUT_KEY, baseConnect, 0, Integer.MAX_VALUE);
        socketTimeoutMillis = loadInt(SOCKET_TIMEOUT_KEY, baseSocket, 0, Integer.MAX_VALUE);
        maxRecentProjects.set(loadInt(MAX_RECENT_KEY, baseRecent, 1, AppSettingsValidator.MAX_RECENT_PROJECTS));
        historyLimit = loadInt(HISTORY_LIMIT_KEY, baseHistory, 1, AppSettingsValidator.MAX_HISTORY_LIMIT);
        defaultProjectLocation = loadString(DEFAULT_LOCATION_KEY, baseLocation);
        sslVerification.set(loadBoolean(SSL_VERIFICATION_KEY, baseSsl));
        cookiesEnabled.set(loadBoolean(COOKIES_ENABLED_KEY, baseCookies));
        quickPanelVisible.set(loadBoolean(QUICK_PANEL_KEY, false));
        quickPanelWidth = loadInt(QUICK_PANEL_WIDTH_KEY, 320, 240, 640);
        workspaceSplitHorizontal.set(loadBoolean(WORKSPACE_SPLIT_HORIZONTAL_KEY, false));
        sidebarVisible.set(loadBoolean(SIDEBAR_VISIBLE_KEY, true));
    }

    public ThemeDefinition theme() {
        return ThemeManager.get().active();
    }

    public boolean isDarkTheme() {
        return theme().base().dark();
    }

    public void setTheme(String themeId) {
        ThemeManager manager = ThemeManager.get();
        ThemeDefinition next = manager.catalog().resolve(themeId, manager.active().base());
        ThemePreference.save(next);
        manager.activate(next);
    }

    public void toggleTheme() {
        ThemeManager manager = ThemeManager.get();
        setTheme(manager.catalog().fallback(manager.active().base().opposite()).id());
    }

    public String iconPackId() {
        return ThemeManager.get().iconPackOverride();
    }

    public void setIconPack(String iconPackId) {
        String normalized = iconPackId == null ? "" : iconPackId.trim();
        ThemePreference.saveIconPack(normalized);
        ThemeManager.get().setIconPackOverride(normalized);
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

    public boolean isSslVerification() {
        return sslVerification.get();
    }

    public ReadOnlyBooleanProperty sslVerificationProperty() {
        return sslVerification.getReadOnlyProperty();
    }

    public void setSslVerification(boolean verify) {
        sslVerification.set(verify);
        saveValue(SSL_VERIFICATION_KEY, String.valueOf(verify));
    }

    public boolean isCookiesEnabled() {
        return cookiesEnabled.get();
    }

    public ReadOnlyBooleanProperty cookiesEnabledProperty() {
        return cookiesEnabled.getReadOnlyProperty();
    }

    public void setCookiesEnabled(boolean enabled) {
        cookiesEnabled.set(enabled);
        saveValue(COOKIES_ENABLED_KEY, String.valueOf(enabled));
    }

    public boolean isQuickPanelVisible() {
        return quickPanelVisible.get();
    }

    public ReadOnlyBooleanProperty quickPanelVisibleProperty() {
        return quickPanelVisible;
    }

    public void setQuickPanelVisible(boolean visible) {
        quickPanelVisible.set(visible);
        saveValue(QUICK_PANEL_KEY, String.valueOf(visible));
    }

    public int quickPanelWidth() {
        return quickPanelWidth;
    }

    public void setQuickPanelWidth(double width) {
        quickPanelWidth = (int) Math.max(240, Math.min(640, Math.round(width)));
        saveValue(QUICK_PANEL_WIDTH_KEY, String.valueOf(quickPanelWidth));
    }

    public boolean isWorkspaceSplitHorizontal() {
        return workspaceSplitHorizontal.get();
    }

    public BooleanProperty workspaceSplitHorizontalProperty() {
        return workspaceSplitHorizontal;
    }

    public void setWorkspaceSplitHorizontal(boolean horizontal) {
        workspaceSplitHorizontal.set(horizontal);
        saveValue(WORKSPACE_SPLIT_HORIZONTAL_KEY, String.valueOf(horizontal));
    }

    public boolean isSidebarVisible() {
        return sidebarVisible.get();
    }

    public BooleanProperty sidebarVisibleProperty() {
        return sidebarVisible;
    }

    public void setSidebarVisible(boolean visible) {
        sidebarVisible.set(visible);
        saveValue(SIDEBAR_VISIBLE_KEY, String.valueOf(visible));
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
        return new Values(theme().id(), connectTimeoutMillis, socketTimeoutMillis,
                maxRecentProjects.get(), historyLimit, defaultProjectLocation,
                sslVerification.get(), cookiesEnabled.get(), iconPackId());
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
        setSslVerification(values.sslVerification());
        setCookiesEnabled(values.cookiesEnabled());
        setIconPack(values.iconPackId());
        setTheme(values.themeId());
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

    private static boolean loadBoolean(String key, boolean fallback) {
        try {
            Object raw = DataStorageUtil.load(key);
            if (raw == null) {
                return fallback;
            }
            return parseBoolean(String.valueOf(raw).replace("\"", ""), fallback);
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static boolean parseBoolean(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String text = raw.trim();
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        return fallback;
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
