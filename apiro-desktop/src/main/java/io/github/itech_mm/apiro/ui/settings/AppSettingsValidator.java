package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.service.settings.GridUnit;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.regex.Pattern;

public final class AppSettingsValidator {
    public static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 10000;
    public static final int DEFAULT_SOCKET_TIMEOUT_MILLIS = 30000;
    public static final int DEFAULT_MAX_RECENT_PROJECTS = 10;
    public static final int MAX_RECENT_PROJECTS = 100;
    public static final int DEFAULT_HISTORY_LIMIT = 200;
    public static final int MAX_HISTORY_LIMIT = 10000;
    public static final boolean DEFAULT_SSL_VERIFICATION = true;
    public static final boolean DEFAULT_COOKIES_ENABLED = true;
    public static final GridUnit DEFAULT_DIAGRAM_GRID_UNIT = GridUnit.PX;
    public static final double DEFAULT_DIAGRAM_GRID_SIZE = GridUnit.PX.defaultSpacing();
    public static final int DEFAULT_DIAGRAM_GRID_DPI = GridUnit.DEFAULT_DPI;
    public static final int DEFAULT_DIAGRAM_GRID_MAJOR_EVERY = GridUnit.DEFAULT_MAJOR_EVERY;
    private static final Pattern WHOLE = Pattern.compile("-?\\d+");
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

    private AppSettingsValidator() {
    }

