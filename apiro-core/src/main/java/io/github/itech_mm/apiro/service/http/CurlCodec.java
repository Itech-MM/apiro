package io.github.itech_mm.apiro.service.http;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class CurlCodec {

    private static final Pattern CONTINUATION = Pattern.compile("(?:\\\\|\\^)\\r?\\n");
    private static final Set<String> IGNORED_VALUE_OPTIONS = Set.of(
            "--connect-timeout", "-m", "--max-time", "--retry", "--retry-delay", "--retry-max-time",
            "-o", "--output", "-w", "--write-out", "-x", "--proxy", "--resolve", "--cacert",
            "--cert", "--key", "-E", "--max-redirs");
    private static final Set<String> SENSITIVE_HEADER_TOKENS = Set.of(
            "authorization", "proxy-authorization", "x-api-key", "api-key", "apikey",
            "x-auth-token", "auth-token", "cookie", "set-cookie");

    private CurlCodec() {
    }

    public static RequestItem parse(String command) {
        if (command == null || command.isBlank()) {
            throw new IllegalArgumentException("cURL command is empty");
        }
        String normalized = CONTINUATION.matcher(command.trim()).replaceAll(" ");
        List<String> tokens = tokenize(normalized);
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("cURL command is empty");
        }
        int index = 0;
        String first = tokens.get(0).toLowerCase(Locale.ROOT);
        if ("curl".equals(first) || "curl.exe".equals(first)) {
            index = 1;
        } else if (!first.startsWith("-") && !looksLikeUrl(tokens.get(0))) {
            throw new IllegalArgumentException("Command must start with 'curl' or a URL");
        }

        HttpMethod explicitMethod = null;
        boolean forceGet = false;
        String rawUrl = null;
        List<KeyValue> headers = new ArrayList<>();
        AuthConfig auth = null;
        List<String> dataItems = new ArrayList<>();
        boolean anyUrlEncoded = false;
        boolean anyBinaryFile = false;
        String binaryFilePath = null;
        List<FormPart> formParts = new ArrayList<>();

        while (index < tokens.size()) {
            String token = tokens.get(index);
            if ("--".equals(token)) {
                index++;
                while (index < tokens.size()) {
                    if (rawUrl == null && looksLikeUrl(tokens.get(index))) {
                        rawUrl = tokens.get(index);
                    }
                    index++;
                }
                break;
            }
            if (!token.startsWith("-") || "-".equals(token)) {
                if (rawUrl == null) {
                    rawUrl = token;
                }
                index++;
                continue;
            }

            OptionRead opt = readOption(tokens, index);
            index = opt.nextIndex();
            String flag = opt.flag();
            String val = opt.inlineValue();

            switch (flag) {
                case "-X", "--request" -> {
                    String m = val != null ? val : nextValue(tokens, index++, flag);
                    explicitMethod = parseMethod(m);
                }
                case "--url" -> rawUrl = val != null ? val : nextValue(tokens, index++, flag);
                case "-G", "--get" -> forceGet = true;
                case "-H", "--header" -> {
                    String h = val != null ? val : nextValue(tokens, index++, flag);
                    KeyValue parsedHeader = parseHeader(h);
                    if (parsedHeader != null) {
                        headers.add(parsedHeader);
                    }
                }
                case "-A", "--user-agent" -> {
                    String ua = val != null ? val : nextValue(tokens, index++, flag);
                    headers.add(KeyValue.of("User-Agent", ua));
                }
                case "-b", "--cookie" -> {
                    String cookie = val != null ? val : nextValue(tokens, index++, flag);
                    headers.add(KeyValue.of("Cookie", cookie));
                }
                case "-e", "--referer" -> {
                    String ref = val != null ? val : nextValue(tokens, index++, flag);
                    headers.add(KeyValue.of("Referer", ref));
                }
                case "-u", "--user" -> {
                    String creds = val != null ? val : nextValue(tokens, index++, flag);
                    int colon = creds.indexOf(':');
                    if (colon < 0) {
                        auth = AuthConfig.basic(creds, "");
                    } else {
                        auth = AuthConfig.basic(creds.substring(0, colon), creds.substring(colon + 1));
                    }
                }
                case "-d", "--data", "--data-raw", "--data-ascii" -> {
                    String d = val != null ? val : nextValue(tokens, index++, flag);
                    dataItems.add(d);
                }
                case "--data-binary" -> {
                    String d = val != null ? val : nextValue(tokens, index++, flag);
                    if (d.startsWith("@") && d.length() > 1 && dataItems.isEmpty()) {
                        anyBinaryFile = true;
                        binaryFilePath = d.substring(1);
                    } else {
                        dataItems.add(d);
                    }
                }
                case "--data-urlencode" -> {
                    String d = val != null ? val : nextValue(tokens, index++, flag);
                    anyUrlEncoded = true;
                    dataItems.add(d);
                }
                case "-F", "--form", "--form-string" -> {
                    String part = val != null ? val : nextValue(tokens, index++, flag);
                    formParts.add(parseFormPart(part, !"--form-string".equals(flag)));
                }
                default -> {
                    if (IGNORED_VALUE_OPTIONS.contains(flag) && val == null && index < tokens.size()) {
                        index++;
                    }
                }
            }
        }

        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("No URL found in cURL command");
        }

        List<KeyValue> query = new ArrayList<>();
        String baseUrl = splitUrlQuery(rawUrl, query);

        List<KeyValue> cleanedHeaders = new ArrayList<>();
        String explicitContentType = "";
        for (KeyValue header : headers) {
            if ("Content-Type".equalsIgnoreCase(header.key())) {
                explicitContentType = header.value();
            }
            if (auth == null && "Authorization".equalsIgnoreCase(header.key())) {
                AuthConfig extracted = parseAuthHeader(header.value());
                if (extracted != null) {
                    auth = extracted;
                    continue;
                }
            }
            cleanedHeaders.add(header);
        }

        if (forceGet && !dataItems.isEmpty()) {
            for (String item : dataItems) {
                parseFormPairs(item, query);
            }
            dataItems.clear();
        }

        HttpMethod method;
        if (explicitMethod != null) {
            method = explicitMethod;
        } else if (forceGet) {
            method = HttpMethod.GET;
        } else if (!formParts.isEmpty() || !dataItems.isEmpty() || anyBinaryFile) {
            method = HttpMethod.POST;
        } else {
            method = HttpMethod.GET;
        }

        RequestBody body;
        if (!formParts.isEmpty()) {
            body = new RequestBody(BodyType.MULTIPART, "", explicitContentType, null, null, formParts, null);
        } else if (anyBinaryFile && binaryFilePath != null) {
            body = new RequestBody(BodyType.BINARY, "", explicitContentType, null, null, null, binaryFilePath);
        } else if (!dataItems.isEmpty()) {
            String joined = String.join("&", dataItems);
            String lowerCt = explicitContentType.toLowerCase(Locale.ROOT);
            if (anyUrlEncoded || lowerCt.contains("application/x-www-form-urlencoded")) {
                List<KeyValue> form = new ArrayList<>();
                parseFormPairs(joined, form);
                body = new RequestBody(BodyType.FORM, "", explicitContentType, null, form, null, null);
            } else {
                BodyType type = inferTextBodyType(explicitContentType, joined);
                String declared = explicitContentType.isBlank() || explicitContentType.equalsIgnoreCase(type.defaultContentType())
                        ? null
                        : explicitContentType;
                body = new RequestBody(type, joined, declared, null, null, null, null);
            }
        } else {
            body = RequestBody.none();
        }

        if (body.type() != BodyType.NONE && !explicitContentType.isBlank()) {
            cleanedHeaders.removeIf(h -> "Content-Type".equalsIgnoreCase(h.key()));
        }
        String name = suggestName(method, baseUrl);
        return new RequestItem(null, name, method, baseUrl, query, cleanedHeaders, auth, body, null);
    }

    public static String format(PreparedRequest request, boolean maskSecrets) {
        return format(request, maskSecrets, Set.of());
    }

    public static String format(PreparedRequest request, boolean maskSecrets, Collection<String> secretValues) {
        if (request == null) {
            return "";
        }
        Set<String> secrets = new HashSet<>();
        if (maskSecrets && secretValues != null) {
            for (String s : secretValues) {
                if (s != null && !s.isEmpty()) {
                    secrets.add(s);
                }
            }
        }
        List<String> lines = new ArrayList<>();
        String method = request.method() == null ? "GET" : request.method().name();
        String url = redactText(request.url() == null ? "" : request.url(), secrets);
        lines.add("curl -X " + method + " " + quote(url));

        if (request.headers() != null) {
            for (KeyValue header : request.headers()) {
                if (!header.enabled() || header.key().isBlank()) {
                    continue;
                }
                String value = header.value() == null ? "" : header.value();
                if (maskSecrets) {
                    value = redactHeader(header.key(), value, secrets);
                }
                lines.add("  -H " + quote(header.key() + ": " + value));
            }
        }

        RequestBody body = request.body() == null ? RequestBody.none() : request.body();
        switch (body.type()) {
            case NONE -> {
            }
            case FORM -> {
                for (KeyValue entry : body.form()) {
                    if (entry.enabled() && !entry.key().isBlank()) {
                        String val = maskSecrets ? redactText(entry.value(), secrets) : entry.value();
                        lines.add("  --data-urlencode " + quote(entry.key() + "=" + val));
                    }
                }
            }
            case MULTIPART -> {
                for (FormPart part : body.parts()) {
                    if (!part.enabled() || part.name().isBlank()) {
                        continue;
                    }
                    if (part.kind() == PartKind.FILE) {
                        lines.add("  -F " + quote(part.name() + "=@" + part.filePath()));
                    } else {
                        String val = maskSecrets ? redactText(part.value(), secrets) : part.value();
                        lines.add("  -F " + quote(part.name() + "=" + val));
                    }
                }
            }
            case BINARY -> {
                if (!body.filePath().isBlank()) {
                    lines.add("  --data-binary " + quote("@" + body.filePath()));
                }
            }
            case JSON, XML, HTML, TEXT -> {
                if (!body.text().isEmpty()) {
                    String text = maskSecrets ? redactText(body.text(), secrets) : body.text();
                    lines.add("  --data-raw " + quote(text));
                }
            }
        }
        return String.join(" \\\n", lines);
    }

    private record OptionRead(String flag, String inlineValue, int nextIndex) {
    }

    private static OptionRead readOption(List<String> tokens, int index) {
        String token = tokens.get(index);
        if (token.startsWith("--")) {
            int eq = token.indexOf('=');
            if (eq > 0) {
                return new OptionRead(token.substring(0, eq), token.substring(eq + 1), index + 1);
            }
            return new OptionRead(token, null, index + 1);
        }
        if (token.length() > 2) {
            String shortFlag = token.substring(0, 2);
            if ("-X".equals(shortFlag) || "-H".equals(shortFlag) || "-d".equals(shortFlag)
                    || "-F".equals(shortFlag) || "-u".equals(shortFlag) || "-A".equals(shortFlag)
                    || "-b".equals(shortFlag) || "-e".equals(shortFlag)) {
                return new OptionRead(shortFlag, token.substring(2), index + 1);
            }
        }
        return new OptionRead(token, null, index + 1);
    }

    private static String nextValue(List<String> tokens, int index, String flag) {
        if (index >= tokens.size()) {
            throw new IllegalArgumentException("Missing value after " + flag);
        }
        return tokens.get(index);
    }

    private static HttpMethod parseMethod(String raw) {
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return HttpMethod.valueOf(upper);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unsupported HTTP method: " + raw);
        }
    }

    private static KeyValue parseHeader(String raw) {
        int colon = raw.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String name = raw.substring(0, colon).trim();
        String value = raw.substring(colon + 1).trim();
        return name.isEmpty() ? null : KeyValue.of(name, value);
    }

    private static AuthConfig parseAuthHeader(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 7 && trimmed.substring(0, 7).equalsIgnoreCase("Bearer ")) {
            return AuthConfig.bearer(trimmed.substring(7).trim());
        }
        if (trimmed.length() > 6 && trimmed.substring(0, 6).equalsIgnoreCase("Basic ")) {
            String encoded = trimmed.substring(6).trim();
            if (encoded.contains("${")) {
                return null;
            }
            try {
                String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
                int colon = decoded.indexOf(':');
                if (colon >= 0) {
                    return AuthConfig.basic(decoded.substring(0, colon), decoded.substring(colon + 1));
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private static FormPart parseFormPart(String raw, boolean allowFilePrefix) {
        int eq = raw.indexOf('=');
        if (eq <= 0) {
            return FormPart.text(raw.trim(), "");
        }
        String name = raw.substring(0, eq).trim();
        String rest = raw.substring(eq + 1);
        if (allowFilePrefix && rest.startsWith("@")) {
            String filePart = rest.substring(1);
            int semi = filePart.indexOf(';');
            String path = semi >= 0 ? filePart.substring(0, semi) : filePart;
            return FormPart.file(name, path.trim());
        }
        return FormPart.text(name, rest);
    }

    private static String splitUrlQuery(String rawUrl, List<KeyValue> query) {
        String clean = rawUrl.trim();
        int hash = clean.indexOf('#');
        if (hash >= 0) {
            clean = clean.substring(0, hash);
        }
        int q = clean.indexOf('?');
        if (q < 0) {
            return clean;
        }
        String base = clean.substring(0, q);
        String queryString = clean.substring(q + 1);
        parseFormPairs(queryString, query);
        return base;
    }

    private static void parseFormPairs(String raw, List<KeyValue> target) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            if (eq < 0) {
                target.add(KeyValue.of(decodeKeepingVars(pair), ""));
            } else {
                target.add(KeyValue.of(decodeKeepingVars(pair.substring(0, eq)),
                        decodeKeepingVars(pair.substring(eq + 1))));
            }
        }
    }

    private static String decodeKeepingVars(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.contains("${")) {
            return value;
        }
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            return value;
        }
    }

    private static BodyType inferTextBodyType(String contentType, String body) {
        String lower = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (lower.contains("json")) {
            return BodyType.JSON;
        }
        if (lower.contains("xml")) {
            return BodyType.XML;
        }
        if (lower.contains("html")) {
            return BodyType.HTML;
        }
        if (lower.isEmpty()) {
            String trimmed = body == null ? "" : body.stripLeading();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return BodyType.JSON;
            }
            if (trimmed.startsWith("<")) {
                return BodyType.XML;
            }
        }
        return BodyType.TEXT;
    }

    private static String suggestName(HttpMethod method, String baseUrl) {
        String tail = "";
        try {
            if (!baseUrl.contains("${")) {
                URI uri = URI.create(baseUrl);
                String path = uri.getPath();
                if (path != null && !path.isBlank() && !"/".equals(path)) {
                    tail = path;
                } else if (uri.getHost() != null) {
                    tail = uri.getHost();
                }
            }
        } catch (IllegalArgumentException ignored) {
        }
        if (tail.isEmpty()) {
            int idx = baseUrl.indexOf('/');
            tail = idx >= 0 ? baseUrl.substring(idx) : baseUrl;
        }
        if (tail.length() > 48) {
            tail = tail.substring(tail.length() - 48);
        }
        return method.name() + " " + tail;
    }

    private static boolean looksLikeUrl(String token) {
        String lower = token.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || token.startsWith("${");
    }

    private static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean hasToken = false;
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                if (hasToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasToken = false;
                }
                i++;
                continue;
            }
            if (c == '$' && i + 1 < n && text.charAt(i + 1) == '\'') {
                hasToken = true;
                i += 2;
                boolean closed = false;
                while (i < n) {
                    char ch = text.charAt(i++);
                    if (ch == '\'') {
                        closed = true;
                        break;
                    }
                    if (ch == '\\' && i < n) {
                        char esc = text.charAt(i++);
                        current.append(unescapeAnsi(esc));
                    } else {
                        current.append(ch);
                    }
                }
                if (!closed) {
                    throw new IllegalArgumentException("Unterminated ANSI-C quote in cURL command");
                }
                continue;
            }
            if (c == '\'') {
                hasToken = true;
                i++;
                int end = text.indexOf('\'', i);
                if (end < 0) {
                    throw new IllegalArgumentException("Unterminated single quote in cURL command");
                }
                current.append(text, i, end);
                i = end + 1;
                continue;
            }
            if (c == '"') {
                hasToken = true;
                i++;
                boolean closed = false;
                while (i < n) {
                    char ch = text.charAt(i++);
                    if (ch == '"') {
                        closed = true;
                        break;
                    }
                    if (ch == '\\' && i < n) {
                        char esc = text.charAt(i++);
                        if (esc == '"' || esc == '\\' || esc == '$' || esc == '`') {
                            current.append(esc);
                        } else if (esc == 'n') {
                            current.append('\n');
                        } else if (esc == 'r') {
                            current.append('\r');
                        } else if (esc == 't') {
                            current.append('\t');
                        } else {
                            current.append('\\').append(esc);
                        }
                    } else {
                        current.append(ch);
                    }
                }
                if (!closed) {
                    throw new IllegalArgumentException("Unterminated double quote in cURL command");
                }
                continue;
            }
            if (c == '\\' && i + 1 < n) {
                hasToken = true;
                i++;
                current.append(text.charAt(i++));
                continue;
            }
            hasToken = true;
            current.append(c);
            i++;
        }
        if (hasToken) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static char unescapeAnsi(char esc) {
        return switch (esc) {
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case '\'' -> '\'';
            case '"' -> '"';
            case '\\' -> '\\';
            default -> esc;
        };
    }

    private static String redactHeader(String key, String value, Set<String> secrets) {
        String lower = key.trim().toLowerCase(Locale.ROOT);
        if (SENSITIVE_HEADER_TOKENS.contains(lower) || lower.contains("token") || lower.contains("secret")
                || lower.contains("api-key") || lower.contains("apikey") || lower.contains("password")) {
            if ("authorization".equals(lower)) {
                int space = value.indexOf(' ');
                if (space > 0) {
                    return value.substring(0, space) + " ***";
                }
            }
            return "***";
        }
        return redactText(value, secrets);
    }

    private static String redactText(String text, Set<String> secrets) {
        String result = text;
        for (String secret : secrets) {
            result = result.replace(secret, "***");
        }
        return result;
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\''") + "'";
    }
}
