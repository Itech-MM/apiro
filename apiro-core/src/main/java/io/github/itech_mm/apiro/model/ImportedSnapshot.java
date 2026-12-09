package io.github.itech_mm.apiro.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ImportedSnapshot(String method, String path, String url, Handler handler, List<Parameter> parameters,
                               String bodyContentType, String bodySchemaHash, String responseSchemaHash,
                               Map<String, ResponseSchema> responseSchemas) {

    public static final String ANY = "ANY";

    public record Handler(String className, String methodName, List<String> parameterTypes) {

        public Handler {
            className = className == null ? "" : className;
            methodName = methodName == null ? "" : methodName;
            parameterTypes = parameterTypes == null ? List.of() : List.copyOf(parameterTypes);
        }
    }

    public record Parameter(String name, String in, boolean required, String schemaHash) {

        public Parameter {
            name = name == null ? "" : name;
            in = in == null ? "" : in;
        }
    }

    public record ResponseSchema(String type, boolean nullable, List<String> required,
                                 Map<String, ResponseSchema> properties, ResponseSchema items) {

        public ResponseSchema {
            type = type == null || type.isBlank() ? "any" : type;
            required = required == null ? List.of() : List.copyOf(required);
            properties = properties == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        }
    }

    public ImportedSnapshot(String method, String path, String url, Handler handler, List<Parameter> parameters,
                            String bodyContentType, String bodySchemaHash, String responseSchemaHash) {
        this(method, path, url, handler, parameters, bodyContentType, bodySchemaHash, responseSchemaHash, null);
    }

    public ImportedSnapshot(String method, String path, String url, Handler handler, List<Parameter> parameters,
                            String bodyContentType, String bodySchemaHash) {
        this(method, path, url, handler, parameters, bodyContentType, bodySchemaHash, null, null);
    }

    public ImportedSnapshot {
        method = method == null ? "" : method;
        path = path == null ? "" : path;
        url = url == null ? "" : url;
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        responseSchemas = responseSchemas == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(responseSchemas));
    }

    public String routeKey() {
        return method.isEmpty() || path.isEmpty() ? null : method + " " + path;
    }

    public String handlerKey() {
        if (method.isEmpty() || handler == null || handler.className().isEmpty() || handler.methodName().isEmpty()) {
            return null;
        }
        return method + "#" + handler.className() + "." + handler.methodName() + "("
                + String.join(",", handler.parameterTypes()) + ")";
    }
}
