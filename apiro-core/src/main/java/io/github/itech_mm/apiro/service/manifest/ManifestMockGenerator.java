package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.spec.AccessLevel;
import io.github.itech_mm.apiro.spec.Authentication;
import io.github.itech_mm.apiro.spec.Authorization;
import io.github.itech_mm.apiro.spec.Endpoint;
import io.github.itech_mm.apiro.spec.Schema;
import io.github.itech_mm.apiro.spec.Security;
import io.github.itech_mm.apiro.spec.SecurityStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ManifestMockGenerator {

    public static final String CASE_HEADER = "X-Mock-Case";

    private static final int HASH_BYTES = 8;
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{4,}");
    private static final Pattern KNOWN_PREFIX = Pattern
            .compile("\\b(?:ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|"
                    + "sk_live_[A-Za-z0-9]{16,}|sk_test_[A-Za-z0-9]{16,}|AIza[0-9A-Za-z_-]{20,}|"
                    + "AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9-]{12,})");
    private static final Pattern BEARER = Pattern.compile("(?i)Bearer\\s+(?!\\$\\{)[A-Za-z0-9._~+/=-]{20,}");
    private static final Pattern SECRET_JSON_FIELD = Pattern.compile(
            "(?i)(\"(?:password|passwd|secret|client_secret|clientSecret|api_key|apiKey|access_token|accessToken|refresh_token|refreshToken|private_key|privateKey)\"\\s*:\\s*\")([^\"]{12,})(\")");

    private ManifestMockGenerator() {
    }

    public static List<MockRule> generateForEndpoint(Endpoint endpoint, List<DeclaredResponse> responses,
                                                     List<DeclaredError> errors, String prefix,
                                                     Map<String, Schema> schemas, MockProfile profile,
                                                     List<String> warnings) {
        if (endpoint == null || responses == null || responses.isEmpty()) {
            return List.of();
        }
        List<DeclaredError> safeErrors = errors == null ? List.of() : errors;
        Map<String, Schema> safeSchemas = schemas == null ? Map.of() : schemas;
        MockProfile seeded = seedProfile(profile == null ? MockProfile.defaults() : profile, safeErrors, safeSchemas,
                warnings);

        HttpMethod mockMethod = "ANY".equalsIgnoreCase(endpoint.getMethod())
                ? null
                : HttpMethod.valueOf(endpoint.getMethod().toUpperCase(Locale.ROOT));
        String fullPath = (prefix == null ? "" : prefix) + rooted(endpoint.getPath());
        String mockPath = MockRules.normalizeTargetPath(MockRules.extractPath(fullPath, ""));
        String baseName = endpointName(endpoint, mockMethod, mockPath);
        String endpointId = endpoint.getId() == null ? "" : endpoint.getId().trim();

        int mainIndex = pickMainResponseIndex(responses);
        DeclaredResponse mainResp = responses.get(mainIndex);
        int mainStatus = validStatus(mainResp.status(), 200);

        String credentialHeader = credentialHeader(endpoint.getSecurity());
        boolean restricted = credentialHeader != null;

        List<MockRule> rules = new ArrayList<>();

        List<KeyValue> mainHeaders = restricted ? List.of(KeyValue.of(credentialHeader, "")) : List.of();
        MockMatch mainMatch = new MockMatch(mockMethod, mockPath, List.of(), mainHeaders, List.of(), List.of());
        String mainName = baseName + " (" + mainStatus + ")";
        MockResponse mainMockResp = toMockResponse(mainResp, mainStatus, safeSchemas, warnings, mainName);
        rules.add(buildRule(mainName, true, endpointId, mainMatch, List.of(mainMockResp)));

        if (restricted) {
            MockProfile.Template unauth = seeded.unauthenticated();
            String unauthName = baseName + " (" + unauth.status() + " Unauthenticated)";
            MockMatch unauthMatch = new MockMatch(mockMethod, mockPath, List.of(), List.of(), List.of(),
                    List.of(credentialHeader));
            String unauthBody = sanitizeBody(unauth.renderedBody(), warnings, unauthName);
            MockResponse unauthResp = new MockResponse(unauth.status(), contentTypeHeaders(unauth.contentType()),
                    unauthBody, 0, null);
            rules.add(buildRule(unauthName, true, endpointId, unauthMatch, List.of(unauthResp)));
        }

        Set<String> usedCaseKeys = new LinkedHashSet<>();
        for (int i = 0; i < responses.size(); i++) {
            if (i == mainIndex) {
                continue;
            }
            DeclaredResponse extra = responses.get(i);
            int status = validStatus(extra.status(), 200);
            String caseKey = uniqueCaseKey(String.valueOf(status), usedCaseKeys);
            List<KeyValue> headers = extraMatchHeaders(restricted, credentialHeader, caseKey);
            MockMatch match = new MockMatch(mockMethod, mockPath, List.of(), headers, List.of(), List.of());
            String ruleName = baseName + " (" + status + ")";
            MockResponse resp = toMockResponse(extra, status, safeSchemas, warnings, ruleName);
            rules.add(buildRule(ruleName, false, endpointId, match, List.of(resp)));
        }

        for (int i = 0; i < safeErrors.size(); i++) {
            DeclaredError err = safeErrors.get(i);
            if (restricted && isUnauthenticatedError(err, seeded.unauthenticated().status())) {
                continue;
            }
            boolean unknownStatus = err.status() == null;
            int status = unknownStatus ? 500 : validStatus(err.status(), 500);
            String shortEx = simpleName(err.exception());
            String baseKey = !shortEx.isEmpty() ? shortEx : (unknownStatus ? "error-" + (i + 1) : String.valueOf(status));
            String caseKey = uniqueCaseKey(baseKey, usedCaseKeys);
            String label = !shortEx.isEmpty() ? shortEx : String.valueOf(status);
            String ruleName = unknownStatus
                    ? baseName + " (" + label + " - status unknown, set it)"
                    : baseName + " (" + label + ")";
            List<KeyValue> headers = extraMatchHeaders(restricted, credentialHeader, caseKey);
            MockMatch match = new MockMatch(mockMethod, mockPath, List.of(), headers, List.of(), List.of());

            MockProfile.Slot slot = errorSlot(err);
            String body = err.schema() != null ? sampleBody(err.schema(), safeSchemas, warnings, ruleName) : "";
            if (slot != null) {
                MockProfile.Template slotTemplate = seeded.template(slot);
                if (body.isEmpty() && !MockProfile.isDefaultBase(slot, slotTemplate)) {
                    body = sanitizeBody(slotTemplate.renderedBody(), warnings, ruleName);
                } else if (!body.isEmpty() && !slotTemplate.patches().isEmpty()) {
                    body = sanitizeBody(MockProfile.Template.applyPatches(body, slotTemplate.patches()), warnings,
                            ruleName);
                }
            }
            String contentType = !err.contentType().isEmpty()
                    ? err.contentType()
                    : (body.isEmpty() ? "" : "application/json");
            MockResponse resp = new MockResponse(status, contentTypeHeaders(contentType), body, 0, null);
            rules.add(buildRule(ruleName, false, endpointId, match, List.of(resp)));
        }

        return List.copyOf(rules);
    }

    public static MockProfile seedProfile(MockProfile base, List<DeclaredError> errors, Map<String, Schema> schemas,
                                          List<String> warnings) {
        MockProfile current = base == null ? MockProfile.defaults() : base;
        if (errors == null || errors.isEmpty()) {
            return current;
        }
        for (MockProfile.Slot slot : MockProfile.Slot.values()) {
            MockProfile.Template existing = current.template(slot);
            if (!MockProfile.isDefaultBase(slot, existing)) {
                continue;
            }
            for (DeclaredError error : errors) {
                if (matchesSlot(error, slot, existing.status()) && error.schema() != null) {
                    int status = error.status() == null ? existing.status() : error.status();
                    String body = sampleBody(error.schema(), schemas, warnings, "Profile " + slot.name().toLowerCase(Locale.ROOT) + " template");
                    String contentType = error.contentType().isEmpty()
                            ? existing.contentType()
                            : error.contentType();
                    current = current.withTemplate(slot,
                            new MockProfile.Template(status, body, contentType, existing.patches()));
                    break;
                }
            }
        }
        return current;
    }

    public static List<MockRule> applyProfileToRules(List<MockRule> rules, MockProfile profile) {
        if (rules == null || rules.isEmpty() || profile == null) {
            return rules == null ? List.of() : rules;
        }
        MockProfile.Template unauth = profile.unauthenticated();
        String unauthBody = sanitizeBody(unauth.renderedBody(), null, "Profile unauthenticated template");
        MockResponse nextUnauthResp = new MockResponse(unauth.status(), contentTypeHeaders(unauth.contentType()),
                unauthBody, 0, null);

        List<MockRule> updated = new ArrayList<>(rules.size());
        boolean changed = false;
        for (MockRule rule : rules) {
            if (rule.source() == MockRule.Source.MANIFEST
                    && !rule.edited()
                    && !rule.match().absentHeaders().isEmpty()) {
                List<MockResponse> nextResponses = List.of(nextUnauthResp);
                String nextHash = generatedHash(rule.endpointId(), rule.match(), nextResponses);
                String nextName = renameStatus(rule.name(), unauth.status());
                MockRule next = new MockRule(rule.id(), nextName, rule.enabled(), rule.priority(),
                        MockRule.Source.MANIFEST, rule.endpointId(), rule.match(), nextResponses, nextHash, false,
                        MockRule.Drift.NONE, null);
                if (!MockRules.sameRule(rule, next)) {
                    changed = true;
                    updated.add(next);
                    continue;
                }
            }
            updated.add(rule);
        }
        return changed ? List.copyOf(updated) : rules;
    }

    public static String responseSchemaHash(List<DeclaredResponse> responses, Map<String, Schema> schemas) {
        if (responses == null || responses.isEmpty()) {
            return null;
        }
        Map<String, Schema> safeSchemas = schemas == null ? Map.of() : schemas;
        StringBuilder out = new StringBuilder();
        for (DeclaredResponse resp : responses) {
            field(out, resp.status());
            field(out, resp.contentType());
            field(out, SchemaFingerprint.of(resp.schema(), safeSchemas));
        }
        return hash(out.toString());
    }

    public static String generatedHash(String endpointId, MockMatch match, List<MockResponse> responses) {
        StringBuilder out = new StringBuilder();
        field(out, endpointId);
        field(out, match.method());
        field(out, match.path());
        for (KeyValue q : match.query()) {
            field(out, q.key());
            field(out, q.value());
            field(out, q.enabled());
        }
        out.append('|');
        for (KeyValue h : match.headers()) {
            field(out, h.key());
            field(out, h.value());
            field(out, h.enabled());
        }
        out.append('|');
        for (String absent : match.absentHeaders()) {
            field(out, absent);
        }
        out.append('|');
        for (MockResponse r : responses) {
            field(out, r.status());
            for (KeyValue h : r.headers()) {
                field(out, h.key());
                field(out, h.value());
            }
            field(out, MockRules.normalizeLineEndings(r.body()));
        }
        return hash(out.toString());
    }

    static String credentialHeader(Security security) {
        if (security == null || isOpen(security)) {
            return null;
        }
        Authentication auth = security.getAuthentication();
        if (auth == null || !SecurityStatus.DECLARED.equals(auth.getStatus()) || auth.getSchemes().isEmpty()) {
            return null;
        }
        for (String scheme : auth.getSchemes()) {
            String header = headerForScheme(scheme);
            if (header != null) {
                return header;
            }
        }
        return null;
    }

    private static String headerForScheme(String scheme) {
        if (scheme == null || scheme.isBlank()) {
            return null;
        }
        String trimmed = scheme.trim();
        int colon = trimmed.indexOf(':');
        if (colon > 0 && colon + 1 < trimmed.length()) {
            String prefix = trimmed.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            if (prefix.equals("header") || prefix.equals("apikey") || prefix.equals("api-key")
                    || prefix.equals("api_key")) {
                return trimmed.substring(colon + 1).trim();
            }
        }
        String key = trimmed.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return switch (key) {
            case "bearer", "jwt", "oauth", "basic" -> "Authorization";
            case "apikey" -> "X-Api-Key";
            default -> null;
        };
    }

    private static boolean isOpen(Security security) {
        Authorization authorization = security == null ? null : security.getAuthorization();
        return authorization != null && SecurityStatus.DECLARED.equals(authorization.getStatus())
                && AccessLevel.OPEN.equals(authorization.getAccess());
    }

    private static boolean isUnauthenticatedError(DeclaredError error, int unauthStatus) {
        return matchesSlot(error, MockProfile.Slot.UNAUTHENTICATED, unauthStatus);
    }

    private static MockProfile.Slot errorSlot(DeclaredError error) {
        if (error == null) {
            return null;
        }
        for (MockProfile.Slot slot : MockProfile.Slot.values()) {
            if (matchesSlot(error, slot, slot.defaultStatus())) {
                return slot;
            }
        }
        return null;
    }

    private static boolean matchesSlot(DeclaredError error, MockProfile.Slot slot, int configuredStatus) {
        if (error == null || slot == null) {
            return false;
        }
        Integer status = error.status();
        String lower = simpleName(error.exception()).toLowerCase(Locale.ROOT);
        return switch (slot) {
            case UNAUTHENTICATED -> (status != null && status == configuredStatus)
                    || lower.contains("unauthenticated")
                    || lower.contains("unauthorized")
                    || lower.contains("authentication");
            case FORBIDDEN -> (status != null && status == configuredStatus)
                    || lower.contains("forbidden")
                    || lower.contains("accessdenied")
                    || lower.contains("authorization");
            case NOT_FOUND -> (status != null && status == configuredStatus)
                    || lower.contains("notfound")
                    || lower.contains("nosuchelement")
                    || lower.contains("entitynotfound");
            case VALIDATION_FAILED -> (status != null && status == configuredStatus)
                    || lower.contains("validation")
                    || lower.contains("methodargumentnotvalid")
                    || lower.contains("constraintviolation")
                    || lower.contains("bindexception");
            case SERVER_ERROR -> (status != null && status == configuredStatus)
                    || lower.equals("exception")
                    || lower.equals("runtimeexception")
                    || lower.equals("throwable")
                    || lower.contains("internalservererror")
                    || lower.contains("servererror");
        };
    }

    static String caseRoleKey(MockRule rule) {
        if (rule == null || rule.match() == null) {
            return "MAIN";
        }
        if (!rule.match().absentHeaders().isEmpty()) {
            return "UNAUTH";
        }
        return MockRules.caseHeaderValue(rule)
                .map(value -> "CASE:" + value)
                .orElse("MAIN");
    }

    private static String renameStatus(String ruleName, int nextStatus) {
        if (ruleName == null || ruleName.isBlank()) {
            return "(" + nextStatus + " Unauthenticated)";
        }
        return ruleName.replaceFirst("\\(\\d+\\s+Unauthenticated\\)", "(" + nextStatus + " Unauthenticated)");
    }

    private static List<KeyValue> extraMatchHeaders(boolean restricted, String credentialHeader, String caseKey) {
        List<KeyValue> headers = new ArrayList<>();
        if (restricted && credentialHeader != null) {
            headers.add(KeyValue.of(credentialHeader, ""));
        }
        headers.add(KeyValue.of(CASE_HEADER, caseKey));
        return headers;
    }

    private static MockRule buildRule(String name, boolean enabled, String endpointId, MockMatch match,
                                      List<MockResponse> responses) {
        String hash = generatedHash(endpointId, match, responses);
        return new MockRule(null, name, enabled, 0, MockRule.Source.MANIFEST, endpointId, match, responses, hash, false);
    }

    private static MockResponse toMockResponse(DeclaredResponse declared, int status, Map<String, Schema> schemas,
                                               List<String> warnings, String context) {
        String body = declared.schema() != null ? sampleBody(declared.schema(), schemas, warnings, context) : "";
        String contentType = declared.contentType();
        if (contentType.isEmpty() && !body.isEmpty()) {
            contentType = "application/json";
        }
        return new MockResponse(status, contentTypeHeaders(contentType), body, 0, null);
    }

    private static String sampleBody(Schema schema, Map<String, Schema> schemas, List<String> warnings,
                                     String context) {
        String raw = SchemaSample.json(schema, schemas);
        return sanitizeBody(raw, warnings, context);
    }

    private static String sanitizeBody(String body, List<String> warnings, String context) {
        if (body == null || body.isEmpty() || MockRules.looksLikeSecret(body).isEmpty()) {
            return body == null ? "" : body;
        }
        String next = replaceJsonSecrets(body);
        next = BEARER.matcher(next).replaceAll("Bearer placeholder");
        next = JWT.matcher(next).replaceAll("placeholder");
        next = KNOWN_PREFIX.matcher(next).replaceAll("placeholder");
        if (MockRules.looksLikeSecret(next).isPresent()) {
            next = "{}";
        }
        if (warnings != null) {
            warnings.add(context + ": generated mock body contained secret-like text and was replaced with placeholders");
        }
        return next;
    }

    private static String replaceJsonSecrets(String body) {
        Matcher matcher = SECRET_JSON_FIELD.matcher(body);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + "placeholder" + matcher.group(3)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static List<KeyValue> contentTypeHeaders(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return List.of();
        }
        return List.of(KeyValue.of("Content-Type", contentType.trim()));
    }

    private static int pickMainResponseIndex(List<DeclaredResponse> responses) {
        for (int i = 0; i < responses.size(); i++) {
            Integer status = responses.get(i).status();
            if (status != null && status >= 200 && status < 300) {
                return i;
            }
        }
        return 0;
    }

    private static int validStatus(Integer status, int fallback) {
        return status == null || status < 100 || status > 599 ? fallback : status;
    }

    private static String endpointName(Endpoint endpoint, HttpMethod method, String path) {
        if (endpoint.getName() != null && !endpoint.getName().isBlank()) {
            return endpoint.getName().trim();
        }
        String label = method == null ? "ANY" : method.name();
        return label + " " + path;
    }

    private static String rooted(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private static String uniqueCaseKey(String base, Set<String> used) {
        String candidate = base;
        int n = 2;
        while (!used.add(candidate)) {
            candidate = base + "-" + n++;
        }
        return candidate;
    }

    private static String simpleName(String className) {
        if (className == null || className.isBlank()) {
            return "";
        }
        String trimmed = className.trim();
        int dot = trimmed.lastIndexOf('.');
        return dot >= 0 && dot + 1 < trimmed.length() ? trimmed.substring(dot + 1) : trimmed;
    }

    private static void field(StringBuilder out, Object value) {
        if (value == null) {
            out.append("~|");
            return;
        }
        String text = String.valueOf(value);
        out.append(text.length()).append(':').append(text).append('|');
    }

    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < HASH_BYTES; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
