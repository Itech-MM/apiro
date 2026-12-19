package io.github.itech_mm.apiro.mcp.license;

public record ClaimMapping(
        String licenseId,
        String customerId,
        String product,
        String expectedProduct,
        String tier,
        String features,
        String maxClients,
        String fingerprint,
        String validFrom,
        String validUntil,
        String graceDays) {

    public static final String DEFAULT_PRODUCT = "APIRO";

    public static ClaimMapping prime() {
        return new ClaimMapping(
                "lid",
                "cust",
                "prd",
                DEFAULT_PRODUCT,
                "pkg",
                "features",
                "maxClients",
                "fp",
                "validFrom",
                "validUntil",
                "graceDays");
    }
}
