package io.github.itech_mm.apiro.mcp.license;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Rs256TokenVerifier implements TokenVerifier {

    private static final String REQUIRED_ALG = "RS256";
    private static final List<String> EMBEDDED_PUBLIC_KEYS_PEM = List.of("""
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAjJsu9iA7FFNp7oy7Ohwz
O1mMe+ji6N1FaN1fStgwOUSqD5Kf4nocpMbA7/hJVuFGcGZ/DuDNNXV5diDO0HWo
pPLB0ZzeosKBUKFCcOOdS2HoOyTGMLp5alDgN9zrtld0JPiFfSdyi4ovCkTcEG7Q
1ynQL3E/TG/7AouuLDK2uGR9m+ysa0ACnAkH7gl1YL65w00LEv/FYbbqYCob+QR7
LIfWbijhTONEl4+wY58/B3gSku7bYdocmSq0FV2VaNxoiMQMjf9InDocVbaFaXTd
1PnZfJzjNaxZrYz7WyWz3qyWTS5BprkTnw12Qe4nA/ihM4Ne68+9Ia779bKibUOA
lQIDAQAB
-----END PUBLIC KEY-----
            """);
    public static final Duration DEFAULT_CLOCK_SKEW = Duration.ofMinutes(5);

    private final Map<String, PublicKey> keysById;
    private final List<PublicKey> fallbackKeys;
    private final ClaimMapping claims;
    private final Clock clock;
    private final Duration clockSkew;
    private final LicenseRules rules;
    private final DeviceFingerprintProvider fingerprints;

    public Rs256TokenVerifier(List<PublicKey> publicKeys) {
        this(Map.of(), publicKeys, ClaimMapping.prime(), Clock.systemUTC(), DEFAULT_CLOCK_SKEW, null);
    }

    public Rs256TokenVerifier(
            Map<String, PublicKey> keysById,
            List<PublicKey> fallbackKeys,
            ClaimMapping claims,
            Clock clock,
            Duration clockSkew,
            String deviceFingerprint) {
        this(keysById, fallbackKeys, claims, clock, clockSkew,
                LicenseRules.relaxed(deviceFingerprint != null && !deviceFingerprint.isBlank()),
                fixedFingerprint(deviceFingerprint));
    }

    public Rs256TokenVerifier(
            Map<String, PublicKey> keysById,
            List<PublicKey> fallbackKeys,
            ClaimMapping claims,
            Clock clock,
            Duration clockSkew,
            LicenseRules rules,
            DeviceFingerprintProvider fingerprints) {
        this.keysById = keysById == null ? Map.of() : Map.copyOf(keysById);
        this.fallbackKeys = fallbackKeys == null ? List.of() : List.copyOf(fallbackKeys);
        this.claims = claims == null ? ClaimMapping.prime() : claims;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.clockSkew = clockSkew == null ? DEFAULT_CLOCK_SKEW : clockSkew;
        this.rules = rules == null ? LicenseRules.strict(false) : rules;
        this.fingerprints = fingerprints;
    }

    public static Rs256TokenVerifier withEmbeddedKeys() {
        return withEmbeddedKeys(false, new SystemDeviceFingerprint());
    }

    public static Rs256TokenVerifier withEmbeddedKeys(boolean allowAnyFingerprint, DeviceFingerprintProvider fingerprints) {
        return strict(loadPemPublicKeys(EMBEDDED_PUBLIC_KEYS_PEM), allowAnyFingerprint, fingerprints);
    }

    public static Rs256TokenVerifier strict(
            List<PublicKey> publicKeys, boolean allowAnyFingerprint, DeviceFingerprintProvider fingerprints) {
        return new Rs256TokenVerifier(Map.of(), publicKeys, ClaimMapping.prime(), Clock.systemUTC(),
                DEFAULT_CLOCK_SKEW, LicenseRules.strict(allowAnyFingerprint), fingerprints);
    }

    private static DeviceFingerprintProvider fixedFingerprint(String value) {
        String fixed = value == null || value.isBlank() ? null : value.trim();
        return () -> fixed;
    }

    public static List<PublicKey> loadPemPublicKeys(List<String> pemList) {
        List<PublicKey> keys = new ArrayList<>();
        if (pemList == null) {
            return keys;
        }
        for (String pem : pemList) {
            if (pem != null && !pem.isBlank()) {
                keys.add(parsePublicKeyPem(pem));
            }
        }
        return List.copyOf(keys);
    }

    public static PublicKey parsePublicKeyPem(String pem) {
        String normalized = pem
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] der = Base64.getDecoder().decode(normalized);
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (GeneralSecurityException error) {
            throw new IllegalArgumentException("Invalid RSA public key.", error);
        }
    }

    @Override
    public VerifiedToken verify(String token) throws TokenException {
        if (token == null || token.isBlank()) {
            throw new TokenException(EntitlementResult.Reason.MISSING, "No license token provided.");
        }
        String[] parts = token.trim().split("\\.", -1);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "License token format is invalid.");
        }

        JsonObject header = decodeJson(parts[0], "License token header is invalid.");
        String alg = optionalString(header, "alg");
        if (!REQUIRED_ALG.equals(alg)) {
            throw new TokenException(EntitlementResult.Reason.INVALID,
                    "Unsupported license signing algorithm; RS256 is required.");
        }

        String kid = optionalString(header, "kid");
        List<PublicKey> candidates = selectKeys(kid);
        if (candidates.isEmpty()) {
            throw new TokenException(EntitlementResult.Reason.INVALID,
                    "No trusted license signing key matched this token.");
        }

        byte[] signingInput = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII);
        byte[] signatureBytes;
        try {
            signatureBytes = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException error) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "License token signature is malformed.");
        }

        if (!verifyWithAny(signingInput, signatureBytes, candidates)) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "License token signature verification failed.");
        }

        JsonObject payload = decodeJson(parts[1], "License token payload is invalid.");
        VerifiedToken verified = parsePayload(payload);
        validateClaims(verified);
        return verified;
    }

    private List<PublicKey> selectKeys(String kid) {
        if (kid != null && !kid.isBlank() && !keysById.isEmpty()) {
            PublicKey keyed = keysById.get(kid);
            return keyed == null ? List.of() : List.of(keyed);
        }
        if (!fallbackKeys.isEmpty()) {
            return fallbackKeys;
        }
        return List.copyOf(keysById.values());
    }

    private static boolean verifyWithAny(byte[] signingInput, byte[] signatureBytes, List<PublicKey> keys) {
        for (PublicKey key : keys) {
            try {
                Signature verifier = Signature.getInstance("SHA256withRSA");
                verifier.initVerify(key);
                verifier.update(signingInput);
                if (verifier.verify(signatureBytes)) {
                    return true;
                }
            } catch (GeneralSecurityException ignored) {
            }
        }
        return false;
    }

    private VerifiedToken parsePayload(JsonObject payload) throws TokenException {
        String licenseId = identityString(payload, claims.licenseId());
        String customerId = identityString(payload, claims.customerId());
        String product = optionalString(payload, claims.product());
        String tier = identityString(payload, claims.tier());
        String fingerprint = rules.fingerprint() == LicenseRules.FingerprintMode.REQUIRED
                ? requiredString(payload, claims.fingerprint())
                : optionalString(payload, claims.fingerprint());
        Integer maxClients = optionalInt(payload, claims.maxClients());
        Set<String> features = parseFeatures(payload, claims.features());
        Instant validFrom = rules.requireValidFrom()
                ? requiredInstant(payload, claims.validFrom(), "License token is missing " + claims.validFrom() + ".")
                : optionalInstant(payload, claims.validFrom());
        Instant validUntil = requiredInstant(payload, claims.validUntil(), "License token is missing validUntil.");
        Integer graceObj = optionalInt(payload, claims.graceDays());
        int graceDays = graceObj == null ? 0 : Math.max(0, graceObj);
        return new VerifiedToken(
                licenseId, customerId, product, tier, features, maxClients,
                fingerprint, validFrom, validUntil, graceDays);
    }

    private void validateClaims(VerifiedToken token) throws TokenException {
        String expected = claims.expectedProduct();
        if (expected != null && !expected.isBlank() && !token.product().isBlank()
                && !expected.equals(token.product())) {
            throw new TokenException(EntitlementResult.Reason.INVALID,
                    "License token is not valid for this product.");
        }
        if (token.validFrom() != null && !token.validUntil().isAfter(token.validFrom())) {
            throw new TokenException(EntitlementResult.Reason.INVALID,
                    "License validity period is invalid.");
        }
        Instant now = clock.instant();
        if (token.validFrom() != null && now.plus(clockSkew).isBefore(token.validFrom())) {
            throw new TokenException(EntitlementResult.Reason.INVALID,
                    "License token is not active yet.");
        }
        Instant graceEnd = token.validUntil().plus(Duration.ofDays(token.graceDays()));
        if (now.minus(clockSkew).isAfter(graceEnd)) {
            throw new TokenException(EntitlementResult.Reason.EXPIRED,
                    "License expired on " + token.validUntil() + ".");
        }
        validateFingerprint(token);
    }

    private void validateFingerprint(VerifiedToken token) throws TokenException {
        switch (rules.fingerprint()) {
            case NOT_CHECKED -> {
            }
            case WHEN_PRESENT -> {
                String actual = deviceFingerprint();
                if (actual != null && !token.fingerprint().isBlank() && !sameText(token.fingerprint(), actual)) {
                    throw new TokenException(EntitlementResult.Reason.INVALID,
                            "License belongs to a different device.");
                }
            }
            case REQUIRED -> {
                if (LicenseRules.ANY_FINGERPRINT.equals(token.fingerprint())) {
                    if (!rules.allowAnyFingerprint()) {
                        throw new TokenException(EntitlementResult.Reason.INVALID,
                                "License is not bound to this device.");
                    }
                    return;
                }
                String actual = deviceFingerprint();
                if (actual == null || !sameText(token.fingerprint(), actual)) {
                    throw new TokenException(EntitlementResult.Reason.INVALID,
                            "License belongs to a different device.");
                }
            }
        }
    }

    private String deviceFingerprint() {
        if (fingerprints == null) {
            return null;
        }
        String value = fingerprints.current();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean sameText(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private String identityString(JsonObject obj, String key) throws TokenException {
        return rules.requireIdentity() ? requiredString(obj, key) : optionalString(obj, key);
    }

    private static String requiredString(JsonObject obj, String key) throws TokenException {
        String value = optionalString(obj, key);
        if (value.isBlank()) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "License token is missing " + key + ".");
        }
        return value;
    }

    private static JsonObject decodeJson(String base64Url, String errorMessage) throws TokenException {
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(base64Url);
            JsonElement parsed = JsonParser.parseString(new String(decoded, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                throw new TokenException(EntitlementResult.Reason.INVALID, errorMessage);
            }
            return parsed.getAsJsonObject();
        } catch (IllegalArgumentException | JsonParseException error) {
            throw new TokenException(EntitlementResult.Reason.INVALID, errorMessage);
        }
    }

    private static Set<String> parseFeatures(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return Set.of();
        }
        JsonArray array = obj.getAsJsonArray(key);
        Set<String> result = new LinkedHashSet<>();
        for (JsonElement element : array) {
            if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                String value = element.getAsString().trim();
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    private static String optionalString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return "";
        }
        return obj.get(key).getAsString();
    }

    private static Integer optionalInt(JsonObject obj, String key) throws TokenException {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        if (!obj.get(key).isJsonPrimitive() || !obj.get(key).getAsJsonPrimitive().isNumber()) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "Invalid numeric claim '" + key + "'.");
        }
        try {
            return obj.get(key).getAsInt();
        } catch (NumberFormatException error) {
            throw new TokenException(EntitlementResult.Reason.INVALID, "Invalid numeric claim '" + key + "'.");
        }
    }

    private static Instant optionalInstant(JsonObject obj, String key) throws TokenException {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        return requiredInstant(obj, key, "Invalid timestamp claim '" + key + "'.");
    }

    private static Instant requiredInstant(JsonObject obj, String key, String message) throws TokenException {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            throw new TokenException(EntitlementResult.Reason.INVALID, message);
        }
        if (!obj.get(key).getAsJsonPrimitive().isNumber()) {
            throw new TokenException(EntitlementResult.Reason.INVALID, message);
        }
        try {
            return Instant.ofEpochSecond(obj.get(key).getAsLong());
        } catch (RuntimeException error) {
            throw new TokenException(EntitlementResult.Reason.INVALID, message);
        }
    }
}
