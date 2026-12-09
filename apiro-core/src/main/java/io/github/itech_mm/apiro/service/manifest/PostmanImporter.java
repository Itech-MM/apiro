package io.github.itech_mm.apiro.service.manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PostmanImporter {

    private static final Pattern POSTMAN_VAR = Pattern.compile("\\{\\{\\s*([^}]+?)\\s*}}");
    private static final Pattern COLON_PARAM = Pattern.compile("(?<=/):([A-Za-z0-9_\\-]+)");
    private static final Pattern BRACE_PARAM = Pattern.compile("\\{([^/{}]+)}");
    private static final int MAX_JSON_DEPTH = 5;

    private PostmanImporter() {
    }

    public static boolean supports(JsonObject root) {
        if (root == null || !root.has("item") || !root.get("item").isJsonArray()) {
            return false;
        }
        JsonObject info = objectProp(root, "info");
        if (info == null) {
            return false;
        }
        String schema = stringProp(info, "schema");
        return schema.contains("getpostman.com") || info.has("_postman_id") || info.has("name");
    }

    public static ManifestDocument convertDocument(JsonObject root) {
        if (!supports(root)) {
            throw new ManifestException("Input is not a Postman Collection v2.x document");
        }
        JsonObject info = objectProp(root, "info");
        String collectionName = info == null ? "" : stringProp(info, "name");
        if (collectionName.isEmpty()) {
            collectionName = "Postman";
        }

        JsonObject manifest = new JsonObject();
        manifest.addProperty("manifestVersion", 1);
        manifest.addProperty("source", "postman");

        JsonObject generator = new JsonObject();
        generator.addProperty("name", "postman");
        manifest.add("generator", generator);

        JsonObject application = new JsonObject();
        application.addProperty("name", collectionName);
        manifest.add("application", application);
        manifest.add("schemas", new JsonObject());

        JsonArray endpointsOut = new JsonArray();
        Set<String> usedIds = new LinkedHashSet<>();
        walkItems(arrayProp(root, "item"), "", collectionName, endpointsOut, usedIds);
        manifest.add("endpoints", endpointsOut);
        return ManifestReader.readApiroDocument(manifest);
    }

    private static void walkItems(JsonArray items, String folderPrefix, String fallbackGroup, JsonArray endpointsOut,
                                  Set<String> usedIds) {
        if (items == null) {
            return;
        }
        for (JsonElement el : items) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject item = el.getAsJsonObject();
            String name = stringProp(item, "name");
            if (item.has("item") && item.get("item").isJsonArray()) {
                String nextFolder = name.isEmpty() ? folderPrefix
                        : (folderPrefix.isEmpty() ? name : folderPrefix + " / " + name);
                walkItems(item.getAsJsonArray("item"), nextFolder, fallbackGroup, endpointsOut, usedIds);
                continue;
            }
            if (item.has("request") && item.get("request").isJsonObject()) {
                String group = folderPrefix.isEmpty() ? fallbackGroup : folderPrefix;
                JsonObject endpoint = convertItem(item, group, usedIds);
                if (endpoint != null) {
                    endpointsOut.add(endpoint);
                }
            }
        }
    }

    private static JsonObject convertItem(JsonObject item, String group, Set<String> usedIds) {
        JsonObject req = objectProp(item, "request");
        if (req == null) {
            return null;
        }
        String rawMethod = stringProp(req, "method").toUpperCase(Locale.ROOT);
        if (rawMethod.isEmpty()) {
            rawMethod = "GET";
        }
        String name = stringProp(item, "name");

        ParsedUrl parsedUrl = parseUrl(req.get("url"));
        String path = normalizePath(parsedUrl.path());

        String baseId = rawMethod + " " + path;
        String id = baseId;
        int suffix = 2;
        while (!usedIds.add(id)) {
            id = baseId + "#" + suffix++;
        }

        JsonObject endpoint = new JsonObject();
        endpoint.addProperty("id", id);
        endpoint.addProperty("method", rawMethod);
        endpoint.addProperty("path", path);
        endpoint.addProperty("group", group);
        endpoint.addProperty("name", name.isEmpty() ? rawMethod + " " + path : name);

        JsonArray paramsOut = new JsonArray();
        Set<String> seenPathParams = new LinkedHashSet<>();
        Matcher pathMatcher = BRACE_PARAM.matcher(path);
        while (pathMatcher.find()) {
            String paramName = pathMatcher.group(1);
            if (seenPathParams.add(paramName)) {
                JsonObject p = new JsonObject();
                p.addProperty("name", paramName);
                p.addProperty("in", "path");
                p.addProperty("required", true);
                p.add("schema", stringSchema());
                paramsOut.add(p);
            }
        }
        for (Map.Entry<String, String> q : parsedUrl.query()) {
            JsonObject p = new JsonObject();
            p.addProperty("name", q.getKey());
            p.addProperty("in", "query");
            if (!q.getValue().isEmpty()) {
                p.addProperty("defaultValue", q.getValue());
            }
            p.add("schema", stringSchema());
            paramsOut.add(p);
        }

        String headerContentType = "";
        JsonArray headersArr = arrayProp(req, "header");
        if (headersArr != null) {
            for (JsonElement hEl : headersArr) {
                if (!hEl.isJsonObject()) {
                    continue;
                }
                JsonObject hObj = hEl.getAsJsonObject();
                if (boolProp(hObj, "disabled")) {
                    continue;
                }
                String key = replaceVars(stringProp(hObj, "key"));
                String val = replaceVars(stringProp(hObj, "value"));
                if (key.isEmpty()) {
                    continue;
                }
                if ("Content-Type".equalsIgnoreCase(key)) {
                    headerContentType = val;
                    continue;
                }
                JsonObject p = new JsonObject();
                p.addProperty("name", key);
                p.addProperty("in", "header");
                if (!val.isEmpty()) {
                    p.addProperty("defaultValue", val);
                }
                p.add("schema", stringSchema());
                paramsOut.add(p);
            }
        }

        JsonObject bodyOut = convertBody(objectProp(req, "body"), headerContentType, paramsOut);
        endpoint.add("parameters", paramsOut);
        if (bodyOut != null) {
            endpoint.add("body", bodyOut);
        }

        JsonObject securityOut = convertAuth(objectProp(req, "auth"));
        if (securityOut != null) {
            endpoint.add("security", securityOut);
        }

        JsonArray responsesOut = convertSavedResponses(arrayProp(item, "response"));
        if (!responsesOut.isEmpty()) {
            endpoint.add("responses", responsesOut);
        }
        return endpoint;
    }

    private static JsonObject convertBody(JsonObject bodyObj, String headerContentType, JsonArray paramsOut) {
        if (bodyObj == null) {
            return null;
        }
        String mode = stringProp(bodyObj, "mode").toLowerCase(Locale.ROOT);
        return switch (mode) {
            case "urlencoded" -> {
                JsonArray formArr = arrayProp(bodyObj, "urlencoded");
                if (formArr != null) {
                    for (JsonElement fEl : formArr) {
                        if (!fEl.isJsonObject()) {
                            continue;
                        }
                        JsonObject fObj = fEl.getAsJsonObject();
                        if (boolProp(fObj, "disabled")) {
                            continue;
                        }
                        String key = replaceVars(stringProp(fObj, "key"));
                        if (key.isEmpty()) {
                            continue;
                        }
                        JsonObject p = new JsonObject();
                        p.addProperty("name", key);
                        p.addProperty("in", "form");
                        String val = replaceVars(stringProp(fObj, "value"));
                        if (!val.isEmpty()) {
                            p.addProperty("defaultValue", val);
                        }
                        p.add("schema", stringSchema());
                        paramsOut.add(p);
                    }
                }
                JsonObject out = new JsonObject();
                out.addProperty("contentType", "application/x-www-form-urlencoded");
                yield out;
            }
            case "formdata" -> {
                JsonArray partArr = arrayProp(bodyObj, "formdata");
                if (partArr != null) {
                    for (JsonElement pEl : partArr) {
                        if (!pEl.isJsonObject()) {
                            continue;
                        }
                        JsonObject pObj = pEl.getAsJsonObject();
                        if (boolProp(pObj, "disabled")) {
                            continue;
                        }
                        String key = replaceVars(stringProp(pObj, "key"));
                        if (key.isEmpty()) {
                            continue;
                        }
                        boolean file = "file".equalsIgnoreCase(stringProp(pObj, "type"));
                        JsonObject p = new JsonObject();
                        p.addProperty("name", key);
                        p.addProperty("in", "part");
                        if (!file) {
                            String val = replaceVars(stringProp(pObj, "value"));
                            if (!val.isEmpty()) {
                                p.addProperty("defaultValue", val);
                            }
                            p.add("schema", stringSchema());
                        } else {
                            JsonObject fs = new JsonObject();
                            fs.addProperty("type", "file");
                            p.add("schema", fs);
                        }
                        paramsOut.add(p);
                    }
                }
                JsonObject out = new JsonObject();
                out.addProperty("contentType", "multipart/form-data");
                yield out;
            }
            case "raw" -> {
                String raw = replaceVars(stringProp(bodyObj, "raw"));
                String lang = stringProp(objectProp(objectProp(bodyObj, "options"), "raw"), "language")
                        .toLowerCase(Locale.ROOT);
                String ct = !headerContentType.isEmpty() ? headerContentType : switch (lang) {
                    case "json" -> "application/json";
                    case "xml" -> "application/xml";
                    case "html" -> "text/html";
                    default -> raw.stripLeading().startsWith("{") || raw.stripLeading().startsWith("[")
                            ? "application/json"
                            : "text/plain";
                };
                JsonObject out = new JsonObject();
                out.addProperty("contentType", ct);
                if (ct.toLowerCase(Locale.ROOT).contains("json")) {
                    try {
                        JsonElement parsed = JsonParser.parseString(raw);
                        out.add("schema", inferSchema(parsed, 0));
                    } catch (JsonParseException error) {
                        out.add("schema", anySchema());
                    }
                } else {
                    JsonObject s = new JsonObject();
                    s.addProperty("type", "string");
                    if (!raw.isEmpty()) {
                        s.addProperty("example", raw);
                    }
                    out.add("schema", s);
                }
                yield out;
            }
            default -> null;
        };
    }

    private static JsonObject convertAuth(JsonObject auth) {
        if (auth == null) {
            return null;
        }
        String type = stringProp(auth, "type").toLowerCase(Locale.ROOT);
        String mapped = switch (type) {
            case "bearer", "oauth2" -> "bearer";
            case "basic" -> "basic";
            case "apikey" -> "apiKey";
            default -> null;
        };
        if (mapped == null) {
            return null;
        }
        JsonObject sec = new JsonObject();
        JsonObject authn = new JsonObject();
        authn.addProperty("status", "declared");
        JsonArray schemes = new JsonArray();
        schemes.add(mapped);
        authn.add("schemes", schemes);
        sec.add("authentication", authn);
        JsonObject authz = new JsonObject();
        authz.addProperty("status", "declared");
        authz.addProperty("access", "restricted");
        sec.add("authorization", authz);
        return sec;
    }

    private static JsonArray convertSavedResponses(JsonArray saved) {
        JsonArray out = new JsonArray();
        if (saved == null) {
            return out;
        }
        Set<Integer> seenStatuses = new LinkedHashSet<>();
        for (JsonElement el : saved) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject obj = el.getAsJsonObject();
            if (!obj.has("code") || !obj.get("code").isJsonPrimitive() || !obj.get("code").getAsJsonPrimitive().isNumber()) {
                continue;
            }
            int code = obj.get("code").getAsInt();
            if (code < 100 || code > 599 || !seenStatuses.add(code)) {
                continue;
            }
            String ct = findHeader(arrayProp(obj, "header"), "Content-Type");
            String body = replaceVars(stringProp(obj, "body"));
            if (ct.isEmpty() && (body.stripLeading().startsWith("{") || body.stripLeading().startsWith("["))) {
                ct = "application/json";
            }
            JsonObject resp = new JsonObject();
            resp.addProperty("status", code);
            if (!ct.isEmpty()) {
                resp.addProperty("contentType", ct);
            }
            if (!body.isEmpty() && ct.toLowerCase(Locale.ROOT).contains("json")) {
                try {
                    resp.add("schema", inferSchema(JsonParser.parseString(body), 0));
                } catch (JsonParseException error) {
                    resp.add("schema", anySchema());
                }
            } else if (!body.isEmpty()) {
                JsonObject s = new JsonObject();
                s.addProperty("type", "string");
                s.addProperty("example", body);
                resp.add("schema", s);
            }
            out.add(resp);
        }
        return out;
    }

    private static JsonObject inferSchema(JsonElement el, int depth) {
        if (el == null || el.isJsonNull() || depth > MAX_JSON_DEPTH) {
            return anySchema();
        }
        if (el.isJsonObject()) {
            JsonObject out = new JsonObject();
            out.addProperty("type", "object");
            JsonObject props = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : el.getAsJsonObject().entrySet()) {
                props.add(entry.getKey(), inferSchema(entry.getValue(), depth + 1));
            }
            out.add("properties", props);
            return out;
        }
        if (el.isJsonArray()) {
            JsonObject out = new JsonObject();
            out.addProperty("type", "array");
            JsonArray arr = el.getAsJsonArray();
            out.add("items", arr.isEmpty() ? anySchema() : inferSchema(arr.get(0), depth + 1));
            return out;
        }
        JsonPrimitive prim = el.getAsJsonPrimitive();
        JsonObject out = new JsonObject();
        if (prim.isBoolean()) {
            out.addProperty("type", "boolean");
        } else if (prim.isNumber()) {
            double val = prim.getAsDouble();
            if (Double.isFinite(val) && val == Math.rint(val)) {
                out.addProperty("type", "integer");
                out.addProperty("minimum", (long) val);
            } else {
                out.addProperty("type", "number");
                out.addProperty("minimum", val);
            }
        } else {
            out.addProperty("type", "string");
            out.addProperty("example", prim.getAsString());
        }
        return out;
    }

    private record ParsedUrl(String path, List<Map.Entry<String, String>> query) {
    }

    private static ParsedUrl parseUrl(JsonElement urlEl) {
        List<Map.Entry<String, String>> query = new ArrayList<>();
        if (urlEl == null || urlEl.isJsonNull()) {
            return new ParsedUrl("/", query);
        }
        String raw = "";
        if (urlEl.isJsonPrimitive()) {
            raw = replaceVars(urlEl.getAsString());
        } else if (urlEl.isJsonObject()) {
            JsonObject uObj = urlEl.getAsJsonObject();
            raw = replaceVars(stringProp(uObj, "raw"));
            if (raw.isEmpty() && uObj.has("path") && uObj.get("path").isJsonArray()) {
                List<String> segs = new ArrayList<>();
                for (JsonElement seg : uObj.getAsJsonArray("path")) {
                    if (seg.isJsonPrimitive()) {
                        segs.add(replaceVars(seg.getAsString()));
                    }
                }
                raw = "/" + String.join("/", segs);
            }
            JsonArray qArr = arrayProp(uObj, "query");
            if (qArr != null) {
                for (JsonElement qEl : qArr) {
                    if (!qEl.isJsonObject()) {
                        continue;
                    }
                    JsonObject qObj = qEl.getAsJsonObject();
                    if (boolProp(qObj, "disabled")) {
                        continue;
                    }
                    String k = replaceVars(stringProp(qObj, "key"));
                    String v = replaceVars(stringProp(qObj, "value"));
                    if (!k.isEmpty()) {
                        query.add(Map.entry(k, v));
                    }
                }
            }
        }

        int qIdx = raw.indexOf('?');
        String base = qIdx >= 0 ? raw.substring(0, qIdx) : raw;
        if (qIdx >= 0 && query.isEmpty()) {
            String qs = raw.substring(qIdx + 1);
            for (String pair : qs.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String k = decode(eq < 0 ? pair : pair.substring(0, eq));
                String v = eq < 0 ? "" : decode(pair.substring(eq + 1));
                if (!k.isEmpty()) {
                    query.add(Map.entry(k, v));
                }
            }
        }
        return new ParsedUrl(extractPathPart(base), query);
    }

    private static String extractPathPart(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            return "/";
        }
        if (trimmed.startsWith("${")) {
            int close = trimmed.indexOf('}');
            if (close > 0) {
                String afterVar = trimmed.substring(close + 1);
                if (afterVar.isEmpty()) {
                    return "/";
                }
                if (afterVar.startsWith("/")) {
                    return afterVar;
                }
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                if (!trimmed.contains("${")) {
                    String path = URI.create(trimmed).getPath();
                    return path == null || path.isBlank() ? "/" : path;
                }
            } catch (IllegalArgumentException ignored) {
            }
            int schemeEnd = trimmed.indexOf("://");
            int slash = trimmed.indexOf('/', schemeEnd + 3);
            return slash < 0 ? "/" : trimmed.substring(slash);
        }
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    private static String normalizePath(String path) {
        String rooted = path.startsWith("/") ? path : "/" + path;
        Matcher colon = COLON_PARAM.matcher(rooted);
        return colon.replaceAll("{$1}");
    }

    private static String replaceVars(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher matcher = POSTMAN_VAR.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement("${" + matcher.group(1) + "}"));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String decode(String text) {
        if (text.contains("${")) {
            return text;
        }
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            return text;
        }
    }

    private static String findHeader(JsonArray headers, String name) {
        if (headers == null) {
            return "";
        }
        for (JsonElement el : headers) {
            if (el.isJsonObject()) {
                JsonObject h = el.getAsJsonObject();
                if (name.equalsIgnoreCase(stringProp(h, "key"))) {
                    return stringProp(h, "value");
                }
            }
        }
        return "";
    }

    private static JsonObject stringSchema() {
        JsonObject s = new JsonObject();
        s.addProperty("type", "string");
        return s;
    }

    private static JsonObject anySchema() {
        JsonObject s = new JsonObject();
        s.addProperty("type", "any");
        return s;
    }

    private static String stringProp(JsonObject obj, String key) {
        if (obj == null) {
            return "";
        }
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() ? el.getAsString().trim() : "";
    }

    private static boolean boolProp(JsonObject obj, String key) {
        if (obj == null) {
            return false;
        }
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean() && el.getAsBoolean();
    }

    private static JsonObject objectProp(JsonObject obj, String key) {
        if (obj == null) {
            return null;
        }
        JsonElement el = obj.get(key);
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static JsonArray arrayProp(JsonObject obj, String key) {
        if (obj == null) {
            return null;
        }
        JsonElement el = obj.get(key);
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : null;
    }
}
