package io.github.itech_mm.apiro.service.capture;

import java.util.LinkedHashMap;
import java.util.Map;

public final class SessionValues {

    private final Map<String, Map<String, String>> values = new LinkedHashMap<>();

    public synchronized void put(String environmentId, String name, String value) {
        values.computeIfAbsent(environmentId, key -> new LinkedHashMap<>()).put(name, value);
    }

    public synchronized void remove(String environmentId, String name) {
        Map<String, String> found = values.get(environmentId);
        if (found != null) {
            found.remove(name);
            if (found.isEmpty()) {
                values.remove(environmentId);
            }
        }
    }

    public synchronized void clear(String environmentId) {
        values.remove(environmentId);
    }

    public synchronized void clear() {
        values.clear();
    }

    public synchronized Map<String, String> snapshot(String environmentId) {
        return new LinkedHashMap<>(values.getOrDefault(environmentId, Map.of()));
    }
}
