package io.github.itech_mm.apiro.service.compute;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Inputs {

    private final Map<String, String> values;

    private Inputs(Map<String, String> values) {
        this.values = values;
    }

    public static Inputs of(FunctionDescriptor descriptor, Map<String, String> given) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Parameter parameter : descriptor.parameters()) {
            String value = given.get(parameter.name());
            values.put(parameter.name(), value == null || value.isEmpty() ? parameter.defaultValue() : value);
        }
        return new Inputs(values);
    }

    public String text(String name) {
        return values.getOrDefault(name, "");
    }

    public String required(String name) {
        String value = text(name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException("'" + name + "' is required");
        }
        return value;
    }

    public long number(String name, long fallback) {
        String value = text(name).trim();
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("'" + name + "' must be a whole number, got: " + value);
        }
    }
}
