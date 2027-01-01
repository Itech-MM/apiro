package io.github.itech_mm.apiro.mcp.license;

public record LicenseLimits(
        Integer maxOutputBytes,
        Integer maxDailyOutputBytes,
        Integer maxSendsPerSession,
        Integer maxSendsPerDay,
        Integer maxRatePerMinute,
        Integer maxToolCallsPerMinute,
        Integer maxConcurrentRuns,
        Integer maxTimeoutSeconds,
        Integer maxProjects,
        Integer maxProposalsPerDay,
        Integer maxClients,
        Boolean allowCustomLimits,
        Boolean allowAutoApply,
        Boolean allowLiveUnsafe,
        Boolean forceSuppressBodies) {

    public static final LicenseLimits LEGACY_DEFAULTS = new LicenseLimits(
            null, null, null, null, null, null, null, null, null, null, null,
            Boolean.TRUE, Boolean.TRUE, Boolean.TRUE, Boolean.FALSE);

    public LicenseLimits {
        maxOutputBytes = normalizeCap(maxOutputBytes);
        maxDailyOutputBytes = normalizeCap(maxDailyOutputBytes);
        maxSendsPerSession = normalizeCap(maxSendsPerSession);
        maxSendsPerDay = normalizeCap(maxSendsPerDay);
        maxRatePerMinute = normalizeCap(maxRatePerMinute);
        maxToolCallsPerMinute = normalizeCap(maxToolCallsPerMinute);
        maxConcurrentRuns = normalizeCap(maxConcurrentRuns);
        maxTimeoutSeconds = normalizeCap(maxTimeoutSeconds);
        maxProjects = normalizeCap(maxProjects);
        maxProposalsPerDay = normalizeCap(maxProposalsPerDay);
        maxClients = normalizeCap(maxClients);
    }

    public static LicenseLimits legacyDefaults() {
        return LEGACY_DEFAULTS;
    }

    public static int clamp(int value, Integer cap) {
        if (cap == null || cap <= 0) {
            return value;
        }
        return Math.min(value, cap);
    }

    public static long clampMillis(long valueMillis, Integer capSeconds) {
        if (capSeconds == null || capSeconds <= 0) {
            return valueMillis;
        }
        return Math.min(valueMillis, capSeconds * 1000L);
    }

    public boolean allowsCustomLimits() {
        return !Boolean.FALSE.equals(allowCustomLimits);
    }

    public boolean allowsAutoApply() {
        return !Boolean.FALSE.equals(allowAutoApply);
    }

    public boolean allowsLiveUnsafe() {
        return !Boolean.FALSE.equals(allowLiveUnsafe);
    }

    public boolean forcesSuppressBodies() {
        return Boolean.TRUE.equals(forceSuppressBodies);
    }

    public boolean hasAnyCap() {
        return maxOutputBytes != null
                || maxDailyOutputBytes != null
                || maxSendsPerSession != null
                || maxSendsPerDay != null
                || maxRatePerMinute != null
                || maxToolCallsPerMinute != null
                || maxConcurrentRuns != null
                || maxTimeoutSeconds != null
                || maxProjects != null
                || maxProposalsPerDay != null
                || maxClients != null
                || !allowsCustomLimits()
                || !allowsAutoApply()
                || !allowsLiveUnsafe()
                || forcesSuppressBodies();
    }

    public LicenseLimits withMaxClients(Integer clients) {
        return new LicenseLimits(
                maxOutputBytes,
                maxDailyOutputBytes,
                maxSendsPerSession,
                maxSendsPerDay,
                maxRatePerMinute,
                maxToolCallsPerMinute,
                maxConcurrentRuns,
                maxTimeoutSeconds,
                maxProjects,
                maxProposalsPerDay,
                clients,
                allowCustomLimits,
                allowAutoApply,
                allowLiveUnsafe,
                forceSuppressBodies);
    }

    private static Integer normalizeCap(Integer value) {
        return value == null || value < 0 ? null : value;
    }
}
