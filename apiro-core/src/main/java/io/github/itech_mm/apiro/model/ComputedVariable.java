package io.github.itech_mm.apiro.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record ComputedVariable(String name, String function, Map<String, String> inputs, boolean enabled) {

    public ComputedVariable {
        name = name == null ? "" : name.trim();
        function = function == null || function.isBlank() ? "template" : function;
        Map<String, String> copy = new LinkedHashMap<>();
        if (inputs != null) {
            inputs.forEach((key, value) -> {
                if (key != null && value != null) {
                    copy.put(key, value);
                }
            });
        }
        inputs = Collections.unmodifiableMap(copy);
    }

    public static ComputedVariable of(String name, String function, Map<String, String> inputs) {
        return new ComputedVariable(name, function, inputs, true);
    }
}
