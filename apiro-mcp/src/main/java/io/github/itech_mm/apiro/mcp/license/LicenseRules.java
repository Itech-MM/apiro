package io.github.itech_mm.apiro.mcp.license;

public record LicenseRules(
        boolean requireIdentity,
        boolean requireValidFrom,
        FingerprintMode fingerprint,
        boolean allowAnyFingerprint) {

    public static final String ANY_FINGERPRINT = "ANY";
    public static final String ALLOW_ANY_FINGERPRINT_ENV = "APIRO_LICENSE_ALLOW_ANY_FINGERPRINT";

    public enum FingerprintMode {
        NOT_CHECKED,
        WHEN_PRESENT,
        REQUIRED
    }

    public LicenseRules {
        fingerprint = fingerprint == null ? FingerprintMode.NOT_CHECKED : fingerprint;
    }

    public static LicenseRules strict(boolean allowAnyFingerprint) {
        return new LicenseRules(true, true, FingerprintMode.REQUIRED, allowAnyFingerprint);
    }

    public static LicenseRules relaxed(boolean checkFingerprintWhenPresent) {
        return new LicenseRules(
                false,
                false,
                checkFingerprintWhenPresent ? FingerprintMode.WHEN_PRESENT : FingerprintMode.NOT_CHECKED,
                false);
    }
}
