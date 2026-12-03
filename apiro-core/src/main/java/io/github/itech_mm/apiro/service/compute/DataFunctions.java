package io.github.itech_mm.apiro.service.compute;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.service.http.BodyOverrides;
import io.github.itech_mm.apiro.service.scenario.JsonPath;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

final class DataFunctions {

    private static final String GROUP = "Data";
    private static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private record Pair(String key, String value) {
    }

    private DataFunctions() {
    }

    static List<ValueFunction> all() {
        return List.of(
                SimpleFunction.of(GROUP, "jsonGet", "JSON get", (in, context) -> get(in),
                        Parameter.text("json", "JSON"),
                        Parameter.text("path", "Path")),
                SimpleFunction.of(GROUP, "jsonSet", "JSON set", (in, context) -> set(in),
                        Parameter.text("json", "JSON"),
                        Parameter.text("path", "Path"),
                        Parameter.text("value", "Value"),
                        Parameter.choice("type", "Value type", "STRING", "NUMBER", "BOOLEAN", "NULL", "JSON",
                                "REMOVE")),
                SimpleFunction.of(GROUP, "jsonSort", "JSON sort keys",
                        (in, context) -> COMPACT.toJson(sorted(parse(in.required("json")))),
                        Parameter.text("json", "JSON")),
                SimpleFunction.of(GROUP, "jsonMinify", "JSON minify",
                        (in, context) -> COMPACT.toJson(parse(in.required("json"))),
                        Parameter.text("json", "JSON")),
                SimpleFunction.of(GROUP, "sortedParams", "Sorted parameter string", (in, context) -> params(in),
                        Parameter.text("source", "JSON object or query string"),
                        Parameter.text("pairSeparator", "Between pairs", "&").asAdvanced(),
                        Parameter.text("keyValueSeparator", "Between name and value", "=").asAdvanced(),
                        Parameter.choice("empty", "Empty values", "keep", "skip").asAdvanced()));
    }

    private static JsonElement parse(String text) {
        try {
            return JsonParser.parseString(text);
        } catch (JsonParseException error) {
            throw new IllegalArgumentException("Not valid JSON");
        }
    }

    private static String text(JsonElement element) {
        return element.isJsonPrimitive() ? element.getAsString() : COMPACT.toJson(element);
    }

    private static String get(Inputs in) {
        return JsonPath.compile(in.required("path")).evaluate(parse(in.required("json")))
                .map(DataFunctions::text)
                .orElseThrow(() -> new IllegalArgumentException("JSON path " + in.text("path") + " not found"));
    }

    private static String set(Inputs in) {
        FieldOverride.ValueType type = FieldOverride.ValueType.valueOf(in.text("type"));
        return BodyOverrides.patchText(in.text("json"),
                List.of(FieldOverride.of(in.required("path"), type, in.text("value"))));
    }

    private static JsonElement sorted(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject result = new JsonObject();
            element.getAsJsonObject().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> result.add(entry.getKey(), sorted(entry.getValue())));
            return result;
        }
        if (element.isJsonArray()) {
            JsonArray result = new JsonArray();
            element.getAsJsonArray().forEach(item -> result.add(sorted(item)));
            return result;
        }
        return element;
    }

    private static String params(Inputs in) {
        String source = in.text("source").trim();
        List<Pair> pairs = new ArrayList<>();
        if (source.startsWith("{")) {
            JsonElement root = parse(source);
            if (!root.isJsonObject()) {
                throw new IllegalArgumentException("Not a JSON object");
            }
            root.getAsJsonObject().entrySet().forEach(entry -> pairs.add(new Pair(entry.getKey(),
                    entry.getValue().isJsonNull() ? "" : text(entry.getValue()))));
        } else {
            for (String part : source.split("&")) {
                if (part.isEmpty()) {
                    continue;
                }
                int equals = part.indexOf('=');
                pairs.add(new Pair(decode(equals < 0 ? part : part.substring(0, equals)),
                        equals < 0 ? "" : decode(part.substring(equals + 1))));
            }
        }
        boolean skipEmpty = in.text("empty").equals("skip");
        return String.join(in.text("pairSeparator"), pairs.stream()
                .filter(pair -> !skipEmpty || !pair.value().isEmpty())
                .sorted(Comparator.comparing(Pair::key).thenComparing(Pair::value))
                .map(pair -> pair.key() + in.text("keyValueSeparator") + pair.value())
                .toList());
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
