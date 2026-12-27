package io.github.itech_mm.apiro.mcp;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

public enum Profile {
    EXPLORE(EnumSet.of(Level.ORIENT, Level.INSPECT, Level.DEBUG)),
    TEST(EnumSet.of(Level.ORIENT, Level.INSPECT, Level.DEBUG, Level.EXECUTE, Level.MOCK)),
    BUILD(EnumSet.of(Level.ORIENT, Level.INSPECT, Level.DEBUG, Level.EXECUTE, Level.MOCK, Level.AUTHOR)),
    FULL(EnumSet.allOf(Level.class));

    private final Set<Level> levels;

    Profile(Set<Level> levels) {
        this.levels = levels;
    }

    public boolean includes(Level level) {
        return levels.contains(level);
    }

    public static Profile parse(String value) {
        if (value == null || value.isBlank()) {
            return EXPLORE;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "explore" -> EXPLORE;
            case "test" -> TEST;
            case "build" -> BUILD;
            case "full" -> FULL;
            default -> throw new IllegalArgumentException(
                    "Unknown profile '" + value + "'. Use one of: explore, test, build, full.");
        };
    }
}
