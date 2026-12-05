package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.UUID;

public record MockRule(String id, String name, boolean enabled, int priority, Source source, String endpointId,
                       MockMatch match, List<MockResponse> responses, String generatedHash, boolean edited) {

    public enum Source {
        MANUAL, CAPTURED, MANIFEST
    }

    public MockRule {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        source = source == null ? Source.MANUAL : source;
        endpointId = endpointId == null ? "" : endpointId;
        match = match == null ? MockMatch.of(null, "") : match;
        responses = responses == null ? List.of() : List.copyOf(responses);
        generatedHash = generatedHash == null ? "" : generatedHash;
    }

    public MockRule withEnabled(boolean next) {
        return new MockRule(id, name, next, priority, source, endpointId, match, responses, generatedHash, edited);
    }

    public MockRule withPriority(int next) {
        return new MockRule(id, name, enabled, next, source, endpointId, match, responses, generatedHash, edited);
    }

    public MockRule withResponses(List<MockResponse> next) {
        return new MockRule(id, name, enabled, priority, source, endpointId, match, next, generatedHash, edited);
    }

    public static MockRule of(String name, MockMatch match, MockResponse... responses) {
        return new MockRule(null, name, true, 0, null, null, match, List.of(responses), null, false);
    }
}
