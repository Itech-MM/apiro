package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.completion.CompletionItem;
import io.github.itech_framework.code_editor.completion.CompletionProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

public final class HeaderCompletionProvider implements CompletionProvider {

    private static final String TRIGGER_CHARS = "{$-/;,";
    private static final VariableCompletionProvider VARIABLE_COMPLETION = new VariableCompletionProvider();
    private static final HeaderCompletionProvider NAME_INSTANCE = new HeaderCompletionProvider(Mode.NAME, () -> "");

    private static final List<String> HEADER_NAMES = List.of(
            "Accept",
            "Accept-Charset",
            "Accept-Encoding",
            "Accept-Language",
            "Access-Control-Allow-Credentials",
            "Access-Control-Allow-Headers",
            "Access-Control-Allow-Methods",
            "Access-Control-Allow-Origin",
            "Access-Control-Expose-Headers",
            "Access-Control-Max-Age",
            "Access-Control-Request-Headers",
            "Access-Control-Request-Method",
            "Allow",
            "Authorization",
            "Cache-Control",
            "Connection",
            "Content-Disposition",
            "Content-Encoding",
            "Content-Language",
            "Content-Length",
            "Content-Location",
            "Content-Range",
            "Content-Security-Policy",
            "Content-Type",
            "Cookie",
            "Date",
            "ETag",
            "Expect",
            "Expires",
            "Forwarded",
            "From",
            "Host",
            "If-Match",
            "If-Modified-Since",
            "If-None-Match",
            "If-Range",
            "If-Unmodified-Since",
            "Keep-Alive",
            "Last-Modified",
            "Link",
            "Location",
            "Max-Forwards",
            "Origin",
            "Pragma",
            "Proxy-Authenticate",
            "Proxy-Authorization",
            "Range",
            "Referer",
            "Referrer-Policy",
            "Retry-After",
            "Sec-Fetch-Dest",
            "Sec-Fetch-Mode",
            "Sec-Fetch-Site",
            "Server",
            "Set-Cookie",
            "Strict-Transport-Security",
            "TE",
            "Trailer",
            "Transfer-Encoding",
            "Upgrade",
            "Upgrade-Insecure-Requests",
            "User-Agent",
            "Vary",
            "Via",
            "WWW-Authenticate",
            "X-Api-Key",
            "X-Content-Type-Options",
            "X-Correlation-ID",
            "X-CSRF-Token",
            "X-Forwarded-For",
            "X-Forwarded-Host",
            "X-Forwarded-Proto",
            "X-Frame-Options",
            "X-HTTP-Method-Override",
            "X-Idempotency-Key",
            "X-RateLimit-Limit",
            "X-RateLimit-Remaining",
            "X-RateLimit-Reset",
            "X-Request-ID",
            "X-Requested-With",
            "X-Trace-Id");

