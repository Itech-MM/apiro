package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;

final class Schemas {

    private Schemas() {
    }

    static JsonObject object(JsonObject properties, List<String> required) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);
        if (required != null && !required.isEmpty()) {
            JsonArray req = new JsonArray();
            required.forEach(req::add);
            schema.add("required", req);
        }
        schema.addProperty("additionalProperties", false);
        return schema;
    }

    static JsonObject openObject(JsonObject properties) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);
        return schema;
    }

    static JsonObject string(String description) {
        JsonObject prop = new JsonObject();
        prop.addProperty("type", "string");
        prop.addProperty("description", description);
        return prop;
    }

    static JsonObject integer(String description) {
        JsonObject prop = new JsonObject();
        prop.addProperty("type", "integer");
        prop.addProperty("description", description);
        return prop;
    }

    static JsonObject bool(String description) {
        JsonObject prop = new JsonObject();
        prop.addProperty("type", "boolean");
        prop.addProperty("description", description);
        return prop;
    }

    static JsonObject array(String description) {
        JsonObject prop = new JsonObject();
        prop.addProperty("type", "array");
        prop.addProperty("description", description);
        return prop;
    }

    static void addPaginationProps(JsonObject props) {
        props.add("cursor", string("Opaque pagination cursor returned as nextCursor."));
        props.add("limit", integer("Maximum items to return (default 50, max 200)."));
    }

    static String str(JsonObject args, String key) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull() || !args.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = args.get(key).getAsString();
        return value.isBlank() ? null : value;
    }

    static Integer intArg(JsonObject args, String key) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull() || !args.get(key).isJsonPrimitive()) {
            return null;
        }
        return args.get(key).getAsInt();
    }
}
