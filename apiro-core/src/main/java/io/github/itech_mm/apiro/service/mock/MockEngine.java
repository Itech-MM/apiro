package io.github.itech_mm.apiro.service.mock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.HttpStatusText;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.scenario.Assertions;
import io.github.itech_mm.apiro.service.scenario.ResponseContext;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

public final class MockEngine {

    private static final long SLICE_MILLIS = 50;

    public static final Comparator<MockRule> RULE_ORDER = Comparator
            .comparingInt(MockRule::priority)
            .thenComparing(Comparator.comparingInt((MockRule rule) -> catchAllWildcard(rule.match())))
            .thenComparing(Comparator.comparingInt((MockRule rule) -> literalSegments(rule.match())).reversed())
            .thenComparingInt(rule -> wildcardSegments(rule.match()))
            .thenComparing(Comparator.comparingInt((MockRule rule) -> conditionCount(rule.match())).reversed())
            .thenComparingInt(rule -> rule.match().method() == null ? 1 : 0);

    private final List<MockRule> rules;
    private final String basePath;
    private final UnaryOperator<String> resolver;
    private final MockState state;

    public MockEngine(List<MockRule> rules, String baseUrl, UnaryOperator<String> resolver, MockState state) {
        this.rules = (rules == null ? List.<MockRule>of() : rules).stream()
                .filter(MockRule::enabled)
                .sorted(RULE_ORDER)
                .toList();
        this.basePath = baseUrl == null || baseUrl.isBlank() ? "" : trimSlash(path(baseUrl));
        this.resolver = resolver == null ? UnaryOperator.identity() : resolver;
        this.state = state == null ? new MockState() : state;
    }

    public Optional<MockRule> find(PreparedRequest request) {
        return rules.stream().filter(rule -> accepts(rule.match(), request)).findFirst();
    }

