package io.github.itech_mm.apiro.service.insight;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.service.assist.Redactor;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class JsonDiff {

    public enum Kind {
        ADDED,
        REMOVED,
        CHANGED
    }

    public record Entry(String path, Kind kind, String before, String after) {
    }

    public record Result(boolean jsonCompared, boolean equal, List<Entry> differences) {
    }

    private JsonDiff() {
    }

    public static Result diff(String leftRaw, String rightRaw, Redactor redactor) {
        Redactor safe = redactor == null ? Redactor.empty() : redactor;
        String leftText = safe.redactText(leftRaw == null ? "" : leftRaw);
        String rightText = safe.redactText(rightRaw == null ? "" : rightRaw);

        JsonElement leftJson = tryParse(leftText);
        JsonElement rightJson = tryParse(rightText);
        if (leftJson != null && rightJson != null) {
            JsonElement safeLeft = safe.redactJson(leftJson);
            JsonElement safeRight = safe.redactJson(rightJson);
            List<Entry> entries = new ArrayList<>();
            compare("$", safeLeft, safeRight, entries);
            return new Result(true, entries.isEmpty(), List.copyOf(entries));
        }

        if (Objects.equals(leftText, rightText)) {
            return new Result(false, true, List.of());
        }
        return new Result(false, false, List.of(new Entry("$", Kind.CHANGED, leftText, rightText)));
    }

    private static JsonElement tryParse(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(trimmed);
            return parsed.isJsonNull() && !"null".equals(trimmed) ? null : parsed;
        } catch (JsonParseException error) {
            return null;
        }
    }

    private static void compare(String path, JsonElement left, JsonElement right, List<Entry> out) {
        if (Objects.equals(left, right)) {
            return;
        }
        if (left == null || left.isJsonNull()) {
            out.add(new Entry(path, Kind.ADDED, null, render(right)));
            return;
        }
        if (right == null || right.isJsonNull()) {
            out.add(new Entry(path, Kind.REMOVED, render(left), null));
            return;
        }
        if (left.isJsonObject() && right.isJsonObject()) {
            JsonObject lo = left.getAsJsonObject();
            JsonObject ro = right.getAsJsonObject();
            Set<String> keys = new LinkedHashSet<>();
            keys.addAll(lo.keySet());
            keys.addAll(ro.keySet());
            for (String key : keys) {
                String child = path + "." + key;
                boolean hasL = lo.has(key);
                boolean hasR = ro.has(key);
                if (!hasL) {
                    out.add(new Entry(child, Kind.ADDED, null, render(ro.get(key))));
                } else if (!hasR) {
                    out.add(new Entry(child, Kind.REMOVED, render(lo.get(key)), null));
                } else {
                    compare(child, lo.get(key), ro.get(key), out);
                }
            }
            return;
        }
        if (left.isJsonArray() && right.isJsonArray()) {
            JsonArray la = left.getAsJsonArray();
            JsonArray ra = right.getAsJsonArray();
            int max = Math.max(la.size(), ra.size());
            for (int i = 0; i < max; i++) {
                String child = path + "[" + i + "]";
                if (i >= la.size()) {
                    out.add(new Entry(child, Kind.ADDED, null, render(ra.get(i))));
                } else if (i >= ra.size()) {
                    out.add(new Entry(child, Kind.REMOVED, render(la.get(i)), null));
                } else {
                    compare(child, la.get(i), ra.get(i), out);
                }
            }
            return;
        }
        out.add(new Entry(path, Kind.CHANGED, render(left), render(right)));
    }

    private static String render(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "null";
        }
        if (element.isJsonPrimitive()) {
            return element.getAsJsonPrimitive().isString() ? element.getAsString() : element.toString();
        }
        return element.toString();
    }
}
