package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import io.github.itech_mm.apiro.service.workspace.RequestDetails;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ShowRequestTool implements McpTool {

    private static final int MAX_SHAPE_DEPTH = 5;
    private static final int MAX_SHAPE_FIELDS = 80;

    @Override
    public String name() {
        return "apiro_show_request";
    }

    @Override
    public String title() {
        return "Show Request";
    }

    @Override
    public String description() {
        return "Show a request's method, URL template, headers, query, auth type, body, referenced variables, matching mock rule responses, and latest history response example with inferred JSON field paths and types (secret values hidden).";
    }

    @Override
    public Level level() {
        return Level.INSPECT;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("requestId", Schemas.string("Stable request id from apiro_list_requests."));
        props.add("environment", Schemas.string("Optional environment name or id for variable lookup."));
        return Schemas.object(props, List.of("project", "requestId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Request id."));
        props.add("method", Schemas.string("HTTP method."));
        props.add("url", Schemas.string("URL template."));
        props.add("headers", Schemas.array("Request headers with secrets redacted."));
        props.add("query", Schemas.array("Query parameters with secrets redacted."));
        props.add("variables", Schemas.array("Referenced variables and sources."));
        props.add("mockResponses", Schemas.array("Matching mock rule responses and inferred JSON fields."));
        props.add("lastResponseExample", Schemas.openObject(new JsonObject()));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        String projectName = Schemas.str(args, "project");
        String requestId = Schemas.str(args, "requestId");
        String envRef = Schemas.str(args, "environment");

        ToolContext.OpenedProject opened = context.openProject(projectName);
        Project project = opened.opened().project();
        ProjectLookup.Found found = context.workspace().findRequest(project, requestId);
        RequestItem requestItem = found.request();
        Environment env = envRef == null ? null : context.workspace().findEnvironment(project, envRef);
        RequestDetails details = context.workspace().requestDetails(project, found, env);
        Redactor redactor = opened.redactor();
        int cap = context.policyContext().outputBytes();
        boolean suppressBodies = context.policyContext().suppressBodiesFor(opened.name());

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("id", details.id());
        root.addProperty("path", details.request());
        root.addProperty("method", details.method());
        root.addProperty("url", redactor.redactUrl(details.url()));

        JsonArray query = new JsonArray();
        for (RequestDetails.Entry entry : details.query()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name());
            obj.addProperty("value", redactor.redactValue(entry.name(), entry.value()));
            obj.addProperty("enabled", entry.enabled());
            query.add(obj);
        }
        root.add("query", query);

        JsonArray headers = new JsonArray();
        for (RequestDetails.Entry entry : details.headers()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name());
            obj.addProperty("value", redactor.redactHeader(entry.name(), entry.value()));
            obj.addProperty("enabled", entry.enabled());
            headers.add(obj);
        }
        root.add("headers", headers);

        JsonObject auth = new JsonObject();
        auth.addProperty("type", details.auth().type());
        auth.addProperty("from", details.auth().from());
        root.add("auth", auth);

        JsonObject body = new JsonObject();
        body.addProperty("type", details.body().type());
        if (details.body().contentType() != null) {
            body.addProperty("contentType", details.body().contentType());
        }
        if (details.body().text() != null) {
            String redacted = redactor.redactBodyText(details.body().text());
            boolean truncated = redacted.getBytes(StandardCharsets.UTF_8).length > cap;
            body.addProperty("text", truncated ? truncateUtf8(redacted, cap) : redacted);
            body.addProperty("truncated", truncated);
        }
        root.add("body", body);

        JsonArray vars = new JsonArray();
        for (RequestDetails.Used used : details.variables()) {
            JsonObject v = new JsonObject();
            v.addProperty("name", used.name());
            v.addProperty("from", used.from());
            v.addProperty("secret", used.secret());
            v.addProperty("missing", "missing".equals(used.from()));
            if (!used.secret() && used.value() != null) {
                v.addProperty("value", redactor.redactText(used.value()));
            }
            vars.add(v);
        }
        root.add("variables", vars);

        JsonArray mockResponses = buildMockResponses(project, requestItem, details.url(), redactor, cap, suppressBodies);
        root.add("mockResponses", mockResponses);

        JsonObject lastExample = buildLastResponseExample(opened, project, requestItem.id(), redactor, cap, suppressBodies);
        if (lastExample != null) {
            root.add("lastResponseExample", lastExample);
        }

        String text = details.method() + " " + redactor.redactUrl(details.url()) + " (" + details.request() + ", "
                + details.variables().size() + " variable(s), "
                + mockResponses.size() + " mock response(s)"
                + (lastExample != null ? ", 1 history example" : "") + ")";
        return ToolResult.ok(text, root);
    }

    private static JsonArray buildMockResponses(
            Project project, RequestItem request, String detailsUrl, Redactor redactor, int cap, boolean suppressBodies) {
        JsonArray out = new JsonArray();
        List<MockRule> rules = new ArrayList<>();
        for (MockRule rule : project.mocks()) {
            if (ruleMatchesRequest(rule, request, detailsUrl)) {
                rules.add(rule);
            }
        }
        rules.sort(Comparator.comparingInt(MockRule::priority).reversed());
        for (MockRule rule : rules) {
            for (MockResponse response : rule.responses()) {
                JsonObject item = new JsonObject();
                item.addProperty("ruleId", rule.id());
                item.addProperty("ruleName", rule.name());
                item.addProperty("enabled", rule.enabled());
                item.addProperty("source", rule.source().name());
                item.addProperty("priority", rule.priority());
                if (rule.match().method() != null) {
                    item.addProperty("method", rule.match().method().name());
                }
                item.addProperty("path", rule.match().path());
                item.addProperty("status", response.status());
                item.add("headers", redactHeaders(response.headers(), redactor));
                appendResponseBodyAndShape(item, response.body(), redactor, cap, suppressBodies);
                out.add(item);
            }
        }
        return out;
    }

    private static JsonObject buildLastResponseExample(
            ToolContext.OpenedProject opened, Project project, String requestId, Redactor redactor, int cap,
            boolean suppressBodies) {
        List<RequestHistoryEntry> entries = RequestHistoryStore.load(opened.file(), project.id());
        if (entries.isEmpty()) {
            return null;
        }
        Map<String, HistoryPayload> payloads = RequestHistoryPayloadStore.load(opened.file(), project.id());
        if (payloads.isEmpty()) {
            return null;
        }
        List<RequestHistoryEntry> matching = entries.stream()
                .filter(entry -> requestId.equals(entry.requestId()))
                .filter(entry -> {
                    HistoryPayload payload = payloads.get(entry.id());
                    return payload != null && payload.responseBodySnippet() != null && !payload.responseBodySnippet().isBlank();
                })
                .sorted(Comparator.comparingLong(RequestHistoryEntry::sentAtMillis).reversed())
                .toList();
        if (matching.isEmpty()) {
            return null;
        }
        RequestHistoryEntry chosen = matching.stream()
                .filter(entry -> entry.status() >= 200 && entry.status() < 300)
                .findFirst()
                .orElse(matching.get(0));
        HistoryPayload payload = payloads.get(chosen.id());
        JsonObject example = new JsonObject();
        example.addProperty("entryId", chosen.id());
        example.addProperty("status", chosen.status());
        example.addProperty("environment", chosen.environmentName());
        example.addProperty("sentAtMillis", chosen.sentAtMillis());
        example.addProperty("mocked", chosen.mocked());
        if (!chosen.mockRuleName().isBlank()) {
            example.addProperty("mockRuleName", chosen.mockRuleName());
        }
        example.add("headers", redactHeaders(payload.responseHeaders(), redactor));
        appendResponseBodyAndShape(example, payload.responseBodySnippet(), redactor, cap, suppressBodies);
        return example;
    }

    private static void appendResponseBodyAndShape(
            JsonObject target, String rawBody, Redactor redactor, int cap, boolean suppressBodies) {
        String safeRaw = rawBody == null ? "" : rawBody;
        if (suppressBodies) {
            target.addProperty("bodySuppressed", true);
            target.addProperty("bodyTruncated", false);
        } else {
            OutputSupport.SliceResult sliced = OutputSupport.shape(safeRaw, null, cap, redactor);
            target.addProperty("body", sliced.text());
            target.addProperty("bodyTruncated", sliced.truncated());
        }
        JsonArray fields = extractJsonFields(safeRaw);
        if (!fields.isEmpty()) {
            target.add("fields", fields);
        }
    }

    private static JsonArray redactHeaders(List<KeyValue> headers, Redactor redactor) {
        JsonArray out = new JsonArray();
        if (headers == null) {
            return out;
        }
        for (KeyValue header : headers) {
            if (!header.enabled()) {
                continue;
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("name", header.key());
            obj.addProperty("value", redactor.redactHeader(header.key(), header.value()));
            out.add(obj);
        }
        return out;
    }

    private static boolean ruleMatchesRequest(MockRule rule, RequestItem request, String detailsUrl) {
        if (rule == null) {
            return false;
        }
        String reqEndpointId = request.manifestEndpointId();
        if (reqEndpointId != null && !reqEndpointId.isBlank() && reqEndpointId.equals(rule.endpointId())) {
            return true;
        }
        if (rule.match().method() != null && rule.match().method() != request.method()) {
            return false;
        }
        String mockPath = normalizePath(rule.match().path());
        if (mockPath.isEmpty()) {
            return false;
        }
        String templatePath = normalizePath(request.url());
        String resolvedPath = normalizePath(detailsUrl);
        return pathsMatch(mockPath, templatePath) || (!resolvedPath.equals(templatePath) && pathsMatch(mockPath, resolvedPath));
    }

    private static String normalizePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String value = raw.trim();
        int queryIdx = value.indexOf('?');
        if (queryIdx >= 0) {
            value = value.substring(0, queryIdx);
        }
        int hashIdx = value.indexOf('#');
        if (hashIdx >= 0) {
            value = value.substring(0, hashIdx);
        }
        int schemeIdx = value.indexOf("://");
        if (schemeIdx >= 0) {
            int slashAfterHost = value.indexOf('/', schemeIdx + 3);
            value = slashAfterHost >= 0 ? value.substring(slashAfterHost) : "/";
        } else {
            while (value.startsWith("${")) {
                int close = value.indexOf('}');
                if (close < 0) {
                    break;
                }
                value = value.substring(close + 1);
            }
        }
        if (value.isBlank()) {
            return "/";
        }
        if (!value.startsWith("/")) {
            value = "/" + value;
        }
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static boolean pathsMatch(String mockPath, String requestPath) {
        if (requestPath.isEmpty()) {
            return false;
        }
        String[] pattern = splitSegments(mockPath);
        String[] actual = splitSegments(requestPath);
        if (matchesSegments(pattern, actual)) {
            return true;
        }
        if (pattern.length > actual.length && actual.length > 0) {
            int offset = pattern.length - actual.length;
            String[] suffix = new String[actual.length];
            System.arraycopy(pattern, offset, suffix, 0, actual.length);
            return matchesSegments(suffix, actual);
        }
        if (actual.length > pattern.length && pattern.length > 0) {
            int offset = actual.length - pattern.length;
            String[] suffix = new String[pattern.length];
            System.arraycopy(actual, offset, suffix, 0, pattern.length);
            return matchesSegments(pattern, suffix);
        }
        return false;
    }

    private static String[] splitSegments(String path) {
        if (path.equals("/")) {
            return new String[0];
        }
        String trimmed = path.startsWith("/") ? path.substring(1) : path;
        return trimmed.split("/");
    }

    private static boolean matchesSegments(String[] pattern, String[] actual) {
        for (int i = 0; i < pattern.length; i++) {
            String p = pattern[i];
            if (p.equals("**") && i == pattern.length - 1) {
                return true;
            }
            if (i >= actual.length) {
                return false;
            }
            if (!isWildcard(p) && !isWildcard(actual[i]) && !p.equals(actual[i])) {
                return false;
            }
        }
        return pattern.length == actual.length;
    }

    private static boolean isWildcard(String segment) {
        return segment.equals("*")
                || (segment.startsWith("{") && segment.endsWith("}"))
                || (segment.startsWith("${") && segment.endsWith("}"))
                || (segment.startsWith(":") && segment.length() > 1);
    }

    private static JsonArray extractJsonFields(String raw) {
        JsonArray fields = new JsonArray();
        if (raw == null || raw.isBlank()) {
            return fields;
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(raw);
        } catch (JsonParseException | IllegalStateException ignored) {
            return fields;
        }
        Map<String, String> collected = new LinkedHashMap<>();
        collectFields(parsed, "$", 0, collected);
        for (Map.Entry<String, String> entry : collected.entrySet()) {
            JsonObject field = new JsonObject();
            field.addProperty("path", entry.getKey());
            field.addProperty("type", entry.getValue());
            fields.add(field);
        }
        return fields;
    }

    private static void collectFields(JsonElement element, String path, int depth, Map<String, String> out) {
        if (element == null || out.size() >= MAX_SHAPE_FIELDS || depth > MAX_SHAPE_DEPTH) {
            return;
        }
        if (element.isJsonObject()) {
            if (!path.equals("$")) {
                out.putIfAbsent(path, "object");
            }
            if (depth == MAX_SHAPE_DEPTH) {
                return;
            }
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (out.size() >= MAX_SHAPE_FIELDS) {
                    return;
                }
                String nextPath = path + "." + formatKey(entry.getKey());
                collectFields(entry.getValue(), nextPath, depth + 1, out);
            }
            return;
        }
        if (element.isJsonArray()) {
            out.putIfAbsent(path, "array");
            JsonArray array = element.getAsJsonArray();
            if (!array.isEmpty() && depth < MAX_SHAPE_DEPTH) {
                collectFields(array.get(0), path + "[0]", depth + 1, out);
            }
            return;
        }
        if (element.isJsonNull()) {
            out.putIfAbsent(path, "null");
            return;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                out.putIfAbsent(path, "boolean");
            } else if (primitive.isNumber()) {
                out.putIfAbsent(path, "number");
            } else {
                out.putIfAbsent(path, "string");
            }
        }
    }

    private static String formatKey(String key) {
        if (key.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            return key;
        }
        return "['" + key.replace("'", "\'") + "']";
    }

    private static String truncateUtf8(String text, int maxBytes) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) {
            return text;
        }
        int end = maxBytes;
        while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
            end--;
        }
        return new String(bytes, 0, end, StandardCharsets.UTF_8);
    }
}