    public SendOutcome respond(PreparedRequest request, CancelToken token) {
        long started = System.nanoTime();
        Optional<MockRule> found = find(request);
        if (found.isEmpty() || found.get().responses().isEmpty()) {
            return done(notMatched(request), started, "");
        }
        MockRule rule = found.get();
        MockResponse response = rule.responses().get(Math.floorMod(state.next(rule.id()), rule.responses().size()));
        if (!pause(response.delayMillis(), token)) {
            return new SendOutcome.Cancelled();
        }
        if (response.failure() != null) {
            return new SendOutcome.Failed(response.failure(),
                    "Simulated by mock rule '" + rule.name() + "'");
        }
        List<KeyValue> headers = new ArrayList<>();
        for (KeyValue header : response.headers()) {
            if (header.enabled() && !header.key().isBlank()) {
                headers.add(KeyValue.of(header.key(), resolver.apply(header.value())));
            }
        }
        String body = resolver.apply(response.body());
        if (headers.stream().noneMatch(header -> header.key().equalsIgnoreCase("Content-Type"))) {
            String trimmed = body.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                headers.add(KeyValue.of("Content-Type", "application/json"));
            }
        }
        String ruleName = rule.name().isBlank() ? rule.match().path() : rule.name();
        String relPath = relativePath(request.url());
        if (response.status() >= 200 && response.status() < 300) {
            if (isRevocationPath(relPath)) {
                extractTokens(request).forEach(state::revokeToken);
            } else if (!isAuthEntryPath(relPath) && hasRevokedToken(request)) {
                JsonObject revoked = new JsonObject();
                revoked.addProperty("error", "Token has been revoked");
                revoked.addProperty("mockRevoked", true);
                return done(new MockResponse(401, List.of(KeyValue.of("Content-Type", "application/json")),
                        revoked.toString(), 0, null), started, ruleName);
            }
        }
        return done(new MockResponse(response.status(), headers, body, 0, null), started, ruleName);
    }

    private boolean hasRevokedToken(PreparedRequest request) {
        for (String token : extractTokens(request)) {
            if (state.isRevoked(token)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> extractTokens(PreparedRequest request) {
        Set<String> tokens = new LinkedHashSet<>();
        for (KeyValue header : request.headers()) {
            if (header.enabled() && header.key().equalsIgnoreCase("Authorization")) {
                String value = header.value() == null ? "" : header.value().trim();
                if (value.regionMatches(true, 0, "Bearer ", 0, 7)) {
                    addToken(tokens, value.substring(7));
                }
            }
        }
        for (KeyValue param : query(request.url())) {
            if (isTokenField(param.key())) {
                addToken(tokens, param.value());
            }
        }
        String text = bodyText(request.body()).trim();
        if (text.startsWith("{")) {
            try {
                JsonElement parsed = JsonParser.parseString(text);
                if (parsed.isJsonObject()) {
                    JsonObject obj = parsed.getAsJsonObject();
                    for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                        if (isTokenField(entry.getKey())
                                && entry.getValue() != null
                                && entry.getValue().isJsonPrimitive()
                                && entry.getValue().getAsJsonPrimitive().isString()) {
                            addToken(tokens, entry.getValue().getAsString());
                        }
                    }
                }
            } catch (JsonParseException | IllegalStateException ignored) {
            }
        }
        return tokens;
    }

    private static void addToken(Set<String> tokens, String raw) {
        if (raw == null) {
            return;
        }
        String trimmed = raw.trim();
        if (!trimmed.isEmpty()) {
            tokens.add(trimmed);
        }
    }

    private static boolean isTokenField(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.equals("token")
                || lower.equals("accesstoken")
                || lower.equals("access_token")
                || lower.equals("refreshtoken")
                || lower.equals("refresh_token");
    }

    private static boolean isRevocationPath(String path) {
        String lower = trimSlash(path == null ? "" : path).toLowerCase(Locale.ROOT);
        return lower.equals("/logout") || lower.endsWith("/logout")
                || lower.equals("/revoke") || lower.endsWith("/revoke")
                || lower.equals("/signout") || lower.endsWith("/signout")
                || lower.equals("/sign-out") || lower.endsWith("/sign-out");
    }

    private static boolean isAuthEntryPath(String path) {
        String lower = trimSlash(path == null ? "" : path).toLowerCase(Locale.ROOT);
        return lower.equals("/login") || lower.endsWith("/login")
                || lower.equals("/signin") || lower.endsWith("/signin")
                || lower.equals("/sign-in") || lower.endsWith("/sign-in")
                || lower.equals("/register") || lower.endsWith("/register")
                || lower.equals("/signup") || lower.endsWith("/signup")
                || lower.equals("/sign-up") || lower.endsWith("/sign-up");
    }

    private MockResponse notMatched(PreparedRequest request) {
        JsonObject body = new JsonObject();
        body.addProperty("error", "No mock rule matched");
        body.addProperty("method", String.valueOf(request.method()));
        body.addProperty("path", relativePath(request.url()));
        return new MockResponse(404, List.of(KeyValue.of("Content-Type", "application/json")), body.toString(), 0,
                null);
    }

    private static SendOutcome done(MockResponse response, long started, String ruleName) {
        long millis = (System.nanoTime() - started) / 1_000_000;
        ResponseData data = new ResponseData(response.status(), HttpStatusText.of(response.status()), millis, millis,
                response.body().getBytes(StandardCharsets.UTF_8).length, 1, response.headers(), List.of(),
                response.body());
        return new SendOutcome.Done(ExchangeResult.mocked(data, ruleName));
    }

    private boolean accepts(MockMatch match, PreparedRequest request) {
        if (match.method() != null && match.method() != request.method()) {
            return false;
        }
        return pathMatches(match.path(), relativePath(request.url()))
                && present(match.query(), query(request.url()), false)
                && present(match.headers(), request.headers(), true)
                && absent(match.absentHeaders(), request.headers())
                && bodyMatches(match, request);
    }

    private boolean present(List<KeyValue> wanted, List<KeyValue> actual, boolean ignoreCase) {
        return wanted.stream()
                .filter(condition -> condition.enabled() && !condition.key().isBlank())
                .allMatch(condition -> actual.stream().anyMatch(entry ->
                        (ignoreCase ? entry.key().equalsIgnoreCase(condition.key())
                                : entry.key().equals(condition.key()))
                                && (condition.value().isEmpty()
                                || entry.value().equals(resolver.apply(condition.value())))));
    }

    private boolean absent(List<String> names, List<KeyValue> actual) {
        return names.stream().noneMatch(name -> actual.stream().anyMatch(entry ->
                entry.key().equalsIgnoreCase(name) && !entry.value().isBlank()));
    }

    private boolean bodyMatches(MockMatch match, PreparedRequest request) {
        if (match.body().isEmpty()) {
            return true;
        }
        String text = bodyText(request.body());
        ResponseContext context = ResponseContext.of(
                new ResponseData(200, "", 0, 0, 0, 1, request.headers(), List.of(), text));
        return Assertions.checkAll(match.body(), context, resolver).stream().allMatch(Assertions.Result::passed);
    }

    static String bodyText(RequestBody body) {
        if (body == null || body.type() == BodyType.NONE) {
            return "";
        }
        if (!body.text().isBlank()) {
            return body.text();
        }
        return structuredBodyJson(body, UnaryOperator.identity())
                .map(JsonObject::toString)
                .orElse("");
    }

    static Optional<JsonObject> structuredBodyJson(RequestBody body, UnaryOperator<String> resolve) {
        if (body == null) {
            return Optional.empty();
        }
        Map<String, List<String>> fields = new LinkedHashMap<>();
        if (body.type() == BodyType.FORM) {
            for (KeyValue entry : body.form()) {
                if (!entry.enabled()) {
                    continue;
                }
                String key = resolve.apply(entry.key()).trim();
                if (key.isEmpty()) {
                    continue;
                }
                fields.computeIfAbsent(key, ignored -> new ArrayList<>())
                        .add(resolve.apply(entry.value()));
            }
        } else if (body.type() == BodyType.MULTIPART) {
            for (FormPart part : body.parts()) {
                if (!part.enabled()) {
                    continue;
                }
                String name = resolve.apply(part.name()).trim();
                if (name.isEmpty()) {
                    continue;
                }
                String value = part.kind() == PartKind.FILE
                        ? fileName(resolve.apply(part.filePath()))
                        : resolve.apply(part.value());
                fields.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            }
        } else {
            return Optional.empty();
        }
        if (fields.isEmpty()) {
            return Optional.empty();
        }
        JsonObject json = new JsonObject();
        fields.forEach((key, values) -> {
            if (values.size() == 1) {
                json.addProperty(key, values.get(0));
            } else {
                JsonArray array = new JsonArray();
                values.forEach(array::add);
                json.add(key, array);
            }
        });
        return Optional.of(json);
    }

    private static String fileName(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String trimmed = path.trim();
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        return slash >= 0 && slash + 1 < trimmed.length() ? trimmed.substring(slash + 1) : trimmed;
    }

    private String relativePath(String url) {
        String full = path(url);
        if (!basePath.isEmpty() && (full.equals(basePath) || full.startsWith(basePath + "/"))) {
            String rest = full.substring(basePath.length());
            return rest.isEmpty() ? "/" : rest;
        }
        return full;
    }

    static boolean pathMatches(String pattern, String path) {
        if (pattern.isBlank()) {
            return false;
        }
        String[] wanted = segments(pattern);
        String[] actual = segments(path);
        for (int i = 0; i < wanted.length; i++) {
            if (wanted[i].equals("**") && i == wanted.length - 1) {
                return true;
            }
            if (i >= actual.length) {
                return false;
            }
            boolean any = wanted[i].equals("*") || wanted[i].startsWith("{") && wanted[i].endsWith("}");
            if (!any && !decode(wanted[i]).equals(decode(actual[i]))) {
                return false;
            }
        }
        return wanted.length == actual.length;
    }

    static String[] segments(String path) {
        String trimmed = trimSlash(path.startsWith("/") ? path.substring(1) : path);
        return trimmed.isEmpty() ? new String[0] : trimmed.split("/", -1);
    }

    private static int catchAllWildcard(MockMatch match) {
        String[] parts = segments(match.path());
        return parts.length > 0 && parts[parts.length - 1].equals("**") ? 1 : 0;
    }

    private static int literalSegments(MockMatch match) {
        int count = 0;
        for (String part : segments(match.path())) {
            if (!isWildcardSegment(part)) {
                count++;
            }
        }
        return count;
    }

    private static int wildcardSegments(MockMatch match) {
        int count = 0;
        for (String part : segments(match.path())) {
            if (isWildcardSegment(part)) {
                count++;
            }
        }
        return count;
    }

    static boolean isWildcardSegment(String part) {
        return part.equals("**") || part.equals("*") || (part.startsWith("{") && part.endsWith("}"));
    }

    public static int conditionCount(MockMatch match) {
        if (match == null) {
            return 0;
        }
        int query = (int) match.query().stream().filter(q -> q.enabled() && !q.key().isBlank()).count();
        int headers = (int) match.headers().stream().filter(h -> h.enabled() && !h.key().isBlank()).count();
        return query + headers + match.absentHeaders().size() + match.body().size();
    }

    static String trimSlash(String path) {
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }

    static String path(String url) {
        String text = url == null ? "" : url.trim();
        int cut = text.length();
        for (char mark : new char[] {'?', '#'}) {
            int at = text.indexOf(mark);
            if (at >= 0) {
                cut = Math.min(cut, at);
            }
        }
        text = text.substring(0, cut);
        int scheme = text.indexOf("://");
        if (scheme >= 0) {
            int slash = text.indexOf('/', scheme + 3);
            return slash < 0 ? "/" : text.substring(slash);
        }
        if (text.startsWith("${") && text.indexOf('}') > 0) {
            text = text.substring(text.indexOf('}') + 1);
        }
        return text.startsWith("/") ? text : "/" + text;
    }

    static List<KeyValue> query(String url) {
        List<KeyValue> found = new ArrayList<>();
        String text = url == null ? "" : url;
        int hash = text.indexOf('#');
        if (hash >= 0) {
            text = text.substring(0, hash);
        }
        int start = text.indexOf('?');
        if (start < 0) {
            return found;
        }
        for (String pair : text.substring(start + 1).split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            found.add(KeyValue.of(decode(key.replace('+', ' ')), decode(value.replace('+', ' '))));
        }
        return found;
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            return text;
        }
    }

    private static boolean pause(long millis, CancelToken token) {
        long deadline = System.nanoTime() + millis * 1_000_000;
        while (true) {
            if (token != null && token.isCancelled()) {
                return false;
            }
            long left = (deadline - System.nanoTime()) / 1_000_000;
            if (left <= 0) {
                return true;
            }
            try {
                Thread.sleep(Math.min(left, SLICE_MILLIS));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}
