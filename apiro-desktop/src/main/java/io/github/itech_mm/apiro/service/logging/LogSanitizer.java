package io.github.itech_mm.apiro.service.logging;

import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Strips authentication headers, cookies, API keys, and explicit secret values from log text
 * so logs and diagnostics bundles are safe to share publicly.
 */
public final class LogSanitizer {

    private static final String REDACTED = "[REDACTED]";

    private static final Pattern AUTH_HEADER = Pattern.compile(
            "(?i)\\b(authorization|proxy-authorization|x-api-key|api-key|cookie|set-cookie)\\s*[:=]\\s*([^\\r\\n,;]+)");
    private static final Pattern BEARER_TOKEN = Pattern.compile(
            "(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern QUERY_SECRET = Pattern.compile(
            "(?i)([?&](?:access_token|refresh_token|api_key|apikey|token|secret|password|passwd|client_secret)=)([^&\\s\\r\\n]+)");
    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\"(?:password|passwd|secret|token|access_token|refresh_token|api_key|apiKey|client_secret|authorization)\"\\s*:\\s*\")([^\"]+)(\")");

    private LogSanitizer() {
    }

    public static String redact(String text) {
        return redact(text, null);
    }

    public static String redact(String text, Collection<String> explicitSecrets) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        String result = AUTH_HEADER.matcher(text).replaceAll("$1: " + REDACTED);
        result = BEARER_TOKEN.matcher(result).replaceAll("$1 " + REDACTED);
        result = QUERY_SECRET.matcher(result).replaceAll("$1" + REDACTED);
        result = JSON_SECRET.matcher(result).replaceAll("$1" + REDACTED + "$3");
        if (explicitSecrets != null) {
            for (String secret : explicitSecrets) {
                if (secret != null && secret.length() >= 4) {
                    result = result.replace(secret, REDACTED);
                }
            }
        }
        return result;
    }
}
