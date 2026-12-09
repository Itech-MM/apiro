package io.github.itech_mm.apiro.service.manifest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.ImportedSnapshot.ResponseSchema;
import io.github.itech_mm.apiro.spec.SchemaType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ContractChecker {

    public enum Status {
        UNCHECKED, OK, DRIFT
    }

    public record Result(Status status, List<String> mismatches) {

        public Result {
            status = status == null ? Status.UNCHECKED : status;
            mismatches = mismatches == null ? List.of() : List.copyOf(mismatches);
        }

        public static Result unchecked() {
            return new Result(Status.UNCHECKED, List.of());
        }

        public static Result ok() {
            return new Result(Status.OK, List.of());
        }

        public static Result drift(List<String> mismatches) {
            return new Result(Status.DRIFT, mismatches);
        }

        public boolean hasDrift() {
            return status == Status.DRIFT && !mismatches.isEmpty();
        }
    }

    private static final int MAX_ARRAY_ITEMS_CHECKED = 50;
    private static final int MAX_MISMATCHES = 25;

    private ContractChecker() {
    }

    public static Result verify(int status, String body, ImportedSnapshot snapshot) {
        if (snapshot == null || snapshot.responseSchemas().isEmpty() || status <= 0) {
            return Result.unchecked();
        }
        Map<String, ResponseSchema> contracts = snapshot.responseSchemas();
        String key = String.valueOf(status);
        ResponseSchema schema = contracts.get(key);
        if (schema == null) {
            schema = contracts.get("default");
        }
        if (schema == null) {
            String declared = String.join(", ", contracts.keySet());
            return Result.drift(List.of("Status " + status + " is not declared in manifest (declared: " + declared + ")"));
        }
        if (SchemaType.ANY.equals(schema.type()) || SchemaType.FILE.equals(schema.type())) {
            return Result.ok();
        }
        if (status == 204 || status == 304) {
            return Result.ok();
        }
        String raw = body == null ? "" : body.trim();
        if (raw.isEmpty()) {
            if (schema.nullable()) {
                return Result.ok();
            }
            return Result.drift(List.of("Expected " + schema.type() + " body for HTTP " + status + ", but body was empty"));
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(raw);
        } catch (JsonParseException error) {
            if (SchemaType.STRING.equals(schema.type())) {
                return Result.ok();
            }
            return Result.drift(List.of("Expected JSON " + schema.type() + " response, but body is not valid JSON"));
        }
        List<String> mismatches = new ArrayList<>();
        validateElement("$", parsed, schema, mismatches);
        if (mismatches.isEmpty()) {
            return Result.ok();
        }
        return Result.drift(mismatches);
    }

    private static void validateElement(String path, JsonElement value, ResponseSchema schema,
                                        List<String> mismatches) {
        if (schema == null || mismatches.size() >= MAX_MISMATCHES) {
            return;
        }
        if (value == null || value.isJsonNull()) {
            if (!schema.nullable() && !SchemaType.ANY.equals(schema.type())) {
                mismatches.add(path + ": expected " + schema.type() + ", got null");
            }
            return;
        }
        String type = schema.type();
        if (SchemaType.ANY.equals(type) || SchemaType.FILE.equals(type)) {
            return;
        }
        switch (type) {
            case SchemaType.OBJECT -> validateObject(path, value, schema, mismatches);
            case SchemaType.ARRAY -> validateArray(path, value, schema, mismatches);
            case SchemaType.STRING -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    mismatches.add(path + ": expected string, got " + describeKind(value));
                }
            }
            case SchemaType.BOOLEAN -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                    mismatches.add(path + ": expected boolean, got " + describeKind(value));
                }
            }
            case SchemaType.INTEGER -> {
                if (!isInteger(value)) {
                    mismatches.add(path + ": expected integer, got " + describeKind(value));
                }
            }
            case SchemaType.NUMBER -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    mismatches.add(path + ": expected number, got " + describeKind(value));
                }
            }
            default -> {
            }
        }
    }

    private static void validateObject(String path, JsonElement value, ResponseSchema schema,
                                       List<String> mismatches) {
        if (!value.isJsonObject()) {
            mismatches.add(path + ": expected object, got " + describeKind(value));
            return;
        }
        JsonObject obj = value.getAsJsonObject();
        for (String req : schema.required()) {
            if (!obj.has(req) || (obj.get(req).isJsonNull() && !isNullableProperty(schema, req))) {
                mismatches.add(path + "." + req + ": missing required field");
                if (mismatches.size() >= MAX_MISMATCHES) {
                    return;
                }
            }
        }
        for (Map.Entry<String, ResponseSchema> prop : schema.properties().entrySet()) {
            if (obj.has(prop.getKey())) {
                validateElement(path + "." + prop.getKey(), obj.get(prop.getKey()), prop.getValue(), mismatches);
                if (mismatches.size() >= MAX_MISMATCHES) {
                    return;
                }
            }
        }
    }

    private static void validateArray(String path, JsonElement value, ResponseSchema schema,
                                      List<String> mismatches) {
        if (!value.isJsonArray()) {
            mismatches.add(path + ": expected array, got " + describeKind(value));
            return;
        }
        ResponseSchema itemSchema = schema.items();
        if (itemSchema == null) {
            return;
        }
        JsonArray array = value.getAsJsonArray();
        int limit = Math.min(array.size(), MAX_ARRAY_ITEMS_CHECKED);
        for (int i = 0; i < limit; i++) {
            validateElement(path + "[" + i + "]", array.get(i), itemSchema, mismatches);
            if (mismatches.size() >= MAX_MISMATCHES) {
                return;
            }
        }
    }

    private static boolean isNullableProperty(ResponseSchema parent, String propertyName) {
        ResponseSchema prop = parent.properties().get(propertyName);
        return prop != null && prop.nullable();
    }

    private static boolean isInteger(JsonElement value) {
        if (!value.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            return false;
        }
        try {
            double number = primitive.getAsDouble();
            return Double.isFinite(number) && number == Math.rint(number);
        } catch (NumberFormatException error) {
            return false;
        }
    }

    private static String describeKind(JsonElement element) {
        if (element.isJsonNull()) {
            return "null";
        }
        if (element.isJsonObject()) {
            return "object";
        }
        if (element.isJsonArray()) {
            return "array";
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return "boolean";
        }
        if (primitive.isNumber()) {
            return "number";
        }
        return "string";
    }
}
