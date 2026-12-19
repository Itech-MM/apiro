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
        int graceDays) {

    public VerifiedToken {
        licenseId = licenseId == null ? "" : licenseId;
        customerId = customerId == null ? "" : customerId;
        product = product == null ? "" : product;
        tier = tier == null ? "" : tier;
        features = features == null ? Set.of() : Set.copyOf(features);
        fingerprint = fingerprint == null ? "" : fingerprint;
        graceDays = Math.max(0, graceDays);
    }

    public boolean hasFeature(Feature feature) {
        return feature != null && features.contains(feature.claimValue());
    }
}
