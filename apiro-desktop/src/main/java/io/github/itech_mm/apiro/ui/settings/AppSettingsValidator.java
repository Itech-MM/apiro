package io.github.itech_mm.apiro.ui.settings;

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
    private static final Pattern WHOLE = Pattern.compile("-?\\d+");
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

    private AppSettingsValidator() {
    }

    public record Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                         int maxRecentProjects, int historyLimit, String defaultProjectLocation,
                         boolean sslVerification, boolean cookiesEnabled, String iconPackId) {
        public Values {
            themeId = themeId == null || themeId.isBlank() ? ThemeCatalog.LIGHT_ID : themeId.trim();
            defaultProjectLocation = defaultProjectLocation == null ? "" : defaultProjectLocation.trim();
            iconPackId = iconPackId == null ? "" : iconPackId.trim();
        }

        public Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                      int maxRecentProjects, int historyLimit, String defaultProjectLocation) {
            this(themeId, connectTimeoutMillis, socketTimeoutMillis, maxRecentProjects, historyLimit,
                    defaultProjectLocation, DEFAULT_SSL_VERIFICATION, DEFAULT_COOKIES_ENABLED, "");
        }

        public Values(String themeId, int connectTimeoutMillis, int socketTimeoutMillis,
                      int maxRecentProjects, int historyLimit, String defaultProjectLocation,
                      boolean sslVerification, boolean cookiesEnabled) {
            this(themeId, connectTimeoutMillis, socketTimeoutMillis, maxRecentProjects, historyLimit,
                    defaultProjectLocation, sslVerification, cookiesEnabled, "");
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
