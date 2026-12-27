package io.github.itech_mm.apiro.service.scenario;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.http.BodyOverrides;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HistoryScenarioBuilder {

    public record DataBinding(String producerStepId, int producerStepIndex, String consumerStepId,
                              int consumerStepIndex, String variableName, Extractor.Source source,
                              String expression, String matchedValue, String targetLocation) {
    }

    public record Result(ScenarioItem scenario, List<DataBinding> bindings) {
    }

    private record OutputCandidate(String fieldKey, String suggestedVar, Extractor.Source source, String expression,
                                   String value) {
    }

    private static final Set<String> TRACKED_RESPONSE_HEADERS = Set.of("set-cookie", "authorization", "location");
    private static final Set<String> IGNORED_REQUEST_HEADERS = Set.of("host", "content-length", "user-agent",
            "connection", "accept-encoding");
    private static final Set<String> TRIVIAL_LITERALS = Set.of("", "0", "1", "true", "false", "null", "ok", "yes",
            "no");
    private static final List<String> PRIORITY_KEY_ORDER = List.of("token", "accesstoken", "refreshtoken", "jwt",
            "sessionid", "id", "orderid", "userid", "itemid", "uuid", "code", "ref");
    private static final Pattern VAR_PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");
    private static final Pattern BRACE_PARAM = Pattern.compile("\\{([^/{}]+)}");
    private static final Pattern LEADING_BASE_VAR = Pattern.compile("^(\\$\\{[^}]+\\}|\\{\\{[^}]+\\}\\})");

    private HistoryScenarioBuilder() {
    }

    public static ScenarioItem build(String scenarioName, Project project, List<RequestHistoryEntry> entries) {
        return analyze(scenarioName, project, entries, Map.of()).scenario();
    }

    public static ScenarioItem build(String scenarioName, Project project, List<RequestHistoryEntry> entries,
                                     Map<String, HistoryPayload> payloads) {
        return analyze(scenarioName, project, entries, payloads).scenario();
    }

    public static Result analyze(String scenarioName, Project project, List<RequestHistoryEntry> entries,
                                 Map<String, HistoryPayload> payloads) {
        String safeName = scenarioName == null || scenarioName.isBlank() ? "Recorded Scenario" : scenarioName.trim();
        if (entries == null || entries.isEmpty()) {
            return new Result(ScenarioItem.of(safeName), List.of());
        }
        Map<String, HistoryPayload> payloadMap = payloads == null ? Map.of() : payloads;
        List<WorkingStep> steps = new ArrayList<>(entries.size());
        for (RequestHistoryEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            HistoryPayload payload = payloadMap.get(entry.id());
            RequestItem template = resolveRequest(project, entry);
            steps.add(WorkingStep.from(steps.size() + 1, project, entry, template, payload));
        }
        if (steps.isEmpty()) {
            return new Result(ScenarioItem.of(safeName), List.of());
        }

        Set<String> usedVarNames = new LinkedHashSet<>();
        Set<String> boundConsumerTargets = new HashSet<>();
        List<DataBinding> bindings = new ArrayList<>();
        for (int i = 0; i < steps.size() - 1; i++) {
            WorkingStep producer = steps.get(i);
            if (producer.payload == null) {
                continue;
            }
            List<OutputCandidate> candidates = extractCandidates(producer.payload);
            for (OutputCandidate candidate : candidates) {
                List<MatchTarget> rawMatches = new ArrayList<>();
                for (int j = i + 1; j < steps.size(); j++) {
                    WorkingStep consumer = steps.get(j);
                    findMatches(candidate, consumer, j, rawMatches);
                }
                List<MatchTarget> matches = new ArrayList<>();
                for (MatchTarget match : rawMatches) {
                    if (!boundConsumerTargets.contains(match.targetKey())) {
                        matches.add(match);
                    }
                }
                if (matches.isEmpty()) {
                    continue;
                }
                String varName = pickVariableName(producer, candidate, matches, usedVarNames);
                producer.addExtractor(new Extractor(varName, candidate.source(), candidate.expression()));
                for (MatchTarget match : matches) {
                    boundConsumerTargets.add(match.targetKey());
                    applyMatch(steps.get(match.stepIndex()), match, candidate.value(), varName);
                    bindings.add(new DataBinding(producer.id, i, steps.get(match.stepIndex()).id, match.stepIndex(),
                            varName, candidate.source(), candidate.expression(), candidate.value(), match.location()));
                }
            }
        }

        List<Step> builtSteps = new ArrayList<>(steps.size());
        for (WorkingStep step : steps) {
            builtSteps.add(step.build());
        }
        List<Edge> edges = new ArrayList<>();
        for (int i = 1; i < builtSteps.size(); i++) {
            edges.add(Edge.of(builtSteps.get(i - 1).id(), builtSteps.get(i).id()));
        }
        ScenarioItem scenario = new ScenarioItem(null, safeName, List.of(), builtSteps, edges, OnFailure.STOP, null);
        return new Result(scenario, List.copyOf(bindings));
    }

    private static RequestItem resolveRequest(Project project, RequestHistoryEntry entry) {
        if (project == null) {
            return null;
        }
        if (!entry.requestId().isBlank()) {
            Optional<RequestItem> direct = project.findItem(entry.requestId())
                    .filter(RequestItem.class::isInstance)
                    .map(RequestItem.class::cast);
            if (direct.isPresent()) {
                return direct.get();
            }
        }
        List<RequestItem> requests = new ArrayList<>();
        collectRequests(project.items(), requests);
        for (RequestItem req : requests) {
            if (req.method().name().equalsIgnoreCase(entry.method())
                    && req.url().equals(entry.urlTemplate())) {
                return req;
            }
        }
        return null;
    }

    private static void collectRequests(List<ProjectItem> items, List<RequestItem> out) {
        if (items == null) {
            return;
        }
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                out.add(request);
            } else if (item instanceof Folder folder) {
                collectRequests(folder.items(), out);
            }
        }
    }

    private static List<OutputCandidate> extractCandidates(HistoryPayload payload) {
        List<OutputCandidate> raw = new ArrayList<>();
        String body = payload.responseBodySnippet();
        if (body != null && !body.isBlank()) {
            String trimmed = body.strip();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    JsonElement root = JsonParser.parseString(trimmed);
                    collectJsonCandidates(root, "$", "", raw);
                } catch (JsonParseException ignored) {
                }
            }
        }
        for (KeyValue header : payload.responseHeaders()) {
            String name = header.key() == null ? "" : header.key().trim();
            String value = header.value() == null ? "" : header.value().trim();
            if (value.isEmpty() || !TRACKED_RESPONSE_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if ("set-cookie".equalsIgnoreCase(name)) {
                String cookiePair = stripCookieAttributes(value);
                if (!cookiePair.isEmpty()) {
                    raw.add(new OutputCandidate("cookie", "cookie", Extractor.Source.HEADER, name, cookiePair));
                }
                int eq = cookiePair.indexOf('=');
                if (eq > 0 && eq + 1 < cookiePair.length()) {
                    String cookieName = cookiePair.substring(0, eq).trim();
                    String cookieVal = cookiePair.substring(eq + 1).trim();
                    if (!cookieVal.isEmpty()) {
                        raw.add(new OutputCandidate(cookieName, camelName(cookieName), Extractor.Source.HEADER, name,
                                cookieVal));
                    }
                }
            } else if ("authorization".equalsIgnoreCase(name)) {
                raw.add(new OutputCandidate("authorization", "authHeader", Extractor.Source.HEADER, name, value));
                if (value.regionMatches(true, 0, "Bearer ", 0, 7) && value.length() > 7) {
                    String token = value.substring(7).trim();
                    if (!token.isEmpty()) {
                        raw.add(new OutputCandidate("token", "token", Extractor.Source.HEADER, name, token));
                    }
                }
            } else if ("location".equalsIgnoreCase(name)) {
                raw.add(new OutputCandidate("location", "location", Extractor.Source.HEADER, name, value));
            }
        }
        raw.sort((a, b) -> {
            int pa = priorityOf(a);
            int pb = priorityOf(b);
            if (pa != pb) {
                return Integer.compare(pa, pb);
            }
            return Integer.compare(a.expression().length(), b.expression().length());
        });
        Map<String, OutputCandidate> uniqueByValue = new LinkedHashMap<>();
        for (OutputCandidate candidate : raw) {
            uniqueByValue.putIfAbsent(candidate.value(), candidate);
        }
        return List.copyOf(uniqueByValue.values());
    }

    private static int priorityOf(OutputCandidate candidate) {
        String norm = canonicalKey(candidate.fieldKey());
        int idx = PRIORITY_KEY_ORDER.indexOf(norm);
        if (idx >= 0) {
            return idx;
        }
        if (candidate.source() == Extractor.Source.JSON_PATH) {
            return PRIORITY_KEY_ORDER.size();
        }
        return PRIORITY_KEY_ORDER.size() + 1;
    }

    private static void collectJsonCandidates(JsonElement node, String path, String parentKey,
                                              List<OutputCandidate> out) {
        if (node == null || node.isJsonNull()) {
            return;
        }
        if (node.isJsonObject()) {
            JsonObject obj = node.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String key = entry.getKey();
                String childPath = needsBracket(key) ? path + "['" + key + "']" : path + "." + key;
                JsonElement val = entry.getValue();
                if (val != null && val.isJsonPrimitive()) {
                    String text = val.getAsJsonPrimitive().getAsString();
                    if (!text.isBlank()) {
                        String varSuggestion = suggestJsonVarName(key, parentKey);
                        out.add(new OutputCandidate(key, varSuggestion, Extractor.Source.JSON_PATH, childPath, text));
                    }
                } else {
                    collectJsonCandidates(val, childPath, key, out);
                }
            }
        } else if (node.isJsonArray()) {
            JsonArray arr = node.getAsJsonArray();
            if (!arr.isEmpty()) {
                collectJsonCandidates(arr.get(0), path + "[0]", parentKey, out);
            }
        }
    }

    private static boolean needsBracket(String key) {
        return key == null || key.isEmpty() || key.contains(".") || key.contains("[") || key.contains("]");
    }

    private static String suggestJsonVarName(String key, String parentKey) {
        String cleanKey = camelName(key);
        if (cleanKey.isEmpty()) {
            return "value";
        }
        if ("id".equalsIgnoreCase(cleanKey) && parentKey != null && !parentKey.isBlank()
                && !"data".equalsIgnoreCase(parentKey) && !"result".equalsIgnoreCase(parentKey)
                && !"payload".equalsIgnoreCase(parentKey)) {
            return camelName(singular(parentKey) + "_id");
        }
        return cleanKey;
    }

    private static String stripCookieAttributes(String setCookie) {
        int semi = setCookie.indexOf(';');
        return (semi < 0 ? setCookie : setCookie.substring(0, semi)).trim();
    }

    private enum LocationKind {
        URL_PATH, QUERY_PARAM, HEADER, JSON_BODY, FORM_BODY, RAW_BODY
    }

    private record MatchTarget(int stepIndex, LocationKind kind, String keyOrPath, String templatePlaceholder,
                               FieldOverride.ValueType jsonType, boolean bearerToken) {

        String targetKey() {
            return stepIndex + "|" + kind.name() + "|" + (keyOrPath == null ? "" : keyOrPath.toLowerCase(Locale.ROOT));
        }

        String location() {
            return switch (kind) {
                case URL_PATH -> "URL path";
                case QUERY_PARAM -> "Query param '" + keyOrPath + "'";
                case HEADER -> "Header '" + keyOrPath + "'";
                case JSON_BODY -> "Body field " + keyOrPath;
                case FORM_BODY -> "Form field '" + keyOrPath + "'";
                case RAW_BODY -> "Request body";
            };
        }
    }

    private static void findMatches(OutputCandidate candidate, WorkingStep consumer, int stepIndex,
                                    List<MatchTarget> out) {
        String val = candidate.value();
        String baseUrl = consumer.resolvedBaseUrl;
        if (!baseUrl.isBlank()) {
            boolean fullLocation = "location".equalsIgnoreCase(candidate.fieldKey())
                    && (baseUrl.equals(val) || (val.startsWith("/") && baseUrl.endsWith(val)));
            if (fullLocation || containsPathToken(baseUrl, val)) {
                String templateVar = matchingTemplatePathVar(consumer.templateBaseUrl, baseUrl, val);
                if (!isTrivial(val) || keysMatch(candidate.fieldKey(), templateVar)
                        || matchesPrecedingPathResource(baseUrl, val, candidate.fieldKey())) {
                    out.add(new MatchTarget(stepIndex, LocationKind.URL_PATH, "", templateVar,
                            FieldOverride.ValueType.STRING, false));
                }
            }
        }
        for (KeyValue q : consumer.effectiveQuery) {
            if (!q.enabled() || q.key().isBlank()) {
                continue;
            }
            if (val.equals(q.value())) {
                if (!isTrivial(val) || keysMatch(candidate.fieldKey(), q.key())) {
                    String tplVar = templateVarForQuery(consumer.templateQuery, q.key());
                    out.add(new MatchTarget(stepIndex, LocationKind.QUERY_PARAM, q.key(), tplVar,
                            FieldOverride.ValueType.STRING, false));
                }
            }
        }
        for (KeyValue h : consumer.effectiveRequestHeaders) {
            String hName = h.key() == null ? "" : h.key().trim();
            if (hName.isEmpty() || IGNORED_REQUEST_HEADERS.contains(hName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String hVal = h.value() == null ? "" : h.value().trim();
            if (val.equals(hVal)) {
                if (!isTrivial(val) || keysMatch(candidate.fieldKey(), hName)) {
                    out.add(new MatchTarget(stepIndex, LocationKind.HEADER, hName, templatePlaceholderOf(hVal),
                            FieldOverride.ValueType.STRING, false));
                }
            } else if ("authorization".equalsIgnoreCase(hName) && hVal.regionMatches(true, 0, "Bearer ", 0, 7)) {
                String bearer = hVal.substring(7).trim();
                if (val.equals(bearer) && (!isTrivial(val) || keysMatch(candidate.fieldKey(), "token"))) {
                    out.add(new MatchTarget(stepIndex, LocationKind.HEADER, hName, "",
                            FieldOverride.ValueType.STRING, true));
                }
            }
        }
        RequestBody body = consumer.effectiveBody;
        if (body != null) {
            if (body.type() == BodyType.JSON && !body.text().isBlank()) {
                try {
                    JsonElement parsed = JsonParser.parseString(body.text());
                    findJsonBodyMatches(parsed, "$", candidate, consumer.templateBodyRoot, stepIndex, out);
                } catch (JsonParseException ignored) {
                    if (!isTrivial(val) && body.text().contains(val)) {
                        out.add(new MatchTarget(stepIndex, LocationKind.RAW_BODY, "", "", FieldOverride.ValueType.STRING,
                                false));
                    }
                }
            } else if (body.type() == BodyType.FORM) {
                for (KeyValue field : body.form()) {
                    if (field.enabled() && val.equals(field.value())
                            && (!isTrivial(val) || keysMatch(candidate.fieldKey(), field.key()))) {
                        out.add(new MatchTarget(stepIndex, LocationKind.FORM_BODY, field.key(), "",
                                FieldOverride.ValueType.STRING, false));
                    }
                }
            } else if (body.type().isText() && !body.text().isBlank() && !isTrivial(val)
                    && body.text().contains(val)) {
                out.add(new MatchTarget(stepIndex, LocationKind.RAW_BODY, "", "", FieldOverride.ValueType.STRING, false));
            }
        }
    }

    private static void findJsonBodyMatches(JsonElement node, String path, OutputCandidate candidate,
                                            JsonElement templateRoot, int stepIndex, List<MatchTarget> out) {
        if (node == null || node.isJsonNull()) {
            return;
        }
        if (node.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : node.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                String childPath = needsBracket(key) ? path + "['" + key + "']" : path + "." + key;
                JsonElement child = entry.getValue();
                if (child != null && child.isJsonPrimitive()) {
                    JsonPrimitive prim = child.getAsJsonPrimitive();
                    String text = prim.getAsString();
                    if (candidate.value().equals(text)
                            && (!isTrivial(text) || keysMatch(candidate.fieldKey(), key))) {
                        FieldOverride.ValueType vtype = prim.isNumber()
                                ? FieldOverride.ValueType.NUMBER
                                : (prim.isBoolean() ? FieldOverride.ValueType.BOOLEAN : FieldOverride.ValueType.STRING);
                        String tplVar = findTemplateJsonVar(templateRoot, childPath);
                        out.add(new MatchTarget(stepIndex, LocationKind.JSON_BODY, childPath, tplVar, vtype, false));
                    }
                } else {
                    findJsonBodyMatches(child, childPath, candidate, templateRoot, stepIndex, out);
                }
            }
        } else if (node.isJsonArray()) {
            JsonArray arr = node.getAsJsonArray();
            for (int idx = 0; idx < arr.size(); idx++) {
                JsonElement elem = arr.get(idx);
                String childPath = path + "[" + idx + "]";
                if (elem != null && elem.isJsonPrimitive()) {
                    String text = elem.getAsJsonPrimitive().getAsString();
                    if (candidate.value().equals(text) && !isTrivial(text)) {
                        FieldOverride.ValueType vtype = elem.getAsJsonPrimitive().isNumber()
                                ? FieldOverride.ValueType.NUMBER
                                : (elem.getAsJsonPrimitive().isBoolean()
                                        ? FieldOverride.ValueType.BOOLEAN
                                        : FieldOverride.ValueType.STRING);
                        out.add(new MatchTarget(stepIndex, LocationKind.JSON_BODY, childPath, "", vtype, false));
                    }
                } else {
                    findJsonBodyMatches(elem, childPath, candidate, templateRoot, stepIndex, out);
                }
            }
        }
    }

    private static String findTemplateJsonVar(JsonElement templateRoot, String jsonPath) {
        if (templateRoot == null) {
            return "";
        }
        try {
            Optional<JsonElement> el = JsonPath.compile(jsonPath).evaluate(templateRoot);
            if (el.isPresent() && el.get().isJsonPrimitive()) {
                return templatePlaceholderOf(el.get().getAsJsonPrimitive().getAsString());
            }
        } catch (RuntimeException ignored) {
        }
        return "";
    }

    private static String templatePlaceholderOf(String text) {
        if (text == null) {
            return "";
        }
        Matcher m = VAR_PLACEHOLDER.matcher(text.trim());
        if (m.matches()) {
            String name = m.group(1).trim();
            return name.startsWith("$") ? "" : name;
        }
        return "";
    }

    private static String templateVarForQuery(List<KeyValue> templateQuery, String key) {
        for (KeyValue kv : templateQuery) {
            if (kv.enabled() && key.equals(kv.key())) {
                String var = templatePlaceholderOf(kv.value());
                if (!var.isEmpty()) {
                    return var;
                }
            }
        }
        return "";
    }

    private static String matchingTemplatePathVar(String templateUrl, String resolvedUrl, String token) {
        if (templateUrl == null || templateUrl.isBlank()) {
            return "";
        }
        String[] tSegs = pathSegments(templateUrl);
        String[] rSegs = pathSegments(resolvedUrl);
        if (tSegs.length != rSegs.length) {
            return "";
        }
        for (int i = 0; i < rSegs.length; i++) {
            if (token.equals(rSegs[i])) {
                String v = templatePlaceholderOf(tSegs[i]);
                if (!v.isEmpty()) {
                    return v;
                }
                Matcher b = BRACE_PARAM.matcher(tSegs[i]);
                if (b.matches()) {
                    return b.group(1).trim();
                }
            }
        }
        return "";
    }

    private static boolean containsPathToken(String url, String token) {
        for (String seg : pathSegments(url)) {
            if (seg.equals(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesPrecedingPathResource(String url, String token, String fieldKey) {
        String[] segs = pathSegments(url);
        for (int i = 1; i < segs.length; i++) {
            if (token.equals(segs[i])) {
                String noun = canonicalKey(singular(segs[i - 1]));
                String key = canonicalKey(fieldKey);
                return "id".equals(key) || (!noun.isEmpty() && key.startsWith(noun));
            }
        }
        return false;
    }

    private static String[] pathSegments(String url) {
        String withoutQuery = stripQuery(url);
        int scheme = withoutQuery.indexOf("://");
        int pathStart = scheme >= 0 ? withoutQuery.indexOf('/', scheme + 3) : withoutQuery.indexOf('/');
        if (pathStart < 0) {
            return new String[0];
        }
        String path = withoutQuery.substring(pathStart);
        List<String> segs = new ArrayList<>();
        for (String part : path.split("/")) {
            if (!part.isEmpty()) {
                segs.add(part);
            }
        }
        return segs.toArray(String[]::new);
    }

    private static String stripQuery(String url) {
        int q = url == null ? -1 : url.indexOf('?');
        return q < 0 ? (url == null ? "" : url) : url.substring(0, q);
    }

    private static String pickVariableName(WorkingStep producer, OutputCandidate candidate, List<MatchTarget> matches,
                                           Set<String> used) {
        for (MatchTarget match : matches) {
            if (!match.templatePlaceholder().isEmpty() && !used.contains(match.templatePlaceholder())) {
                used.add(match.templatePlaceholder());
                return match.templatePlaceholder();
            }
        }
        String base = candidate.suggestedVar();
        if (base == null || base.isBlank()) {
            base = "step" + producer.stepNumber + "_value";
        }
        if (used.add(base)) {
            return base;
        }
        String prefixed = "step" + producer.stepNumber + "_" + base;
        if (used.add(prefixed)) {
            return prefixed;
        }
        int suffix = 2;
        while (!used.add(prefixed + "_" + suffix)) {
            suffix++;
        }
        return prefixed + "_" + suffix;
    }

    private static void applyMatch(WorkingStep consumer, MatchTarget match, String matchedValue, String varName) {
        String placeholder = "${" + varName + "}";
        switch (match.kind()) {
            case URL_PATH -> consumer.replaceUrlValue(matchedValue, placeholder, varName);
            case QUERY_PARAM -> consumer.setQueryVar(match.keyOrPath(), placeholder);
            case HEADER -> consumer.setHeaderVar(match.keyOrPath(),
                    match.bearerToken() ? "Bearer " + placeholder : placeholder);
            case JSON_BODY -> consumer.addJsonBodyFieldOverride(match.keyOrPath(), match.jsonType(), placeholder);
            case FORM_BODY, RAW_BODY -> consumer.replaceRawBodyToken(matchedValue, placeholder);
        }
    }

    private static boolean isTrivial(String value) {
        if (value == null) {
            return true;
        }
        String norm = value.trim().toLowerCase(Locale.ROOT);
        return norm.length() < 4 || TRIVIAL_LITERALS.contains(norm);
    }

    private static boolean keysMatch(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        String ca = canonicalKey(a);
        String cb = canonicalKey(b);
        return ca.equals(cb) || ca.endsWith(cb) || cb.endsWith(ca);
    }

    private static String canonicalKey(String raw) {
        return raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String camelName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String[] parts = raw.trim().split("[^A-Za-z0-9]+");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (out.isEmpty()) {
                out.append(Character.toLowerCase(part.charAt(0))).append(part.substring(1));
            } else {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return out.toString();
    }

    private static String singular(String word) {
        if (word == null) {
            return "";
        }
        String w = word.trim();
        if (w.endsWith("ies") && w.length() > 4) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.endsWith("s") && !w.endsWith("ss") && w.length() > 3) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    private static final class WorkingStep {

        private final String id = UUID.randomUUID().toString();
        private final int stepNumber;
        private final String requestId;
        private final String name;
        private final HistoryPayload payload;
        private final String templateBaseUrl;
        private final List<KeyValue> templateQuery;
        private final JsonElement templateBodyRoot;
        private final String resolvedBaseUrl;
        private final List<KeyValue> effectiveQuery = new ArrayList<>();
        private final Map<String, KeyValue> queryOverrides = new LinkedHashMap<>();
        private final List<KeyValue> effectiveRequestHeaders = new ArrayList<>();
        private final Map<String, KeyValue> headerOverrides = new LinkedHashMap<>();
        private final RequestBody effectiveBody;
        private final Map<String, FieldOverride> jsonPatchOverrides = new LinkedHashMap<>();
        private String bodyReplacementText;
        private String urlOverride = "";
        private final Step snapshot;
        private final List<Extractor> extractors = new ArrayList<>();
        private final List<Assertion> assertions = new ArrayList<>();

        private WorkingStep(int stepNumber, String requestId, String name, HistoryPayload payload,
                            String templateBaseUrl, List<KeyValue> templateQuery, JsonElement templateBodyRoot,
                            String resolvedBaseUrl, RequestBody effectiveBody, Step snapshot) {
            this.stepNumber = stepNumber;
            this.requestId = requestId;
            this.name = name;
            this.payload = payload;
            this.templateBaseUrl = templateBaseUrl;
            this.templateQuery = templateQuery;
            this.templateBodyRoot = templateBodyRoot;
            this.resolvedBaseUrl = resolvedBaseUrl;
            this.effectiveBody = effectiveBody;
            this.snapshot = snapshot;
        }

        static WorkingStep from(int stepNumber, Project project, RequestHistoryEntry entry, RequestItem template,
                                HistoryPayload payload) {
            String requestId = template != null ? template.id() : entry.requestId();
            String name = !entry.requestName().isBlank()
                    ? entry.requestName()
                    : (template != null && !template.name().isBlank()
                            ? template.name()
                            : (entry.method() + " " + entry.urlTemplate()).trim());
            String tplUrl = template != null ? template.url() : entry.urlTemplate();
            String tplBase = stripQuery(tplUrl);
            List<KeyValue> tplQuery = template != null ? template.query() : parseQueryString(tplUrl);

            String rawResolvedUrl = payload != null && !payload.resolvedUrl().isBlank() ? payload.resolvedUrl() : tplUrl;
            String resBase = stripQuery(rawResolvedUrl);
            JsonElement tplBodyJson = null;
            if (template != null && template.body().type() == BodyType.JSON && !template.body().text().isBlank()) {
                try {
                    tplBodyJson = JsonParser.parseString(template.body().text());
                } catch (JsonParseException ignored) {
                }
            }
            RequestBody effBody = payload != null ? payload.requestBody()
                    : (template != null ? template.body() : RequestBody.none());
            Step snapshot = ScenarioEdit.snapshotStep(project, requestId, name);
            WorkingStep ws = new WorkingStep(stepNumber, requestId, name, payload, tplBase, tplQuery, tplBodyJson,
                    resBase, effBody, snapshot);
            if (payload != null) {
                ws.effectiveRequestHeaders.addAll(payload.requestHeaders());
                List<KeyValue> resQuery = parseQueryString(rawResolvedUrl);
                if (!resQuery.isEmpty()) {
                    ws.effectiveQuery.addAll(resQuery);
                } else {
                    ws.effectiveQuery.addAll(tplQuery);
                }
                if (template != null && payload.requestBody().type().isText()
                        && !Objects.equals(template.body().text(), payload.requestBody().text())
                        && !payload.requestBody().text().isBlank()) {
                    ws.bodyReplacementText = payload.requestBody().text();
                }
            } else if (template != null) {
                ws.effectiveQuery.addAll(template.query());
                ws.effectiveRequestHeaders.addAll(template.headers());
            }
            int expectedStatus = payload != null && payload.status() > 0 ? payload.status() : entry.status();
            if (expectedStatus > 0) {
                ws.assertions.add(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS,
                        String.valueOf(expectedStatus)));
            }
            return ws;
        }

        void addExtractor(Extractor extractor) {
            extractors.add(extractor);
        }

        void replaceUrlValue(String matchedValue, String placeholder, String varName) {
            if (matchedValue == null || matchedValue.isEmpty()) {
                return;
            }
            if (!templateBaseUrl.isBlank()) {
                String[] tSegs = pathSegments(templateBaseUrl);
                String[] rSegs = pathSegments(resolvedBaseUrl);
                if (tSegs.length == rSegs.length) {
                    for (int i = 0; i < rSegs.length; i++) {
                        if (matchedValue.equals(rSegs[i]) && templatePlaceholderOf(tSegs[i]).equals(varName)) {
                            return;
                        }
                    }
                }
            }
            String base = !urlOverride.isBlank() ? urlOverride : (templateBaseUrl.isBlank() ? resolvedBaseUrl : resolvedBaseUrl);
            if (base.equals(matchedValue)) {
                urlOverride = placeholder;
                return;
            }
            if (matchedValue.startsWith("/") && base.endsWith(matchedValue)) {
                String leading = leadingBaseVar(templateBaseUrl);
                urlOverride = (!leading.isEmpty() ? leading : base.substring(0, base.length() - matchedValue.length()))
                        + placeholder;
                return;
            }
            String replaced = replaceMatchingPathSegments(base, matchedValue, placeholder);
            String leading = leadingBaseVar(templateBaseUrl);
            if (!leading.isEmpty() && !replaced.startsWith(leading)) {
                String pathOnly = pathPart(replaced);
                if (!pathOnly.isEmpty()) {
                    replaced = leading + pathOnly;
                }
            }
            if (!replaced.equals(templateBaseUrl)) {
                urlOverride = replaced;
            }
        }

        private static String replaceMatchingPathSegments(String url, String token, String placeholder) {
            int scheme = url.indexOf("://");
            int pathStart = scheme >= 0 ? url.indexOf('/', scheme + 3) : url.indexOf('/');
            if (pathStart < 0) {
                return url;
            }
            String origin = url.substring(0, pathStart);
            String path = url.substring(pathStart);
            String[] parts = path.split("/", -1);
            StringBuilder rebuilt = new StringBuilder(origin);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    rebuilt.append('/');
                }
                rebuilt.append(parts[i].equals(token) ? placeholder : parts[i]);
            }
            return rebuilt.toString();
        }

        private static String pathPart(String url) {
            int scheme = url.indexOf("://");
            int pathStart = scheme >= 0 ? url.indexOf('/', scheme + 3) : url.indexOf('/');
            return pathStart >= 0 ? url.substring(pathStart) : "";
        }

        private static String leadingBaseVar(String tpl) {
            if (tpl == null) {
                return "";
            }
            Matcher m = LEADING_BASE_VAR.matcher(tpl.trim());
            return m.find() ? m.group(1) : "";
        }

        void setQueryVar(String key, String placeholder) {
            String tplVar = templateVarForQuery(templateQuery, key);
            if (!tplVar.isEmpty() && placeholder.equals("${" + tplVar + "}")) {
                return;
            }
            queryOverrides.put(key, KeyValue.of(key, placeholder));
        }

        void setHeaderVar(String name, String valueWithPlaceholder) {
            headerOverrides.put(name.toLowerCase(Locale.ROOT), KeyValue.of(name, valueWithPlaceholder));
        }

        void addJsonBodyFieldOverride(String jsonPath, FieldOverride.ValueType type, String placeholder) {
            if (templateBodyRoot != null) {
                jsonPatchOverrides.put(jsonPath, FieldOverride.of(jsonPath, type, placeholder));
            } else if (effectiveBody != null && !effectiveBody.text().isBlank()) {
                String current = bodyReplacementText != null ? bodyReplacementText : effectiveBody.text();
                bodyReplacementText = BodyOverrides.patchText(current,
                        List.of(FieldOverride.of(jsonPath, type, placeholder)));
            }
        }

        void replaceRawBodyToken(String rawValue, String placeholder) {
            if (effectiveBody != null && !effectiveBody.text().isBlank()) {
                String current = bodyReplacementText != null ? bodyReplacementText : effectiveBody.text();
                bodyReplacementText = current.replace(rawValue, placeholder);
            }
        }

        Step build() {
            BodyOverride bodyOverride = snapshot.bodyOverride();
            if (!jsonPatchOverrides.isEmpty()) {
                bodyOverride = BodyOverride.patch(List.copyOf(jsonPatchOverrides.values()));
            } else if (bodyReplacementText != null) {
                bodyOverride = BodyOverride.replace(bodyReplacementText);
            }
            List<KeyValue> mergedHeaders = mergeKeyValues(snapshot.headers(), headerOverrides.values());
            List<KeyValue> mergedQuery = mergeKeyValues(snapshot.query(), queryOverrides.values());
            String finalUrl = !urlOverride.isBlank() ? urlOverride : snapshot.urlOverride();
            return new Step(id, requestId, name, List.copyOf(extractors), List.copyOf(assertions),
                    mergedHeaders, mergedQuery, finalUrl, 0, null, 0,
                    0, bodyOverride, snapshot.auth());
        }

        private static List<KeyValue> mergeKeyValues(List<KeyValue> base, java.util.Collection<KeyValue> overrides) {
            Map<String, KeyValue> merged = new LinkedHashMap<>();
            for (KeyValue entry : base) {
                merged.put(entry.key().toLowerCase(Locale.ROOT), entry);
            }
            for (KeyValue entry : overrides) {
                merged.put(entry.key().toLowerCase(Locale.ROOT), entry);
            }
            return List.copyOf(merged.values());
        }

        private static List<KeyValue> parseQueryString(String url) {
            if (url == null) {
                return List.of();
            }
            int q = url.indexOf('?');
            if (q < 0 || q + 1 >= url.length()) {
                return List.of();
            }
            List<KeyValue> result = new ArrayList<>();
            String raw = url.substring(q + 1);
            for (String part : raw.split("&")) {
                if (part.isEmpty()) {
                    continue;
                }
                int eq = part.indexOf('=');
                String k = eq < 0 ? decode(part) : decode(part.substring(0, eq));
                String v = eq < 0 ? "" : decode(part.substring(eq + 1));
                if (!k.isEmpty()) {
                    result.add(KeyValue.of(k, v));
                }
            }
            return result;
        }

        private static String decode(String text) {
            try {
                return URLDecoder.decode(text, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException error) {
                return text;
            }
        }
    }
}
