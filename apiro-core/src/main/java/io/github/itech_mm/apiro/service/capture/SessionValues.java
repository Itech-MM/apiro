package io.github.itech_mm.apiro.service.capture;

import java.util.LinkedHashMap;
import java.util.Map;

public final class SessionValues {

    private final Map<String, Map<String, String>> values = new LinkedHashMap<>();

    private final Map<String, Map<String, Long>> expiries = new LinkedHashMap<>();

    public synchronized void put(String environmentId, String name, String value) {
        put(environmentId, name, value, null);
    }

    public synchronized void put(String environmentId, String name, String value, Long expiresAt) {
        values.computeIfAbsent(environmentId, key -> new LinkedHashMap<>()).put(name, value);
        Map<String, Long> found = expiries.computeIfAbsent(environmentId, key -> new LinkedHashMap<>());
        if (expiresAt == null) {
            found.remove(name);
        } else {
            found.put(name, expiresAt);
        }
    }

    public synchronized Long expiresAt(String environmentId, String name) {
        return expiries.getOrDefault(environmentId, Map.of()).get(name);
    }

    public synchronized void remove(String environmentId, String name) {
        Map<String, Long> expiring = expiries.get(environmentId);
        if (expiring != null) {
            expiring.remove(name);
        }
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
        expiries.remove(environmentId);
    }

    public synchronized void clear() {
        values.clear();
        expiries.clear();
    }

    public synchronized Map<String, String> snapshot(String environmentId) {
        return new LinkedHashMap<>(values.getOrDefault(environmentId, Map.of()));
    }
}
