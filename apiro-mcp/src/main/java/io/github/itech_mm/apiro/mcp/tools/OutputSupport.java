package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.scenario.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class OutputSupport {

    record SliceResult(String text, boolean truncated, int originalBytes, boolean selected) {
    }

    private OutputSupport() {
    }

    static SliceResult shape(String raw, String select, int maxBytes, Redactor redactor) {
        String safe = redactor == null ? (raw == null ? "" : raw) : redactor.redactBodyText(raw == null ? "" : raw);
        boolean selected = false;
        if (select != null && !select.isBlank()) {
            try {
                JsonElement root = JsonParser.parseString(safe);
                JsonElement redacted = redactor == null ? root : redactor.redactJson(root);
                Optional<JsonElement> hit = JsonPath.compile(select).evaluate(redacted);
                if (hit.isPresent()) {
                    safe = hit.get().isJsonPrimitive() && hit.get().getAsJsonPrimitive().isString()
                            ? hit.get().getAsString()
                            : hit.get().toString();
                    selected = true;
                } else {
                    safe = "";
                    selected = true;
                }
            } catch (JsonParseException | IllegalArgumentException error) {
                throw new IllegalArgumentException("Cannot apply JSON path '" + select + "': " + error.getMessage());
            }
        }
        int originalBytes = safe.getBytes(StandardCharsets.UTF_8).length;
        int cap = Math.max(64, maxBytes);
        if (originalBytes <= cap) {
            return new SliceResult(safe, false, originalBytes, selected);
        }
        return new SliceResult(truncateUtf8(safe, cap), true, originalBytes, selected);
    }

    static String truncateUtf8(String text, int maxBytes) {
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

    static Map<String, String> stringMap(JsonObject args, String key) {
        if (args == null || !args.has(key) || !args.get(key).isJsonObject()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : args.getAsJsonObject(key).entrySet()) {
            if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                out.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return out;
    }

    static List<Variable> toOverrides(Map<String, String> overrides) {
        List<Variable> list = new ArrayList<>();
        overrides.forEach((key, value) -> list.add(Variable.of(key, value)));
        return list;
    }

    static Set<String> secretValues(Project project, LocalState state, String environmentId) {
        Set<String> values = new LinkedHashSet<>();
        for (Environment env : project.environments()) {
            if (environmentId != null && !environmentId.isBlank() && !env.id().equals(environmentId)) {
                continue;
            }
            for (Variable variable : env.variables()) {
                if (variable.secret()) {
                    if (!variable.value().isEmpty()) {
                        values.add(variable.value());
                    }
                    String stored = state == null ? "" : state.secret(env.id(), variable.key());
                    if (stored != null && !stored.isEmpty()) {
                        values.add(stored);
                    }
                }
            }
        }
        return values;
    }

    static String defaultEnvId(Project project, LocalState state) {
        String activeId = state == null ? "" : state.activeEnvironmentId();
        if (activeId != null && !activeId.isBlank() && project.findEnvironment(activeId).isPresent()) {
            return activeId;
        }
        if (project.environments().size() == 1) {
            return project.environments().get(0).id();
        }
        return "";
    }

    static List<RequestItem> collectRequests(List<ProjectItem> items) {
        List<RequestItem> out = new ArrayList<>();
        collectRequests(items, out);
        return out;
    }

    private static void collectRequests(List<ProjectItem> items, List<RequestItem> out) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request) {
                out.add(request);
            } else if (item instanceof Folder folder) {
                collectRequests(folder.items(), out);
            }
        }
    }
}
