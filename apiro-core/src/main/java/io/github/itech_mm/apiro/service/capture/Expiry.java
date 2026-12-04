package io.github.itech_mm.apiro.service.capture;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

public final class Expiry {

    private static final Duration MARGIN = Duration.ofSeconds(30);

    private Expiry() {
    }

    public static boolean isExpired(String value, Long expiresAt, Instant now) {
        Long limit = expiresAt != null ? expiresAt : jwtExpiry(value);
        return limit != null && now.plus(MARGIN).toEpochMilli() >= limit;
    }

    static Long jwtExpiry(String value) {
        String[] parts = value == null ? new String[0] : value.trim().split("\\.", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            JsonElement claims = JsonParser.parseString(payload);
            if (!claims.isJsonObject()) {
                return null;
            }
            JsonElement exp = claims.getAsJsonObject().get("exp");
            if (exp == null || !exp.isJsonPrimitive() || !exp.getAsJsonPrimitive().isNumber()) {
                return null;
            }
            return Math.multiplyExact(exp.getAsLong(), 1000L);
        } catch (IllegalArgumentException | JsonParseException | ArithmeticException error) {
            return null;
        }
    }
}