    private static final Map<String, List<String>> HEADER_VALUES = Map.ofEntries(
            Map.entry("content-type", List.of(
                    "application/json",
                    "application/json; charset=utf-8",
                    "application/xml",
                    "application/xml; charset=utf-8",
                    "application/x-www-form-urlencoded",
                    "multipart/form-data",
                    "text/plain",
                    "text/plain; charset=utf-8",
                    "text/html",
                    "text/html; charset=utf-8",
                    "text/csv",
                    "text/xml",
                    "application/octet-stream",
                    "application/pdf",
                    "application/graphql",
                    "application/merge-patch+json",
                    "application/problem+json",
                    "application/vnd.api+json",
                    "application/ld+json",
                    "application/javascript")),
            Map.entry("accept", List.of(
                    "application/json",
                    "application/xml",
                    "text/plain",
                    "text/html",
                    "text/event-stream",
                    "application/octet-stream",
                    "application/pdf",
                    "application/problem+json",
                    "application/vnd.api+json",
                    "*/*")),
            Map.entry("accept-encoding", List.of(
                    "gzip",
                    "deflate",
                    "br",
                    "zstd",
                    "gzip, deflate, br",
                    "identity",
                    "*")),
            Map.entry("accept-language", List.of(
                    "en-US",
                    "en-US,en;q=0.9",
                    "en",
                    "my-MM",
                    "zh-CN",
                    "ja-JP",
                    "fr-FR",
                    "de-DE",
                    "es-ES",
                    "*")),
            Map.entry("accept-charset", List.of("utf-8", "iso-8859-1", "*")),
            Map.entry("authorization", List.of(
                    "Bearer ${token}",
                    "Bearer ",
                    "Basic ${credentials}",
                    "Basic ",
                    "Digest ",
                    "AWS4-HMAC-SHA256 ")),
            Map.entry("proxy-authorization", List.of(
                    "Bearer ${token}",
                    "Basic ${credentials}",
                    "Basic ")),
            Map.entry("cache-control", List.of(
                    "no-cache",
                    "no-store",
                    "must-revalidate",
                    "max-age=0",
                    "max-age=60",
                    "max-age=3600",
                    "max-age=86400",
                    "public",
                    "private",
                    "no-transform",
                    "proxy-revalidate",
                    "only-if-cached")),
            Map.entry("pragma", List.of("no-cache")),
            Map.entry("connection", List.of("keep-alive", "close", "upgrade")),
            Map.entry("content-encoding", List.of("gzip", "deflate", "br", "zstd", "identity")),
            Map.entry("content-disposition", List.of(
                    "inline",
                    "attachment",
                    "attachment; filename=\"file.txt\"",
                    "form-data; name=\"file\"; filename=\"file.txt\"")),
            Map.entry("content-length", List.of("0")),
            Map.entry("content-security-policy", List.of("default-src 'self'")),
            Map.entry("transfer-encoding", List.of("chunked", "compress", "deflate", "gzip", "identity")),
            Map.entry("x-requested-with", List.of("XMLHttpRequest")),
            Map.entry("x-content-type-options", List.of("nosniff")),
            Map.entry("x-frame-options", List.of("DENY", "SAMEORIGIN")),
            Map.entry("access-control-allow-origin", List.of("*", "https://example.com")),
            Map.entry("access-control-allow-methods", List.of(
                    "GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD",
                    "GET, POST, PUT, PATCH, DELETE, OPTIONS")),
            Map.entry("access-control-allow-headers", List.of(
                    "Content-Type", "Authorization", "Accept", "X-Requested-With", "X-Api-Key", "*")),
            Map.entry("access-control-allow-credentials", List.of("true", "false")),
            Map.entry("access-control-request-method", List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD")),
            Map.entry("access-control-request-headers", List.of("Content-Type", "Authorization", "X-Requested-With")),
            Map.entry("allow", List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD")),
            Map.entry("expect", List.of("100-continue")),
            Map.entry("range", List.of("bytes=0-1023", "bytes=0-")),
            Map.entry("referrer-policy", List.of(
                    "no-referrer",
                    "no-referrer-when-downgrade",
                    "origin",
                    "origin-when-cross-origin",
                    "same-origin",
                    "strict-origin",
                    "strict-origin-when-cross-origin",
                    "unsafe-url")),
            Map.entry("strict-transport-security", List.of("max-age=31536000; includeSubDomains")),
            Map.entry("user-agent", List.of("Apiro", "curl/8.0", "Mozilla/5.0")),
            Map.entry("upgrade", List.of("websocket", "h2c")),
            Map.entry("vary", List.of("Origin", "Accept-Encoding", "Accept-Language", "Authorization", "*")),
            Map.entry("sec-fetch-mode", List.of("cors", "navigate", "no-cors", "same-origin", "websocket")),
            Map.entry("sec-fetch-site", List.of("same-origin", "same-site", "cross-site", "none")),
            Map.entry("sec-fetch-dest", List.of("empty", "document", "script", "style", "image", "font")));

    private static final Set<String> MULTI_VALUE_HEADERS = Set.of(
            "accept",
            "accept-charset",
            "accept-encoding",
            "accept-language",
            "access-control-allow-headers",
            "access-control-allow-methods",
            "access-control-request-headers",
            "allow",
            "cache-control",
            "connection",
            "transfer-encoding",
            "vary");

    private enum Mode {
        NAME, VALUE
    }

    private final Mode mode;
    private final Supplier<String> headerNameSupplier;

    private HeaderCompletionProvider(Mode mode, Supplier<String> headerNameSupplier) {
        this.mode = mode;
        this.headerNameSupplier = Objects.requireNonNull(headerNameSupplier, "headerNameSupplier");
    }

    public static HeaderCompletionProvider forName() {
        return NAME_INSTANCE;
    }

    public static HeaderCompletionProvider forValue(Supplier<String> headerNameSupplier) {
        return new HeaderCompletionProvider(Mode.VALUE, headerNameSupplier);
    }

    @Override
    public List<CompletionItem> complete(String text, int caret) {
        String safeText = text == null ? "" : text;
        int safeCaret = Math.max(0, Math.min(caret, safeText.length()));

        List<CompletionItem> variableItems = VARIABLE_COMPLETION.complete(safeText, safeCaret);
        if (!variableItems.isEmpty()) {
            return variableItems;
        }

        if (mode == Mode.NAME) {
            int start = skipLeadingWhitespace(safeText, 0, safeCaret);
            String typed = safeText.substring(start, safeCaret);
            return match(HEADER_NAMES, typed, start, safeCaret, CompletionItem.Kind.KEYWORD);
        }

        String rawHeaderName = headerNameSupplier.get();
        if (rawHeaderName == null || rawHeaderName.isBlank()) {
            return List.of();
        }
        String key = rawHeaderName.trim().toLowerCase(Locale.ROOT);
        List<String> candidates = HEADER_VALUES.get(key);
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        int tokenStart = 0;
        if (MULTI_VALUE_HEADERS.contains(key)) {
            int comma = safeText.lastIndexOf(',', safeCaret - 1);
            if (comma >= 0) {
                tokenStart = comma + 1;
            }
        }
        int start = skipLeadingWhitespace(safeText, tokenStart, safeCaret);
        String typed = safeText.substring(start, safeCaret);
        return match(candidates, typed, start, safeCaret, CompletionItem.Kind.WORD);
    }

    @Override
    public String triggerCharacters() {
        return TRIGGER_CHARS;
    }

    private static List<CompletionItem> match(List<String> candidates, String typed, int start, int end,
                                              CompletionItem.Kind kind) {
        String needle = typed.toLowerCase(Locale.ROOT);
        List<CompletionItem> prefix = new ArrayList<>();
        List<CompletionItem> contains = new ArrayList<>();
        for (String candidate : candidates) {
            if (needle.isEmpty()) {
                prefix.add(CompletionItem.of(candidate, kind, start, end));
                continue;
            }
            String lower = candidate.toLowerCase(Locale.ROOT);
            if (lower.startsWith(needle)) {
                prefix.add(CompletionItem.of(candidate, kind, start, end));
            } else if (lower.contains(needle)) {
                contains.add(CompletionItem.of(candidate, kind, start, end));
            }
        }
        if (contains.isEmpty()) {
            return prefix;
        }
        prefix.addAll(contains);
        return prefix;
    }

    private static int skipLeadingWhitespace(String text, int from, int limit) {
        int i = from;
        while (i < limit && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }
}
