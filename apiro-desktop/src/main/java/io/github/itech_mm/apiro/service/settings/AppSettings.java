package io.github.itech_mm.apiro.service.settings;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.core.annotations.properties.Property;
import io.github.itech_framework.core.utils.DataStorageUtil;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;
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
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.DoubleProperty;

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
    private static final String DIAGRAM_GRID_UNIT_KEY = "apiro.settings.diagramGridUnit";
    private static final String DIAGRAM_GRID_SIZE_KEY = "apiro.settings.diagramGridSize";
    private static final String DIAGRAM_GRID_DPI_KEY = "apiro.settings.diagramGridDpi";
    private static final String DIAGRAM_GRID_MAJOR_EVERY_KEY = "apiro.settings.diagramGridMajorEvery";
    private static final String LOG_LEVEL_KEY = "apiro.settings.logLevel";
    private static final String CHECK_UPDATES_KEY = "apiro.settings.checkUpdatesOnStartup";
    private static final String LAST_UPDATE_CHECK_KEY = "apiro.settings.lastUpdateCheckEpochMs";
    private static final String SKIPPED_UPDATE_VERSION_KEY = "apiro.settings.skippedUpdateVersion";
    private static final String ONBOARDING_COMPLETED_KEY = "apiro.settings.onboardingCompleted";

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
    private int quickPanelWidth = 360;
    private final BooleanProperty workspaceSplitHorizontal = new SimpleBooleanProperty(false);
    private final BooleanProperty sidebarVisible = new SimpleBooleanProperty(true);
    private final ObjectProperty<GridUnit> diagramGridUnit =
            new SimpleObjectProperty<>(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT);
    private final DoubleProperty diagramGridSize =
            new SimpleDoubleProperty(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_SIZE);
    private final IntegerProperty diagramGridDpi =
            new SimpleIntegerProperty(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_DPI);
    private final IntegerProperty diagramGridMajorEvery =
            new SimpleIntegerProperty(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_MAJOR_EVERY);
    private String logLevel = "INFO";
    private boolean checkUpdatesOnStartup = true;
    private long lastUpdateCheckEpochMs = 0L;
    private String skippedUpdateVersion = "";
    private boolean onboardingCompleted = false;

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
        quickPanelWidth = loadInt(QUICK_PANEL_WIDTH_KEY, 360, 320, 640);
        workspaceSplitHorizontal.set(loadBoolean(WORKSPACE_SPLIT_HORIZONTAL_KEY, false));
        sidebarVisible.set(loadBoolean(SIDEBAR_VISIBLE_KEY, true));
        GridUnit loadedUnit = GridUnit.fromKey(loadString(DIAGRAM_GRID_UNIT_KEY,
                AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT.key()));
        int loadedDpi = loadInt(DIAGRAM_GRID_DPI_KEY, AppSettingsValidator.DEFAULT_DIAGRAM_GRID_DPI,
                GridUnit.MIN_DPI, GridUnit.MAX_DPI);
        double loadedSize = loadDouble(DIAGRAM_GRID_SIZE_KEY, loadedUnit.defaultSpacing(), 0.01, 10000.0);
        if (loadedUnit.toPixels(loadedSize, loadedDpi) < GridUnit.MIN_WORLD_PIXELS
                || loadedUnit.toPixels(loadedSize, loadedDpi) > GridUnit.MAX_WORLD_PIXELS) {
            loadedSize = loadedUnit.defaultSpacing();
        }
        int loadedMajor = loadInt(DIAGRAM_GRID_MAJOR_EVERY_KEY,
                AppSettingsValidator.DEFAULT_DIAGRAM_GRID_MAJOR_EVERY,
                GridUnit.MIN_MAJOR_EVERY, GridUnit.MAX_MAJOR_EVERY);
        diagramGridUnit.set(loadedUnit);
        diagramGridDpi.set(loadedDpi);
        diagramGridSize.set(loadedSize);
        diagramGridMajorEvery.set(loadedMajor);
        logLevel = LoggingBootstrap.normalizeLevel(loadString(LOG_LEVEL_KEY, "INFO"));
        LoggingBootstrap.applyLevel(logLevel);
        checkUpdatesOnStartup = loadBoolean(CHECK_UPDATES_KEY, true);
        lastUpdateCheckEpochMs = loadLong(LAST_UPDATE_CHECK_KEY, 0L);
        skippedUpdateVersion = loadString(SKIPPED_UPDATE_VERSION_KEY, "");
        onboardingCompleted = loadBoolean(ONBOARDING_COMPLETED_KEY, false);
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
        quickPanelWidth = (int) Math.max(320, Math.min(640, Math.round(width)));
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

    public GridUnit diagramGridUnit() {
        GridUnit unit = diagramGridUnit.get();
        return unit == null ? AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT : unit;
    }

    public ObjectProperty<GridUnit> diagramGridUnitProperty() {
        return diagramGridUnit;
    }

    public double diagramGridSize() {
        return diagramGridSize.get();
    }

    public DoubleProperty diagramGridSizeProperty() {
        return diagramGridSize;
    }

    public int diagramGridDpi() {
        return diagramGridDpi.get();
    }

    public IntegerProperty diagramGridDpiProperty() {
        return diagramGridDpi;
    }

    public int diagramGridMajorEvery() {
        return diagramGridMajorEvery.get();
    }

    public IntegerProperty diagramGridMajorEveryProperty() {
        return diagramGridMajorEvery;
    }

    public double diagramGridPixels() {
        return Math.max(GridUnit.MIN_WORLD_PIXELS,
                diagramGridUnit().toPixels(diagramGridSize(), diagramGridDpi()));
    }

    public void setDiagramGrid(GridUnit unit, double spacing, int dpi, int majorEvery) {
        GridUnit safeUnit = unit == null ? AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT : unit;
        int safeDpi = Math.max(GridUnit.MIN_DPI, Math.min(GridUnit.MAX_DPI, dpi));
        double safeSpacing = Double.isFinite(spacing) && spacing > 0 ? spacing : safeUnit.defaultSpacing();
        double px = safeUnit.toPixels(safeSpacing, safeDpi);
        if (px < GridUnit.MIN_WORLD_PIXELS || px > GridUnit.MAX_WORLD_PIXELS) {
            safeSpacing = safeUnit.defaultSpacing();
        }
        int safeMajor = Math.max(GridUnit.MIN_MAJOR_EVERY, Math.min(GridUnit.MAX_MAJOR_EVERY, majorEvery));
        diagramGridUnit.set(safeUnit);
        diagramGridDpi.set(safeDpi);
        diagramGridSize.set(safeSpacing);
        diagramGridMajorEvery.set(safeMajor);
        saveValue(DIAGRAM_GRID_UNIT_KEY, safeUnit.key());
        saveValue(DIAGRAM_GRID_SIZE_KEY, GridUnit.formatNumber(safeSpacing));
        saveValue(DIAGRAM_GRID_DPI_KEY, String.valueOf(safeDpi));
        saveValue(DIAGRAM_GRID_MAJOR_EVERY_KEY, String.valueOf(safeMajor));
    }

    public String logLevel() {
        return logLevel;
    }

    public void setLogLevel(String level) {
        String normalized = LoggingBootstrap.normalizeLevel(level);
        logLevel = normalized;
        saveValue(LOG_LEVEL_KEY, normalized);
        LoggingBootstrap.applyLevel(normalized);
    }

    public boolean isCheckUpdatesOnStartup() {
        return checkUpdatesOnStartup;
    }

    public void setCheckUpdatesOnStartup(boolean enabled) {
        checkUpdatesOnStartup = enabled;
        saveValue(CHECK_UPDATES_KEY, String.valueOf(enabled));
    }

    public long lastUpdateCheckEpochMs() {
        return lastUpdateCheckEpochMs;
    }

    public void setLastUpdateCheckEpochMs(long epochMs) {
        lastUpdateCheckEpochMs = Math.max(0L, epochMs);
        saveValue(LAST_UPDATE_CHECK_KEY, String.valueOf(lastUpdateCheckEpochMs));
    }

    public String skippedUpdateVersion() {
        return skippedUpdateVersion;
    }

    public void setSkippedUpdateVersion(String version) {
        skippedUpdateVersion = version == null ? "" : version.trim();
        saveValue(SKIPPED_UPDATE_VERSION_KEY, skippedUpdateVersion.isEmpty() ? null : skippedUpdateVersion);
    }

    public boolean isOnboardingCompleted() {
        return onboardingCompleted;
    }

    public void setOnboardingCompleted(boolean completed) {
        onboardingCompleted = completed;
        saveValue(ONBOARDING_COMPLETED_KEY, String.valueOf(completed));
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
                sslVerification.get(), cookiesEnabled.get(), iconPackId(),
                diagramGridUnit(), diagramGridSize(), diagramGridDpi(), diagramGridMajorEvery());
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
        setDiagramGrid(values.diagramGridUnit(), values.diagramGridSize(),
                values.diagramGridDpi(), values.diagramGridMajorEvery());
        setIconPack(values.iconPackId());
        setTheme(values.themeId());
    }

    private static double loadDouble(String key, double fallback, double min, double max) {
        try {
            Object raw = DataStorageUtil.load(key);
            if (raw == null) {
                return fallback;
            }
            String text = String.valueOf(raw).replace("\"", "").trim();
            return AppSettingsValidator.parseBoundedDouble(text, fallback, min, max);
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private static long loadLong(String key, long fallback) {
        try {
            Object raw = DataStorageUtil.load(key);
            if (raw == null) {
                return fallback;
            }
            String text = String.valueOf(raw).replace("", "").trim();
            return text.isEmpty() ? fallback : Long.parseLong(text);
        } catch (RuntimeException error) {
            return fallback;
        }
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