    public record Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                         int maxRecentProjects, int historyLimit, String defaultProjectLocation,
                         boolean sslVerification, boolean cookiesEnabled, String iconPackId,
                         GridUnit diagramGridUnit, double diagramGridSize, int diagramGridDpi,
                         int diagramGridMajorEvery) {
        public Values {
            themeId = themeId == null || themeId.isBlank() ? ThemeCatalog.LIGHT_ID : themeId.trim();
            defaultProjectLocation = defaultProjectLocation == null ? "" : defaultProjectLocation.trim();
            iconPackId = iconPackId == null ? "" : iconPackId.trim();
            diagramGridUnit = diagramGridUnit == null ? DEFAULT_DIAGRAM_GRID_UNIT : diagramGridUnit;
            diagramGridDpi = Math.max(GridUnit.MIN_DPI, Math.min(GridUnit.MAX_DPI, diagramGridDpi));
            diagramGridSize = Double.isFinite(diagramGridSize) && diagramGridSize > 0
                    ? diagramGridSize
                    : diagramGridUnit.defaultSpacing();
            diagramGridMajorEvery = Math.max(GridUnit.MIN_MAJOR_EVERY,
                    Math.min(GridUnit.MAX_MAJOR_EVERY, diagramGridMajorEvery));
        }

        public Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                      int maxRecentProjects, int historyLimit, String defaultProjectLocation) {
            this(themeId, connectTimeoutMillis, socketTimeoutMillis, maxRecentProjects, historyLimit,
                    defaultProjectLocation, DEFAULT_SSL_VERIFICATION, DEFAULT_COOKIES_ENABLED, "",
                    DEFAULT_DIAGRAM_GRID_UNIT, DEFAULT_DIAGRAM_GRID_SIZE, DEFAULT_DIAGRAM_GRID_DPI,
                    DEFAULT_DIAGRAM_GRID_MAJOR_EVERY);
        }

        public Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                      int maxRecentProjects, int historyLimit, String defaultProjectLocation,
                      boolean sslVerification, boolean cookiesEnabled) {
            this(themeId, connectTimeoutMillis, socketTimeoutMillis, maxRecentProjects, historyLimit,
                    defaultProjectLocation, sslVerification, cookiesEnabled, "",
                    DEFAULT_DIAGRAM_GRID_UNIT, DEFAULT_DIAGRAM_GRID_SIZE, DEFAULT_DIAGRAM_GRID_DPI,
                    DEFAULT_DIAGRAM_GRID_MAJOR_EVERY);
        }

        public Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                      int maxRecentProjects, int historyLimit, String defaultProjectLocation,
                      boolean sslVerification, boolean cookiesEnabled, String iconPackId) {
            this(themeId, connectTimeoutMillis, socketTimeoutMillis, maxRecentProjects, historyLimit,
                    defaultProjectLocation, sslVerification, cookiesEnabled, iconPackId,
                    DEFAULT_DIAGRAM_GRID_UNIT, DEFAULT_DIAGRAM_GRID_SIZE, DEFAULT_DIAGRAM_GRID_DPI,
                    DEFAULT_DIAGRAM_GRID_MAJOR_EVERY);
        }
    }

    public record Result(Values values, String problem) {
        public boolean valid() {
            return problem.isEmpty();
        }
    }

    public static String validateTimeout(String label, String text) {
        String trimmed = trim(text);
        if (trimmed.isEmpty()) {
            return label + " is required.";
        }
        if (!WHOLE.matcher(trimmed).matches()) {
            return label + " must be a whole number.";
        }
        BigInteger number = new BigInteger(trimmed);
        if (number.signum() < 0) {
            return label + " must not be negative.";
        }
        return number.compareTo(INT_MAX) > 0 ? label + " is too large." : "";
    }

    public static String validateRange(String label, String text, int min, int max) {
        String trimmed = trim(text);
        if (trimmed.isEmpty()) {
            return label + " is required.";
        }
        if (!WHOLE.matcher(trimmed).matches()) {
            return label + " must be a whole number.";
        }
        BigInteger number = new BigInteger(trimmed);
        if (number.compareTo(BigInteger.valueOf(min)) < 0 || number.compareTo(BigInteger.valueOf(max)) > 0) {
            return label + " must be between " + min + " and " + max + ".";
        }
        return "";
    }

    public static String validateLocation(String text) {
        String trimmed = trim(text);
        if (trimmed.isEmpty()) {
            return "";
        }
        try {
            Path path = Path.of(trimmed);
            return Files.isDirectory(path) ? "" : "Default project location must be an existing folder.";
        } catch (InvalidPathException error) {
            return "Default project location is not a valid path.";
        }
    }

    public static Result validateAll(String themeId, String connectTimeout, String socketTimeout,
                                     String maxRecentProjects, String historyLimit, String defaultProjectLocation) {
        return validateAll(themeId, connectTimeout, socketTimeout, maxRecentProjects, historyLimit,
                defaultProjectLocation, DEFAULT_SSL_VERIFICATION, DEFAULT_COOKIES_ENABLED, "");
    }

    public static Result validateAll(String themeId, String connectTimeout, String socketTimeout,
                                     String maxRecentProjects, String historyLimit, String defaultProjectLocation,
                                     boolean sslVerification, boolean cookiesEnabled) {
        return validateAll(themeId, connectTimeout, socketTimeout, maxRecentProjects, historyLimit,
                defaultProjectLocation, sslVerification, cookiesEnabled, "");
    }

    public static Result validateAll(String themeId, String connectTimeout, String socketTimeout,
                                     String maxRecentProjects, String historyLimit, String defaultProjectLocation,
                                     boolean sslVerification, boolean cookiesEnabled, String iconPackId) {
        String connectProblem = validateTimeout("Default connect timeout", connectTimeout);
        if (!connectProblem.isEmpty()) {
            return new Result(null, connectProblem);
        }
        String socketProblem = validateTimeout("Default socket timeout", socketTimeout);
        if (!socketProblem.isEmpty()) {
            return new Result(null, socketProblem);
        }
        String recentProblem = validateRange("Maximum recent projects", maxRecentProjects, 1, MAX_RECENT_PROJECTS);
        if (!recentProblem.isEmpty()) {
            return new Result(null, recentProblem);
        }
        String historyProblem = validateRange("History size", historyLimit, 1, MAX_HISTORY_LIMIT);
        if (!historyProblem.isEmpty()) {
            return new Result(null, historyProblem);
        }
        String locationProblem = validateLocation(defaultProjectLocation);
        if (!locationProblem.isEmpty()) {
            return new Result(null, locationProblem);
        }
        return new Result(new Values(
                themeId,
                Integer.parseInt(trim(connectTimeout)),
                Integer.parseInt(trim(socketTimeout)),
                Integer.parseInt(trim(maxRecentProjects)),
                Integer.parseInt(trim(historyLimit)),
                trim(defaultProjectLocation),
                sslVerification,
                cookiesEnabled,
                iconPackId), "");
    }

    public static String validateGridSpacing(GridUnit unit, String spacingText, String dpiText) {
        GridUnit safeUnit = unit == null ? DEFAULT_DIAGRAM_GRID_UNIT : unit;
        String trimmed = trim(spacingText);
        if (trimmed.isEmpty()) {
            return "Grid spacing is required.";
        }
        double spacing;
        try {
            spacing = Double.parseDouble(trimmed);
        } catch (NumberFormatException error) {
            return "Grid spacing must be a valid number.";
        }
        if (!Double.isFinite(spacing) || spacing <= 0) {
            return "Grid spacing must be greater than 0.";
        }
        String dpiProblem = validateRange("Reference DPI", dpiText, GridUnit.MIN_DPI, GridUnit.MAX_DPI);
        if (!dpiProblem.isEmpty()) {
            return dpiProblem;
        }
        int dpi = Integer.parseInt(trim(dpiText));
        double px = safeUnit.toPixels(spacing, dpi);
        if (px < GridUnit.MIN_WORLD_PIXELS) {
            return "Grid spacing resolves to less than " + (int) GridUnit.MIN_WORLD_PIXELS
                    + " px — increase spacing or choose a larger unit.";
        }
        if (px > GridUnit.MAX_WORLD_PIXELS) {
            return "Grid spacing resolves to more than " + (int) GridUnit.MAX_WORLD_PIXELS
                    + " px — decrease spacing.";
        }
        return "";
    }

    public static Result validateAll(String themeId, String connectTimeout, String socketTimeout,
                                     String maxRecentProjects, String historyLimit, String defaultProjectLocation,
                                     boolean sslVerification, boolean cookiesEnabled, String iconPackId,
                                     GridUnit diagramGridUnit, String diagramGridSize, String diagramGridDpi,
                                     String diagramGridMajorEvery) {
        Result base = validateAll(themeId, connectTimeout, socketTimeout, maxRecentProjects, historyLimit,
                defaultProjectLocation, sslVerification, cookiesEnabled, iconPackId);
        if (!base.valid()) {
            return base;
        }
        GridUnit unit = diagramGridUnit == null ? DEFAULT_DIAGRAM_GRID_UNIT : diagramGridUnit;
        String gridProblem = validateGridSpacing(unit, diagramGridSize, diagramGridDpi);
        if (!gridProblem.isEmpty()) {
            return new Result(null, gridProblem);
        }
        String majorProblem = validateRange("Major grid interval", diagramGridMajorEvery,
                GridUnit.MIN_MAJOR_EVERY, GridUnit.MAX_MAJOR_EVERY);
        if (!majorProblem.isEmpty()) {
            return new Result(null, majorProblem);
        }
        Values v = base.values();
        return new Result(new Values(
                v.themeId(), v.connectTimeoutMillis(), v.socketTimeoutMillis(),
                v.maxRecentProjects(), v.historyLimit(), v.defaultProjectLocation(),
                v.sslVerification(), v.cookiesEnabled(), v.iconPackId(),
                unit, Double.parseDouble(trim(diagramGridSize)),
                Integer.parseInt(trim(diagramGridDpi)),
                Integer.parseInt(trim(diagramGridMajorEvery))), "");
    }

    public static double parseBoundedDouble(String raw, double fallback, double min, double max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            return Double.isFinite(value) && value >= min && value <= max ? value : fallback;
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    public static int parseBoundedInt(String raw, int fallback, int min, int max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value >= min && value <= max ? value : fallback;
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private static String trim(String text) {
        return text == null ? "" : text.trim();
    }
}
