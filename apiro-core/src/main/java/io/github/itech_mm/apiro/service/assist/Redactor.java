package io.github.itech_mm.apiro.service.assist;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;

public final class Redactor {

    private static final String MASK = "***";
    private static final Pattern JWT = Pattern.compile(
            "eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}");
    private static final Pattern BEARER = Pattern.compile(
            "(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]{8,}");
    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "proxy-authorization", "cookie", "set-cookie",
            "x-api-key", "api-key", "x-auth-token");
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "secret", "token", "apikey", "api_key",
            "accesstoken", "access_token", "refreshtoken", "refresh_token",
            "clientsecret", "client_secret", "authorization", "privatekey", "private_key");

    private final List<Map.Entry<String, String>> secrets;

    private Redactor(Map<String, String> namedSecrets) {
        List<Map.Entry<String, String>> ordered = new ArrayList<>();
        namedSecrets.forEach((name, value) -> {
            if (name != null && !name.isBlank() && value != null && !value.isEmpty()) {
                ordered.add(Map.entry(name, value));
            }
        });
        ordered.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getValue().length()).reversed());
        this.secrets = List.copyOf(ordered);
    }

    public static Redactor empty() {
        return new Redactor(Map.of());
    }

    public static Redactor of(Map<String, String> namedSecrets) {
        return new Redactor(namedSecrets == null ? Map.of() : namedSecrets);
    }

    public static Redactor fromProject(Project project, LocalState state) {
        if (project == null) {
            return empty();
        }
        Map<String, String> collected = new LinkedHashMap<>();
        for (Environment env : project.environments()) {
            for (Variable variable : env.variables()) {
                if (variable.secret()) {
                    String value = state == null ? "" : state.secret(env.id(), variable.key());
                    if (value != null && !value.isEmpty()) {
                        collected.put(variable.key(), value);
                    }
                }
            }
        }
        return new Redactor(collected);
    }

    public boolean isSensitiveHeader(String name) {
        return name != null && SENSITIVE_HEADERS.contains(name.toLowerCase(Locale.ROOT));
    }

    public boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT);
        if (SENSITIVE_KEYS.contains(normalized)) {
            return true;
        }
        return normalized.contains("password")
                || normalized.contains("secret")
                || normalized.contains("apikey")
                || normalized.contains("api_key")
                || normalized.endsWith("token");
    }

    public String redactHeader(String name, String value) {
        if (value == null || value.isEmpty()) {
            return value == null ? "" : value;
        }
        if (isSensitiveHeader(name)) {
            return MASK;
        }
        return redactText(value);
    }

    public String redactText(String input) {
        if (input == null || input.isEmpty()) {
            return input == null ? "" : input;
        }
        String out = input;
        for (Map.Entry<String, String> entry : secrets) {
            if (out.contains(entry.getValue())) {
                out = out.replace(entry.getValue(), "${" + entry.getKey() + "}");
            }
        }
        out = JWT.matcher(out).replaceAll(MASK);
        out = BEARER.matcher(out).replaceAll("$1" + MASK);
        return out;
    }

    public JsonElement redactJson(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return element;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isString()) {
                return new JsonPrimitive(redactText(primitive.getAsString()));
            }
            return primitive.deepCopy();
        }
        if (element.isJsonArray()) {
            JsonArray copy = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) {
                copy.add(redactJson(item));
            }
            return copy;
        }
        JsonObject copy = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            if (isSensitiveKey(key) && value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                String text = value.getAsString();
                boolean referenceOnly = text.startsWith("${") && text.endsWith("}") && !text.contains(" ");
                copy.addProperty(key, text.isEmpty() || referenceOnly ? text : MASK);
            } else {
                copy.add(key, redactJson(value));
            }
        }
        return copy;
    }
}
