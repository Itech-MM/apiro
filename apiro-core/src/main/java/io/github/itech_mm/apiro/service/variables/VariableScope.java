package io.github.itech_mm.apiro.service.variables;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class VariableScope {

    private static volatile Map<String, String> snapshot = Map.of();

    private static volatile Set<String> datasetVariables = Set.of();

    private VariableScope() {
    }

    public static void update(VariableResolver resolver) {
        update(resolver, Set.of());
    }

    public static void update(VariableResolver resolver, Collection<String> datasetNames) {
        if (resolver == null) {
            snapshot = Map.of();
            datasetVariables = Set.of();
            return;
        }
        Map<String, String> copy = new LinkedHashMap<>();
        for (String name : resolver.names()) {
            copy.put(name, resolver.value(name).orElse(""));
        }
        Set<String> dsCopy = new LinkedHashSet<>();
        if (datasetNames != null) {
            for (String name : datasetNames) {
                if (name != null && !name.isBlank()) {
                    String trimmed = name.trim();
                    dsCopy.add(trimmed);
                    copy.putIfAbsent(trimmed, "");
                }
            }
        }
        snapshot = Collections.unmodifiableMap(copy);
        datasetVariables = Collections.unmodifiableSet(dsCopy);
    }

    public static Map<String, String> current() {
        return snapshot;
    }

    public static Set<String> dataset() {
        return datasetVariables;
    }

    public static boolean isDatasetVariable(String name) {
        return name != null && datasetVariables.contains(name);
    }
}
