package io.github.itech_mm.apiro.service.manifest;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.itech_mm.apiro.spec.Manifest;
import io.github.itech_mm.apiro.spec.ManifestValidator;
import io.github.itech_mm.apiro.spec.Schema;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ManifestReader {

    private static final Gson GSON = new Gson();
    private static final int MAX_PROBLEMS_SHOWN = 5;

    private ManifestReader() {
    }

    public static Manifest read(String json) {
        return readDocument(json).manifest();
    }

    public static Manifest read(Path file) throws IOException {
        return readDocument(file).manifest();
    }

    public static ManifestDocument readDocument(String json) {
        if (json == null || json.isBlank()) {
            throw new ManifestException("The manifest is empty");
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException error) {
            String trimmed = json.stripLeading();
            if (trimmed.startsWith("openapi:") || trimmed.startsWith("swagger:")) {
                throw new ManifestException(
                        "OpenAPI YAML is not supported yet; export as OpenAPI JSON or Postman v2.1 JSON", error);
            }
            throw new ManifestException("The manifest is not valid JSON: " + error.getMessage(), error);
        }
        if (parsed == null || parsed.isJsonNull()) {
            throw new ManifestException("The manifest is empty");
        }
        if (!parsed.isJsonObject()) {
            throw new ManifestException("The manifest is malformed");
        }
        JsonObject root = parsed.getAsJsonObject();
        if (OpenApiManifestConverter.supports(root)) {
            return OpenApiManifestConverter.convertDocument(root);
        }
        if (PostmanImporter.supports(root)) {
            return PostmanImporter.convertDocument(root);
        }
        return readApiroDocument(json, root);
    }

    public static ManifestDocument readDocument(Path file) throws IOException {
        return readDocument(Files.readString(file, StandardCharsets.UTF_8));
    }

    static ManifestDocument readApiroDocument(JsonObject root) {
        return readApiroDocument(GSON.toJson(root), root);
    }

    private static ManifestDocument readApiroDocument(String json, JsonObject root) {
        Manifest manifest;
        try {
            manifest = GSON.fromJson(root, Manifest.class);
        } catch (JsonParseException error) {
            throw new ManifestException("The manifest is not valid JSON: " + error.getMessage(), error);
        }
        if (manifest == null) {
            throw new ManifestException("The manifest is empty");
        }
        List<String> problems = new ArrayList<>();
        try {
            problems.addAll(ManifestValidator.validate(manifest));
        } catch (RuntimeException error) {
            throw new ManifestException("The manifest is malformed: " + error.getMessage(), error);
        }
        ManifestExtras extras;
        try {
            extras = parseExtras(root, manifest, problems);
        } catch (RuntimeException error) {
            throw new ManifestException("The manifest is malformed: " + error.getMessage(), error);
        }
        if (!problems.isEmpty()) {
            throw new ManifestException(describe(problems));
        }
        return new ManifestDocument(manifest, extras);
    }

    private static ManifestExtras parseExtras(JsonObject root, Manifest manifest, List<String> problems) {
        if (root == null) {
            return ManifestExtras.EMPTY;
        }
        Map<String, Schema> schemas = manifest.getSchemas() == null ? Map.of() : manifest.getSchemas();

        List<List<DeclaredResponse>> endpointResponses = new ArrayList<>();
        JsonElement endpointsEl = root.get("endpoints");
        if (endpointsEl != null && endpointsEl.isJsonArray()) {
            JsonArray endpoints = endpointsEl.getAsJsonArray();
            for (int i = 0; i < endpoints.size(); i++) {
                JsonElement epEl = endpoints.get(i);
                if (!epEl.isJsonObject()) {
                    endpointResponses.add(List.of());
                    continue;
                }
                JsonElement respEl = epEl.getAsJsonObject().get("responses");
                if (respEl == null || respEl.isJsonNull()) {
                    endpointResponses.add(List.of());
                    continue;
                }
                if (!respEl.isJsonArray()) {
                    problems.add("endpoints[" + i + "].responses must be an array");
                    endpointResponses.add(List.of());
                    continue;
                }
                List<DeclaredResponse> list = new ArrayList<>();
                JsonArray arr = respEl.getAsJsonArray();
                for (int j = 0; j < arr.size(); j++) {
                    JsonElement item = arr.get(j);
                    if (!item.isJsonObject()) {
                        problems.add("endpoints[" + i + "].responses[" + j + "] must be an object");
                        continue;
                    }
                    JsonObject obj = item.getAsJsonObject();
                    String where = "endpoints[" + i + "].responses[" + j + "]";
                    Integer status = optionalStatus(obj.get("status"), where, problems);
                    String contentType = optionalString(obj.get("contentType"));
                    Schema schema = parseSchema(obj.get("schema"), where + ".schema", schemas, problems);
                    list.add(new DeclaredResponse(status, contentType, schema));
                }
                endpointResponses.add(list);
            }
        }

        List<DeclaredError> errors = new ArrayList<>();
        JsonElement errorsEl = root.get("errors");
        if (errorsEl != null && !errorsEl.isJsonNull()) {
            if (!errorsEl.isJsonArray()) {
                problems.add("errors must be an array");
            } else {
                JsonArray arr = errorsEl.getAsJsonArray();
                for (int i = 0; i < arr.size(); i++) {
                    JsonElement item = arr.get(i);
                    if (!item.isJsonObject()) {
                        problems.add("errors[" + i + "] must be an object");
                        continue;
                    }
                    JsonObject obj = item.getAsJsonObject();
                    String where = "errors[" + i + "]";
                    Integer status = optionalStatus(obj.get("status"), where, problems);
                    String contentType = optionalString(obj.get("contentType"));
                    Schema schema = parseSchema(obj.get("schema"), where + ".schema", schemas, problems);
                    String exception = optionalString(obj.get("exception"));
                    String handler = optionalString(obj.get("handler"));
                    errors.add(new DeclaredError(status, contentType, schema, exception, handler));
                }
            }
        }
        return new ManifestExtras(endpointResponses, errors);
    }

    private static Integer optionalStatus(JsonElement el, String where, List<String> problems) {
        if (el == null || el.isJsonNull()) {
            return null;
        }
        if (!el.isJsonPrimitive()) {
            problems.add(where + ".status must be an integer between 100 and 599");
            return null;
        }
        JsonPrimitive primitive = el.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            problems.add(where + ".status must be an integer between 100 and 599");
            return null;
        }
        int value;
        try {
            double raw = primitive.getAsDouble();
            value = primitive.getAsInt();
            if (raw != value) {
                problems.add(where + ".status must be an integer between 100 and 599");
                return null;
            }
        } catch (NumberFormatException error) {
            problems.add(where + ".status must be an integer between 100 and 599");
            return null;
        }
        if (value < 100 || value > 599) {
            problems.add(where + ".status must be between 100 and 599 (got " + value + ")");
            return null;
        }
        return value;
    }

    private static String optionalString(JsonElement el) {
        return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
    }

    private static Schema parseSchema(JsonElement el, String where, Map<String, Schema> schemas,
                                      List<String> problems) {
        if (el == null || el.isJsonNull()) {
            return null;
        }
        Schema schema = GSON.fromJson(el, Schema.class);
        if (schema != null) {
            validateSchemaRefs(schema, where, schemas, problems,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
        }
        return schema;
    }

    private static void validateSchemaRefs(Schema schema, String where, Map<String, Schema> schemas,
                                           List<String> problems, Set<Schema> visited) {
        if (schema == null || !visited.add(schema)) {
            return;
        }
        if (schema.getRef() != null && !schemas.containsKey(schema.getRef())) {
            problems.add(where + " references unknown schema '" + schema.getRef() + "'");
        }
        if (schema.getItems() != null) {
            validateSchemaRefs(schema.getItems(), where + ".items", schemas, problems, visited);
        }
        if (schema.getProperties() != null) {
            schema.getProperties().forEach((name, prop) ->
                    validateSchemaRefs(prop, where + "." + name, schemas, problems, visited));
        }
    }

    private static String describe(List<String> problems) {
        StringBuilder text = new StringBuilder("The manifest cannot be imported:");
        int shown = Math.min(problems.size(), MAX_PROBLEMS_SHOWN);
        for (int i = 0; i < shown; i++) {
            text.append("\n- ").append(problems.get(i));
        }
        if (problems.size() > shown) {
            text.append("\n- and ").append(problems.size() - shown).append(" more");
        }
        return text.toString();
    }
}
