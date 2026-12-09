package io.github.itech_mm.apiro.service.manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class OpenApiManifestConverter {

    private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete", "head", "options");
    private static final int MAX_DEPTH = 6;
    private static final Pattern BRACE_PARAM = Pattern.compile("\\{([^/{}]+)}");

    private OpenApiManifestConverter() {
    }

    public static boolean supports(JsonObject root) {
        return root != null && (root.has("openapi") || root.has("swagger"));
    }

    public static ManifestDocument convertDocument(JsonObject root) {
        if (!supports(root)) {
            throw new ManifestException("Input is not an OpenAPI 3.x or Swagger 2.0 document");
        }
        boolean swagger2 = root.has("swagger") && !root.has("openapi");
        JsonObject manifest = new JsonObject();
        manifest.addProperty("manifestVersion", 1);
        manifest.addProperty("source", "openapi");

        JsonObject generator = new JsonObject();
        generator.addProperty("name", swagger2 ? "swagger" : "openapi");
        String specVersion = stringProp(root, swagger2 ? "swagger" : "openapi");
        if (!specVersion.isEmpty()) {
            generator.addProperty("frameworkVersion", specVersion);
        }
        manifest.add("generator", generator);

        JsonObject application = new JsonObject();
        JsonObject info = objectProp(root, "info");
        String title = info == null ? "" : stringProp(info, "title");
        application.addProperty("name", title.isEmpty() ? "OpenAPI" : title);
        String contextPath = extractContextPath(root, swagger2);
        if (!contextPath.isEmpty()) {
            application.addProperty("contextPath", contextPath);
        }
        manifest.add("application", application);

        Map<String, JsonObject> rawSchemas = collectRawSchemas(root, swagger2);
        Set<String> knownSchemaNames = rawSchemas.keySet();
        JsonObject schemasOut = new JsonObject();
        for (Map.Entry<String, JsonObject> entry : rawSchemas.entrySet()) {
            schemasOut.add(entry.getKey(), convertSchema(root, entry.getValue(), knownSchemaNames, 0, new HashSet<>()));
        }
        manifest.add("schemas", schemasOut);

        Map<String, JsonObject> securitySchemes = collectSecuritySchemes(root, swagger2);
        List<JsonElement> globalSecurity = listProp(root, "security");
        List<String> swaggerConsumes = stringArrayProp(root, "consumes");
        List<String> swaggerProduces = stringArrayProp(root, "produces");

        JsonArray endpointsOut = new JsonArray();
        Set<String> usedIds = new LinkedHashSet<>();
        JsonObject paths = objectProp(root, "paths");
        if (paths != null) {
            for (Map.Entry<String, JsonElement> pathEntry : paths.entrySet()) {
                String path = pathEntry.getKey();
                if (!pathEntry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject pathItem = resolveObject(root, pathEntry.getValue().getAsJsonObject(), 0);
                List<JsonObject> pathParams = resolveParameters(root, arrayProp(pathItem, "parameters"));
                for (String methodKey : METHODS) {
                    JsonElement opEl = pathItem.get(methodKey);
                    if (opEl == null || !opEl.isJsonObject()) {
                        continue;
                    }
                    JsonObject op = resolveObject(root, opEl.getAsJsonObject(), 0);
                    endpointsOut.add(convertEndpoint(root, path, methodKey.toUpperCase(Locale.ROOT), op, pathParams,
                            securitySchemes, globalSecurity, swaggerConsumes, swaggerProduces, knownSchemaNames,
                            usedIds, swagger2));
                }
            }
        }
        manifest.add("endpoints", endpointsOut);
        return ManifestReader.readApiroDocument(manifest);
    }

    private static JsonObject convertEndpoint(JsonObject root, String path, String method, JsonObject op,
                                              List<JsonObject> pathParams, Map<String, JsonObject> securitySchemes,
                                              List<JsonElement> globalSecurity, List<String> swaggerConsumes,
                                              List<String> swaggerProduces, Set<String> knownSchemaNames,
                                              Set<String> usedIds, boolean swagger2) {
        JsonObject endpoint = new JsonObject();
        String opId = stringProp(op, "operationId");
        String baseId = opId.isEmpty() ? method + " " + path : opId;
        String id = baseId;
        int suffix = 2;
        while (!usedIds.add(id)) {
            id = baseId + "#" + suffix++;
        }
        String endpointPath = path.startsWith("/") ? path : "/" + path;
        endpoint.addProperty("id", id);
        endpoint.addProperty("method", method);
        endpoint.addProperty("path", endpointPath);

        List<String> tags = stringArrayProp(op, "tags");
        if (!tags.isEmpty()) {
            endpoint.addProperty("group", tags.get(0));
        }
        String summary = stringProp(op, "summary");
        String name = !summary.isEmpty() ? summary : (!opId.isEmpty() ? opId : method + " " + path);
        endpoint.addProperty("name", name);

        List<JsonObject> mergedParams = mergeParameters(pathParams, resolveParameters(root, arrayProp(op, "parameters")));
        JsonArray paramsOut = new JsonArray();
        Set<String> seenPathParams = new LinkedHashSet<>();
        JsonObject swaggerBodyParam = null;
        for (JsonObject param : mergedParams) {
            String in = stringProp(param, "in").toLowerCase(Locale.ROOT);
            String paramName = stringProp(param, "name");
            if (swagger2 && "body".equals(in)) {
                swaggerBodyParam = param;
                continue;
            }
            if (swagger2 && "formdata".equals(in)) {
                in = "file".equalsIgnoreCase(stringProp(param, "type")) ? "part" : "form";
            }
            if (!Set.of("path", "query", "header", "cookie", "form", "part").contains(in) || paramName.isEmpty()) {
                continue;
            }
            if ("path".equals(in)) {
                seenPathParams.add(paramName);
            }
            JsonObject pOut = new JsonObject();
            pOut.addProperty("name", paramName);
            pOut.addProperty("in", in);
            if ("path".equals(in) || boolProp(param, "required")) {
                pOut.addProperty("required", true);
            }
            JsonObject pSchema = objectProp(param, "schema");
            if (pSchema != null) {
                pOut.add("schema", convertSchema(root, pSchema, knownSchemaNames, 0, new HashSet<>()));
            } else if (swagger2) {
                pOut.add("schema", convertSchema(root, param, knownSchemaNames, 0, new HashSet<>()));
            } else {
                pOut.add("schema", stringSchema());
            }
            paramsOut.add(pOut);
        }
        Matcher pathMatcher = BRACE_PARAM.matcher(endpointPath);
        while (pathMatcher.find()) {
            String missingParam = pathMatcher.group(1);
            if (seenPathParams.add(missingParam)) {
                JsonObject pOut = new JsonObject();
                pOut.addProperty("name", missingParam);
                pOut.addProperty("in", "path");
                pOut.addProperty("required", true);
                pOut.add("schema", stringSchema());
                paramsOut.add(pOut);
            }
        }
        endpoint.add("parameters", paramsOut);

        JsonObject bodyOut = convertRequestBody(root, op, swaggerBodyParam, swaggerConsumes, knownSchemaNames, swagger2);
        if (bodyOut != null) {
            endpoint.add("body", bodyOut);
        }

        JsonObject secOut = convertSecurity(op, globalSecurity, securitySchemes);
        if (secOut != null) {
            endpoint.add("security", secOut);
        }

        JsonArray responsesOut = convertResponses(root, op, swaggerProduces, knownSchemaNames, swagger2);
        if (!responsesOut.isEmpty()) {
            endpoint.add("responses", responsesOut);
        }
        return endpoint;
    }

    private static JsonObject convertRequestBody(JsonObject root, JsonObject op, JsonObject swaggerBodyParam,
                                                 List<String> swaggerConsumes, Set<String> knownSchemaNames,
                                                 boolean swagger2) {
        if (swagger2) {
            if (swaggerBodyParam == null) {
                return null;
            }
            List<String> consumes = stringArrayProp(op, "consumes");
            String ct = !consumes.isEmpty() ? consumes.get(0)
                    : (!swaggerConsumes.isEmpty() ? swaggerConsumes.get(0) : "application/json");
            JsonObject bodyOut = new JsonObject();
            bodyOut.addProperty("contentType", ct);
            bodyOut.addProperty("required", boolProp(swaggerBodyParam, "required"));
            JsonObject rawSchema = objectProp(swaggerBodyParam, "schema");
            if (rawSchema != null) {
                bodyOut.add("schema", convertSchema(root, rawSchema, knownSchemaNames, 0, new HashSet<>()));
            }
            return bodyOut;
        }

        JsonObject reqBody = objectProp(op, "requestBody");
        if (reqBody == null) {
            return null;
        }
        reqBody = resolveObject(root, reqBody, 0);
        JsonObject content = objectProp(reqBody, "content");
        if (content == null || content.entrySet().isEmpty()) {
            return null;
        }
        Map.Entry<String, JsonElement> chosen = pickMediaType(content);
        if (chosen == null || !chosen.getValue().isJsonObject()) {
            return null;
        }
        JsonObject media = chosen.getValue().getAsJsonObject();
        JsonObject bodyOut = new JsonObject();
        bodyOut.addProperty("contentType", chosen.getKey());
        if (boolProp(reqBody, "required")) {
            bodyOut.addProperty("required", true);
        }
        JsonObject rawSchema = objectProp(media, "schema");
        if (rawSchema != null) {
            bodyOut.add("schema", convertSchema(root, rawSchema, knownSchemaNames, 0, new HashSet<>()));
        }
        return bodyOut;
    }

    private static JsonArray convertResponses(JsonObject root, JsonObject op, List<String> swaggerProduces,
                                              Set<String> knownSchemaNames, boolean swagger2) {
        JsonArray out = new JsonArray();
        JsonObject responses = objectProp(op, "responses");
        if (responses == null) {
            return out;
        }
        List<String> produces = stringArrayProp(op, "produces");
        String defaultCt = !produces.isEmpty() ? produces.get(0)
                : (!swaggerProduces.isEmpty() ? swaggerProduces.get(0) : "application/json");
        for (Map.Entry<String, JsonElement> entry : responses.entrySet()) {
            Integer code = parseStatus(entry.getKey());
            if (code == null || !entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject respObj = resolveObject(root, entry.getValue().getAsJsonObject(), 0);
            JsonObject rOut = new JsonObject();
            rOut.addProperty("status", code);
            if (swagger2) {
                JsonObject schema = objectProp(respObj, "schema");
                if (schema != null) {
                    rOut.addProperty("contentType", defaultCt);
                    rOut.add("schema", convertSchema(root, schema, knownSchemaNames, 0, new HashSet<>()));
                }
            } else {
                JsonObject content = objectProp(respObj, "content");
                if (content != null && !content.entrySet().isEmpty()) {
                    Map.Entry<String, JsonElement> chosen = pickMediaType(content);
                    if (chosen != null) {
                        rOut.addProperty("contentType", chosen.getKey());
                        if (chosen.getValue().isJsonObject()) {
                            JsonObject media = chosen.getValue().getAsJsonObject();
                            JsonObject schema = objectProp(media, "schema");
                            if (schema != null) {
                                rOut.add("schema", convertSchema(root, schema, knownSchemaNames, 0, new HashSet<>()));
                            }
                        }
                    }
                }
            }
            out.add(rOut);
        }
        return out;
    }

    private static JsonObject convertSecurity(JsonObject op, List<JsonElement> globalSecurity,
                                              Map<String, JsonObject> securitySchemes) {
        boolean hasOpSecurity = op.has("security") && op.get("security").isJsonArray();
        List<JsonElement> reqs = hasOpSecurity ? listProp(op, "security") : globalSecurity;
        if (reqs.isEmpty()) {
            if (hasOpSecurity) {
                JsonObject sec = new JsonObject();
                JsonObject authz = new JsonObject();
                authz.addProperty("status", "declared");
                authz.addProperty("access", "open");
                sec.add("authorization", authz);
                return sec;
            }
            return null;
        }
        Set<String> schemes = new LinkedHashSet<>();
        for (JsonElement reqEl : reqs) {
            if (!reqEl.isJsonObject()) {
                continue;
            }
            for (String key : reqEl.getAsJsonObject().keySet()) {
                String mapped = mapSchemeType(securitySchemes.get(key));
                if (mapped != null) {
                    schemes.add(mapped);
                }
            }
        }
        JsonObject sec = new JsonObject();
        JsonObject authz = new JsonObject();
        authz.addProperty("status", "declared");
        authz.addProperty("access", "restricted");
        sec.add("authorization", authz);
        if (!schemes.isEmpty()) {
            JsonObject authn = new JsonObject();
            authn.addProperty("status", "declared");
            JsonArray arr = new JsonArray();
            schemes.forEach(arr::add);
            authn.add("schemes", arr);
            sec.add("authentication", authn);
        }
        return sec;
    }

    private static String mapSchemeType(JsonObject def) {
        if (def == null) {
            return null;
        }
        String type = stringProp(def, "type").toLowerCase(Locale.ROOT);
        return switch (type) {
            case "http" -> {
                String scheme = stringProp(def, "scheme").toLowerCase(Locale.ROOT);
                yield "basic".equals(scheme) ? "basic" : "bearer";
            }
            case "basic" -> "basic";
            case "apikey" -> "apiKey";
            case "oauth2", "openidconnect" -> "bearer";
            default -> null;
        };
    }

    private static JsonObject convertSchema(JsonObject root, JsonObject schema, Set<String> knownSchemaNames,
                                            int depth, Set<String> visitingRefs) {
        if (schema == null || depth > MAX_DEPTH) {
            return anySchema();
        }
        String ref = stringProp(schema, "$ref");
        if (!ref.isEmpty()) {
            String key = schemaRefName(ref);
            if (key != null && knownSchemaNames.contains(key)) {
                JsonObject refObj = new JsonObject();
                refObj.addProperty("ref", key);
                return refObj;
            }
            if (!visitingRefs.add(ref)) {
                return anySchema();
            }
            try {
                JsonObject target = resolvePointer(root, ref);
                return target == null ? anySchema()
                        : convertSchema(root, target, knownSchemaNames, depth + 1, visitingRefs);
            } finally {
                visitingRefs.remove(ref);
            }
        }

        if (schema.has("allOf") && schema.get("allOf").isJsonArray()) {
            return convertAllOf(root, schema.getAsJsonArray("allOf"), knownSchemaNames, depth, visitingRefs);
        }
        for (String composite : List.of("oneOf", "anyOf")) {
            if (schema.has(composite) && schema.get(composite).isJsonArray()) {
                JsonArray variants = schema.getAsJsonArray(composite);
                for (JsonElement el : variants) {
                    if (el.isJsonObject() && !"null".equalsIgnoreCase(stringProp(el.getAsJsonObject(), "type"))) {
                        return convertSchema(root, el.getAsJsonObject(), knownSchemaNames, depth + 1, visitingRefs);
                    }
                }
            }
        }

        JsonObject out = new JsonObject();
        TypeInfo typeInfo = extractType(schema);
        out.addProperty("type", typeInfo.type());
        if (typeInfo.nullable() || boolProp(schema, "nullable")) {
            out.addProperty("nullable", true);
        }
        String title = stringProp(schema, "title");
        if (!title.isEmpty()) {
            out.addProperty("title", title);
        }
        String format = stringProp(schema, "format");
        if (!format.isEmpty()) {
            out.addProperty("format", format);
        }
        JsonElement ex = schema.get("example");
        if (ex != null && ex.isJsonPrimitive()) {
            out.addProperty("example", ex.getAsString());
        }
        copyNumber(schema, out, "minimum");
        copyNumber(schema, out, "maximum");
        copyNumber(schema, out, "minLength");
        copyNumber(schema, out, "maxLength");
        copyNumber(schema, out, "minItems");
        copyNumber(schema, out, "maxItems");
        String pattern = stringProp(schema, "pattern");
        if (!pattern.isEmpty()) {
            out.addProperty("pattern", pattern);
        }
        if (schema.has("enum") && schema.get("enum").isJsonArray()) {
            JsonArray enumOut = new JsonArray();
            for (JsonElement item : schema.getAsJsonArray("enum")) {
                if (item.isJsonPrimitive()) {
                    enumOut.add(item.getAsString());
                }
            }
            if (!enumOut.isEmpty()) {
                out.add("enumValues", enumOut);
            }
        }
        if (schema.has("required") && schema.get("required").isJsonArray()) {
            out.add("required", schema.get("required").deepCopy());
        }
        JsonObject props = objectProp(schema, "properties");
        if (props != null) {
            JsonObject propsOut = new JsonObject();
            for (Map.Entry<String, JsonElement> prop : props.entrySet()) {
                if (prop.getValue().isJsonObject()) {
                    propsOut.add(prop.getKey(),
                            convertSchema(root, prop.getValue().getAsJsonObject(), knownSchemaNames, depth + 1,
                                    visitingRefs));
                }
            }
            out.add("properties", propsOut);
        }
        JsonObject items = objectProp(schema, "items");
        if (items != null) {
            out.add("items", convertSchema(root, items, knownSchemaNames, depth + 1, visitingRefs));
        }
        return out;
    }

    private static JsonObject convertAllOf(JsonObject root, JsonArray allOf, Set<String> knownSchemaNames,
                                           int depth, Set<String> visitingRefs) {
        JsonObject mergedProps = new JsonObject();
        JsonArray mergedReq = new JsonArray();
        Set<String> reqSet = new LinkedHashSet<>();
        for (JsonElement part : allOf) {
            if (!part.isJsonObject()) {
                continue;
            }
            JsonObject obj = part.getAsJsonObject();
            String ref = stringProp(obj, "$ref");
            if (!ref.isEmpty()) {
                JsonObject target = resolvePointer(root, ref);
                if (target != null) {
                    obj = target;
                }
            }
            JsonObject converted = convertSchema(root, obj, knownSchemaNames, depth + 1, visitingRefs);
            JsonObject props = objectProp(converted, "properties");
            if (props != null) {
                for (Map.Entry<String, JsonElement> e : props.entrySet()) {
                    mergedProps.add(e.getKey(), e.getValue());
                }
            }
            if (converted.has("required") && converted.get("required").isJsonArray()) {
                for (JsonElement r : converted.getAsJsonArray("required")) {
                    if (r.isJsonPrimitive() && reqSet.add(r.getAsString())) {
                        mergedReq.add(r.getAsString());
                    }
                }
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty("type", mergedProps.size() > 0 ? "object" : "any");
        if (mergedProps.size() > 0) {
            out.add("properties", mergedProps);
        }
        if (!mergedReq.isEmpty()) {
            out.add("required", mergedReq);
        }
        return out;
    }

    private record TypeInfo(String type, boolean nullable) {
    }

    private static TypeInfo extractType(JsonObject schema) {
        String format = stringProp(schema, "format").toLowerCase(Locale.ROOT);
        if ("binary".equals(format)) {
            return new TypeInfo("file", false);
        }
        JsonElement typeEl = schema.get("type");
        if (typeEl == null || typeEl.isJsonNull()) {
            if (schema.has("properties")) {
                return new TypeInfo("object", false);
            }
            if (schema.has("items")) {
                return new TypeInfo("array", false);
            }
            return new TypeInfo("any", false);
        }
        if (typeEl.isJsonArray()) {
            boolean nullable = false;
            String picked = "any";
            for (JsonElement item : typeEl.getAsJsonArray()) {
                if (item.isJsonPrimitive()) {
                    String val = item.getAsString().toLowerCase(Locale.ROOT);
                    if ("null".equals(val)) {
                        nullable = true;
                    } else if ("any".equals(picked)) {
                        picked = normalizeType(val);
                    }
                }
            }
            return new TypeInfo(picked, nullable);
        }
        return new TypeInfo(normalizeType(typeEl.getAsString()), false);
    }

    private static String normalizeType(String raw) {
        String lower = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "string", "integer", "number", "boolean", "array", "object", "file" -> lower;
            default -> "any";
        };
    }

    private static Map<String, JsonObject> collectRawSchemas(JsonObject root, boolean swagger2) {
        Map<String, JsonObject> map = new LinkedHashMap<>();
        JsonObject container = swagger2 ? objectProp(root, "definitions")
                : objectProp(objectProp(root, "components"), "schemas");
        if (container != null) {
            for (Map.Entry<String, JsonElement> entry : container.entrySet()) {
                if (entry.getValue().isJsonObject()) {
                    map.put(entry.getKey(), entry.getValue().getAsJsonObject());
                }
            }
        }
        return map;
    }

    private static Map<String, JsonObject> collectSecuritySchemes(JsonObject root, boolean swagger2) {
        Map<String, JsonObject> map = new LinkedHashMap<>();
        JsonObject container = swagger2 ? objectProp(root, "securityDefinitions")
                : objectProp(objectProp(root, "components"), "securitySchemes");
        if (container != null) {
            for (Map.Entry<String, JsonElement> entry : container.entrySet()) {
                if (entry.getValue().isJsonObject()) {
                    map.put(entry.getKey(), entry.getValue().getAsJsonObject());
                }
            }
        }
        return map;
    }

    private static String extractContextPath(JsonObject root, boolean swagger2) {
        if (swagger2) {
            String basePath = stringProp(root, "basePath");
            return "/".equals(basePath) ? "" : basePath;
        }
        JsonArray servers = arrayProp(root, "servers");
        if (servers != null && !servers.isEmpty() && servers.get(0).isJsonObject()) {
            String raw = stringProp(servers.get(0).getAsJsonObject(), "url");
            if (!raw.isEmpty() && !raw.contains("{")) {
                try {
                    String path = URI.create(raw).getPath();
                    if (path != null && !path.isBlank() && !"/".equals(path)) {
                        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return "";
    }

    private static Map.Entry<String, JsonElement> pickMediaType(JsonObject content) {
        Map.Entry<String, JsonElement> first = null;
        for (Map.Entry<String, JsonElement> entry : content.entrySet()) {
            if (first == null) {
                first = entry;
            }
            String lower = entry.getKey().toLowerCase(Locale.ROOT);
            if (lower.startsWith("application/json") || lower.contains("+json")) {
                return entry;
            }
        }
        return first;
    }

    private static List<JsonObject> resolveParameters(JsonObject root, JsonArray arr) {
        List<JsonObject> list = new ArrayList<>();
        if (arr == null) {
            return list;
        }
        for (JsonElement el : arr) {
            if (el.isJsonObject()) {
                list.add(resolveObject(root, el.getAsJsonObject(), 0));
            }
        }
        return list;
    }

    private static List<JsonObject> mergeParameters(List<JsonObject> pathParams, List<JsonObject> opParams) {
        Map<String, JsonObject> merged = new LinkedHashMap<>();
        for (JsonObject param : pathParams) {
            merged.put(stringProp(param, "in") + ":" + stringProp(param, "name"), param);
        }
        for (JsonObject param : opParams) {
            merged.put(stringProp(param, "in") + ":" + stringProp(param, "name"), param);
        }
        return List.copyOf(merged.values());
    }

    private static JsonObject resolveObject(JsonObject root, JsonObject obj, int depth) {
        if (obj == null || depth > MAX_DEPTH) {
            return obj;
        }
        String ref = stringProp(obj, "$ref");
        if (ref.isEmpty()) {
            return obj;
        }
        JsonObject target = resolvePointer(root, ref);
        return target == null ? obj : resolveObject(root, target, depth + 1);
    }

    private static JsonObject resolvePointer(JsonObject root, String ref) {
        if (ref == null || !ref.startsWith("#/")) {
            return null;
        }
        String[] parts = ref.substring(2).split("/");
        JsonElement current = root;
        for (String raw : parts) {
            if (!current.isJsonObject()) {
                return null;
            }
            String key = raw.replace("~1", "/").replace("~0", "~");
            current = current.getAsJsonObject().get(key);
            if (current == null) {
                return null;
            }
        }
        return current.isJsonObject() ? current.getAsJsonObject() : null;
    }

    private static String schemaRefName(String ref) {
        if (ref.startsWith("#/components/schemas/")) {
            return ref.substring("#/components/schemas/".length());
        }
        if (ref.startsWith("#/definitions/")) {
            return ref.substring("#/definitions/".length());
        }
        return null;
    }

    private static Integer parseStatus(String raw) {
        try {
            int code = Integer.parseInt(raw.trim());
            return code >= 100 && code <= 599 ? code : null;
        } catch (NumberFormatException error) {
            return null;
        }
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

    private static void copyNumber(JsonObject src, JsonObject dst, String key) {
        JsonElement el = src.get(key);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            dst.add(key, new JsonPrimitive(el.getAsJsonPrimitive().getAsNumber()));
        }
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

    private static List<JsonElement> listProp(JsonObject obj, String key) {
        JsonArray arr = arrayProp(obj, key);
        if (arr == null) {
            return List.of();
        }
        List<JsonElement> result = new ArrayList<>();
        arr.forEach(result::add);
        return result;
    }

    private static List<String> stringArrayProp(JsonObject obj, String key) {
        JsonArray arr = arrayProp(obj, key);
        if (arr == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                result.add(el.getAsString());
            }
        }
        return result;
    }
}
