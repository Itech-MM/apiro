package io.github.itech_mm.apiro.mcp.license;

import java.time.Instant;
import java.util.Set;

public record EntitlementResult(
        boolean allowed,
        Reason reason,
        String tier,
        Instant expiresAt,
        String message,
        boolean inGracePeriod,
        int graceDaysRemaining,
        Set<String> features,
        LicenseLimits limits,
        String licenseId) {

    public enum Reason {
        OK,
        MISSING,
        INVALID,
        EXPIRED,
        NOT_ENTITLED,
        CLOCK,
        UNREACHABLE
    }

    public EntitlementResult {
        reason = reason == null ? Reason.INVALID : reason;
        tier = tier == null ? "" : tier;
        message = message == null ? "" : message;
        graceDaysRemaining = Math.max(0, graceDaysRemaining);
        features = features == null ? Set.of() : Set.copyOf(features);
        limits = limits == null ? LicenseLimits.legacyDefaults() : limits;
        licenseId = licenseId == null ? "" : licenseId;
    }

    public EntitlementResult(boolean allowed, Reason reason, String tier, Instant expiresAt, String message) {
        this(allowed, reason, tier, expiresAt, message, false, 0, Set.of(), LicenseLimits.legacyDefaults(), "");
    }

    public EntitlementResult(
            boolean allowed,
            Reason reason,
            String tier,
            Instant expiresAt,
            String message,
            boolean inGracePeriod,
            int graceDaysRemaining,
            Set<String> features) {
        this(allowed, reason, tier, expiresAt, message, inGracePeriod, graceDaysRemaining, features,
                LicenseLimits.legacyDefaults(), "");
    }

    public EntitlementResult(
            boolean allowed,
            Reason reason,
            String tier,
            Instant expiresAt,
            String message,
            boolean inGracePeriod,
            int graceDaysRemaining,
            Set<String> features,
            LicenseLimits limits) {
        this(allowed, reason, tier, expiresAt, message, inGracePeriod, graceDaysRemaining, features, limits, "");
    }
}
