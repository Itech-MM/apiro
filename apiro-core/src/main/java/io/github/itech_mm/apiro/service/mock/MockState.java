package io.github.itech_mm.apiro.service.mock;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class MockState {

    private final Map<String, Integer> calls = new ConcurrentHashMap<>();
    private final Set<String> revokedTokens = ConcurrentHashMap.newKeySet();

    int next(String ruleId) {
        return calls.merge(ruleId, 1, Integer::sum) - 1;
    }

    public void revokeToken(String token) {
        if (token == null) {
            return;
        }
        String trimmed = token.trim();
        if (!trimmed.isEmpty()) {
            revokedTokens.add(trimmed);
        }
    }

    public boolean isRevoked(String token) {
        if (token == null) {
            return false;
        }
        String trimmed = token.trim();
        return !trimmed.isEmpty() && revokedTokens.contains(trimmed);
    }

    public void reset() {
        calls.clear();
        revokedTokens.clear();
    }
}
