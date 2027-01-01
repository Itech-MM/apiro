package io.github.itech_mm.apiro.mcp.license;

import java.time.Instant;
import java.util.Set;

public record VerifiedToken(
        String licenseId,
        String customerId,
        String product,
        String tier,
        Set<String> features,
        Integer maxClients,
        String fingerprint,
        Instant validFrom,
        Instant validUntil,
        int graceDays,
        LicenseLimits limits,
        int schemaVersion) {

    public VerifiedToken {
        licenseId = licenseId == null ? "" : licenseId;
        customerId = customerId == null ? "" : customerId;
        product = product == null ? "" : product;
        tier = tier == null ? "" : tier;
        features = features == null ? Set.of() : Set.copyOf(features);
        fingerprint = fingerprint == null ? "" : fingerprint;
        graceDays = Math.max(0, graceDays);
        limits = limits == null ? LicenseLimits.legacyDefaults().withMaxClients(maxClients)
                : (limits.maxClients() == null && maxClients != null ? limits.withMaxClients(maxClients) : limits);
        schemaVersion = Math.max(1, schemaVersion);
    }

    public VerifiedToken(
            String licenseId,
            String customerId,
            String product,
            String tier,
            Set<String> features,
            Integer maxClients,
            String fingerprint,
            Instant validFrom,
            Instant validUntil,
            int graceDays) {
        this(licenseId, customerId, product, tier, features, maxClients, fingerprint,
                validFrom, validUntil, graceDays, LicenseLimits.legacyDefaults().withMaxClients(maxClients), 1);
    }

    public VerifiedToken(
            String licenseId,
            String customerId,
            String product,
            String tier,
            Set<String> features,
            Integer maxClients,
            String fingerprint,
            Instant validFrom,
            Instant validUntil,
            int graceDays,
            LicenseLimits limits) {
        this(licenseId, customerId, product, tier, features, maxClients, fingerprint,
                validFrom, validUntil, graceDays, limits, 1);
    }

    public boolean hasFeature(Feature feature) {
        if (feature == null) {
            return false;
        }
        if (features.contains(feature.claimValue())) {
            return true;
        }
        if (schemaVersion < 2 && features.contains(Feature.MCP_SERVER.claimValue())) {
            return switch (feature) {
                case MCP_MOCK, MCP_EXECUTE, MCP_UNSAFE -> true;
                case MCP_AUTO_APPLY -> features.contains(Feature.MCP_PROPOSALS.claimValue());
                default -> false;
            };
        }
        return false;
    }
}
