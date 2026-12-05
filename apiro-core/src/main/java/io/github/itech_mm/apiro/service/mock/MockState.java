package io.github.itech_mm.apiro.service.mock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MockState {

    private final Map<String, Integer> calls = new ConcurrentHashMap<>();

    int next(String ruleId) {
        return calls.merge(ruleId, 1, Integer::sum) - 1;
    }

    public void reset() {
        calls.clear();
    }
}
