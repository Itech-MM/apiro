package io.github.itech_mm.apiro.mcp.policy;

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

    public static EnvironmentAccess fromModel(io.github.itech_mm.apiro.model.EnvironmentAccess access) {
        if (access == null) {
            return null;
        }
        return switch (access) {
            case NONE -> NONE;
            case READ -> READ;
            case EXECUTE -> EXECUTE;
        };
    }
}
