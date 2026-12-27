package io.github.itech_mm.apiro.model;

import java.util.Locale;

/**
 * MCP access level stored on an Environment in the shared project file.
 */
public enum EnvironmentAccess {
    NONE,
    READ,
    EXECUTE;

    public static EnvironmentAccess strictest(EnvironmentAccess a, EnvironmentAccess b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        if (a == NONE || b == NONE) {
            return NONE;
        }
        if (a == READ || b == READ) {
            return READ;
        }
        return EXECUTE;
    }

    public static EnvironmentAccess parseOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "none", "blocked", "deny" -> NONE;
            case "read", "readonly", "read-only" -> READ;
            case "execute", "exec", "run" -> EXECUTE;
            default -> throw new IllegalArgumentException(
                    "Unknown environment access '" + raw + "'. Use none, read, or execute.");
        };
    }

    public static boolean looksProduction(String environmentName) {
        String normalized = environmentName == null ? "" : environmentName.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("prod")
                || normalized.equals("production")
                || normalized.startsWith("prod-")
                || normalized.endsWith("-prod");
    }

    public static boolean looksLocalOrDev(String environmentName) {
        String normalized = environmentName == null ? "" : environmentName.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("dev")
                || normalized.equals("development")
                || normalized.equals("local")
                || normalized.equals("localhost")
                || normalized.equals("sandbox")
                || normalized.startsWith("dev-")
                || normalized.endsWith("-dev")
                || normalized.startsWith("local-")
                || normalized.endsWith("-local")
                || normalized.startsWith("sandbox-")
                || normalized.endsWith("-sandbox");
    }
}
