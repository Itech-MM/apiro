package io.github.itech_mm.apiro.model;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.LinkedHashMap;
import java.util.Map;

public record MockProfile(Template unauthenticated, Template forbidden, Template notFound,
                          Template validationFailed, Template serverError) {

    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public enum Slot {
        UNAUTHENTICATED("Unauthenticated (401)", 401),
        FORBIDDEN("Forbidden (403)", 403),
        NOT_FOUND("Not Found (404)", 404),
        VALIDATION_FAILED("Validation Failed (422)", 422),
        SERVER_ERROR("Server Error (500)", 500);

        private final String label;
        private final int defaultStatus;

        Slot(String label, int defaultStatus) {
            this.label = label;
            this.defaultStatus = defaultStatus;
        }

        public String label() {
            return label;
        }

        public int defaultStatus() {
            return defaultStatus;
        }
    }

    public record Template(int status, String body, String contentType, Map<String, String> patches) {

        public Template {
            status = status <= 0 ? 500 : status;
            body = body == null ? "{}" : body;
            contentType = contentType == null || contentType.isBlank() ? "application/json" : contentType.trim();
            patches = patches == null ? Map.of() : Map.copyOf(patches);
        }

        public Template(int status, String body, Map<String, String> patches) {
            this(status, body, "application/json", patches);
        }

        public String renderedBody() {
            return applyPatches(body, patches);
        }

        public static String applyPatches(String rawBody, Map<String, String> patches) {
            String safeBody = rawBody == null ? "" : rawBody;
            if (patches == null || patches.isEmpty()) {
                return safeBody;
            }
            String trimmed = safeBody.trim();
            JsonObject root;
            if (trimmed.isEmpty()) {
                root = new JsonObject();
            } else {
                try {
                    JsonElement parsed = JsonParser.parseString(trimmed);
                    if (!parsed.isJsonObject()) {
                        return safeBody;
                    }
                    root = parsed.getAsJsonObject();
                } catch (JsonParseException error) {
                    return safeBody;
                }
            }
            for (Map.Entry<String, String> entry : patches.entrySet()) {
                applyPatch(root, entry.getKey(), entry.getValue());
            }
            return PRETTY.toJson(root);
        }
    }

    public MockProfile {
        MockProfile fallback = unauthenticated == null || forbidden == null || notFound == null
                || validationFailed == null || serverError == null ? defaults() : null;
        unauthenticated = unauthenticated == null ? fallback.unauthenticated() : unauthenticated;
        forbidden = forbidden == null ? fallback.forbidden() : forbidden;
        notFound = notFound == null ? fallback.notFound() : notFound;
        validationFailed = validationFailed == null ? fallback.validationFailed() : validationFailed;
        serverError = serverError == null ? fallback.serverError() : serverError;
    }

    public static MockProfile defaults() {
        return new MockProfile(
                new Template(401, PRETTY.toJson(messageObject("Unauthorized")), "application/json", Map.of()),
                new Template(403, PRETTY.toJson(messageObject("Forbidden")), "application/json", Map.of()),
                new Template(404, PRETTY.toJson(messageObject("Not Found")), "application/json", Map.of()),
                new Template(422, PRETTY.toJson(messageObject("Validation Failed")), "application/json", Map.of()),
                new Template(500, PRETTY.toJson(messageObject("Internal Server Error")), "application/json", Map.of()));
    }

    public Template template(Slot slot) {
        return switch (slot) {
            case UNAUTHENTICATED -> unauthenticated;
            case FORBIDDEN -> forbidden;
            case NOT_FOUND -> notFound;
            case VALIDATION_FAILED -> validationFailed;
            case SERVER_ERROR -> serverError;
        };
    }

    public MockProfile withTemplate(Slot slot, Template next) {
        return switch (slot) {
            case UNAUTHENTICATED -> withUnauthenticated(next);
            case FORBIDDEN -> withForbidden(next);
            case NOT_FOUND -> withNotFound(next);
            case VALIDATION_FAILED -> withValidationFailed(next);
            case SERVER_ERROR -> withServerError(next);
        };
    }

    public static boolean isDefaultBase(Slot slot, Template candidate) {
        if (slot == null || candidate == null) {
            return true;
        }
        Template def = defaults().template(slot);
        return candidate.status() == def.status()
                && candidate.contentType().equals(def.contentType())
                && candidate.body().trim().equals(def.body().trim());
    }

    public MockProfile withUnauthenticated(Template next) {
        return new MockProfile(next, forbidden, notFound, validationFailed, serverError);
    }

    public MockProfile withForbidden(Template next) {
        return new MockProfile(unauthenticated, next, notFound, validationFailed, serverError);
    }

    public MockProfile withNotFound(Template next) {
        return new MockProfile(unauthenticated, forbidden, next, validationFailed, serverError);
    }

    public MockProfile withValidationFailed(Template next) {
        return new MockProfile(unauthenticated, forbidden, notFound, next, serverError);
    }

    public MockProfile withServerError(Template next) {
        return new MockProfile(unauthenticated, forbidden, notFound, validationFailed, next);
    }

    private static JsonObject messageObject(String message) {
        JsonObject object = new JsonObject();
        object.addProperty("error", message);
        return object;
    }

    private static void applyPatch(JsonObject root, String rawPath, String rawValue) {
        if (rawPath == null || rawPath.isBlank()) {
            return;
        }
        String path = rawPath.trim();
        if (path.startsWith("$.")) {
            path = path.substring(2);
        } else if (path.startsWith("$")) {
            path = path.substring(1);
        }
        if (path.isBlank()) {
            return;
        }
        String[] parts = path.split("\\.");
        JsonObject cursor = root;
        for (int i = 0; i < parts.length - 1; i++) {
            String segment = parts[i].trim();
            if (segment.isEmpty()) {
                return;
            }
            JsonElement existing = cursor.get(segment);
            if (existing != null && existing.isJsonObject()) {
                cursor = existing.getAsJsonObject();
            } else {
                JsonObject child = new JsonObject();
                cursor.add(segment, child);
                cursor = child;
            }
        }
        String leaf = parts[parts.length - 1].trim();
        if (!leaf.isEmpty()) {
            cursor.add(leaf, parsePatchValue(rawValue));
        }
    }

    private static JsonElement parsePatchValue(String raw) {
        if (raw == null) {
            return JsonNull.INSTANCE;
        }
        String trimmed = raw.trim();
        if (trimmed.equals("null")) {
            return JsonNull.INSTANCE;
        }
        if (trimmed.equals("true")) {
            return new JsonPrimitive(true);
        }
        if (trimmed.equals("false")) {
            return new JsonPrimitive(false);
        }
        if (trimmed.matches("-?\\d+")) {
            try {
                return new JsonPrimitive(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                return new JsonPrimitive(raw);
            }
        }
        if (trimmed.matches("-?\\d+\\.\\d+")) {
            try {
                return new JsonPrimitive(Double.parseDouble(trimmed));
            } catch (NumberFormatException ignored) {
                return new JsonPrimitive(raw);
            }
        }
        return new JsonPrimitive(raw);
    }

    public static Map<String, String> normalizePatches(Map<String, String> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        input.forEach((key, value) -> {
            if (key != null && !key.isBlank()) {
                result.put(key.trim(), value == null ? "" : value);
            }
        });
        return Map.copyOf(result);
    }
}
