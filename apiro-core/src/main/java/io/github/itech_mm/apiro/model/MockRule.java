package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.UUID;

public record MockRule(String id, String name, boolean enabled, int priority, Source source, String endpointId,
                       MockMatch match, List<MockResponse> responses, String generatedHash, boolean edited,
                       Drift drift, ManifestSnapshot latestManifest) {

    public enum Source {
        MANUAL, CAPTURED, MANIFEST
    }

    public enum Drift {
        NONE, OUT_OF_DATE, ENDPOINT_REMOVED
    }

    public record ManifestSnapshot(String name, MockMatch match, List<MockResponse> responses, String generatedHash) {

        public ManifestSnapshot {
            name = name == null ? "" : name;
            match = match == null ? MockMatch.of(null, "") : match;
            responses = responses == null ? List.of() : List.copyOf(responses);
            generatedHash = generatedHash == null ? "" : generatedHash;
        }

        public static ManifestSnapshot from(MockRule rule) {
            return new ManifestSnapshot(rule.name(), rule.match(), rule.responses(), rule.generatedHash());
        }
    }

    public MockRule {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        source = source == null ? Source.MANUAL : source;
        endpointId = endpointId == null ? "" : endpointId;
        match = match == null ? MockMatch.of(null, "") : match;
        responses = responses == null ? List.of() : List.copyOf(responses);
        generatedHash = generatedHash == null ? "" : generatedHash;
        drift = drift == null ? Drift.NONE : drift;
        latestManifest = drift == Drift.OUT_OF_DATE ? latestManifest : null;
    }

    public MockRule(String id, String name, boolean enabled, int priority, Source source, String endpointId,
                    MockMatch match, List<MockResponse> responses, String generatedHash, boolean edited) {
        this(id, name, enabled, priority, source, endpointId, match, responses, generatedHash, edited, Drift.NONE, null);
    }

    public MockRule withEnabled(boolean next) {
        return new MockRule(id, name, next, priority, source, endpointId, match, responses, generatedHash, edited,
                drift, latestManifest);
    }

    public MockRule withPriority(int next) {
        return new MockRule(id, name, enabled, next, source, endpointId, match, responses, generatedHash, edited,
                drift, latestManifest);
    }

    public MockRule withResponses(List<MockResponse> next) {
        return new MockRule(id, name, enabled, priority, source, endpointId, match, next, generatedHash, edited,
                drift, latestManifest);
    }

    public MockRule withDrift(Drift nextDrift, ManifestSnapshot nextLatest) {
        return new MockRule(id, name, enabled, priority, source, endpointId, match, responses, generatedHash, edited,
                nextDrift, nextLatest);
    }

    public MockRule regenerated() {
        if (latestManifest == null) {
            return new MockRule(id, name, enabled, priority, source, endpointId, match, responses, generatedHash, false,
                    Drift.NONE, null);
        }
        return new MockRule(id, latestManifest.name(), enabled, priority, Source.MANIFEST, endpointId,
                latestManifest.match(), latestManifest.responses(), latestManifest.generatedHash(), false,
                Drift.NONE, null);
    }

    public static MockRule of(String name, MockMatch match, MockResponse... responses) {
        return new MockRule(null, name, true, 0, null, null, match, List.of(responses), null, false);
    }
}
