package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The result of comparing a manifest with a project. {@code scope} is the set of folder ids that were compared
 * (the empty string stands for the project root), or null when the whole project was compared.
 */
public record ManifestDiff(List<Updated> updated, List<Added> added, List<Removed> removed, int unchanged,
                           List<String> warnings, Set<String> scope, MockChanges mockChanges,
                           List<MockSync> mockSyncs, MockProfile seededProfile) {

    public enum Match {
        ID, ROUTE, HANDLER
    }

    public record Updated(String requestId, String requestName, Match match, List<String> changes,
                          RequestItem request, List<Variable> variables) {

        public Updated {
            changes = List.copyOf(changes);
            variables = List.copyOf(variables);
        }

        public String key() {
            return requestId;
        }
    }

    public record Added(String endpointId, String folderName, RequestItem request, List<Variable> variables,
                        AuthConfig folderAuth, List<MockRule> mocks) {

        public Added(String endpointId, String folderName, RequestItem request, List<Variable> variables,
                     AuthConfig folderAuth) {
            this(endpointId, folderName, request, variables, folderAuth, List.of());
        }

        public Added {
            variables = List.copyOf(variables);
            mocks = mocks == null ? List.of() : List.copyOf(mocks);
        }

        public String key() {
            return endpointId;
        }
    }

    public record Removed(String requestId, String requestName, String endpointId) {
    }

    public record MockChanges(List<MockRule> added, List<MockRule> regenerated,
                              List<MockRule> outOfDate, List<MockRule> endpointRemoved) {

        public static final MockChanges EMPTY = new MockChanges(List.of(), List.of(), List.of(), List.of());

        public MockChanges {
            added = added == null ? List.of() : List.copyOf(added);
            regenerated = regenerated == null ? List.of() : List.copyOf(regenerated);
            outOfDate = outOfDate == null ? List.of() : List.copyOf(outOfDate);
            endpointRemoved = endpointRemoved == null ? List.of() : List.copyOf(endpointRemoved);
        }

        public boolean hasChanges() {
            return !added.isEmpty() || !regenerated.isEmpty() || !outOfDate.isEmpty() || !endpointRemoved.isEmpty();
        }
    }

    public record MockSync(String acceptKey, List<MockRule> replacements, List<MockRule> added) {

        public MockSync {
            replacements = replacements == null ? List.of() : List.copyOf(replacements);
            added = added == null ? List.of() : List.copyOf(added);
        }
    }

    public ManifestDiff(List<Updated> updated, List<Added> added, List<Removed> removed, int unchanged,
                        List<String> warnings, Set<String> scope) {
        this(updated, added, removed, unchanged, warnings, scope, MockChanges.EMPTY, List.of(), null);
    }

    public ManifestDiff {
        updated = List.copyOf(updated);
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        warnings = List.copyOf(warnings);
        scope = scope == null ? null : Set.copyOf(scope);
        mockChanges = mockChanges == null ? MockChanges.EMPTY : mockChanges;
        mockSyncs = mockSyncs == null ? List.of() : List.copyOf(mockSyncs);
    }

    public boolean hasChanges() {
        return !updated.isEmpty() || !added.isEmpty() || !removed.isEmpty() || mockChanges.hasChanges();
    }

    public Set<String> applicableKeys() {
        Set<String> keys = new LinkedHashSet<>();
        updated.forEach(entry -> keys.add(entry.key()));
        added.forEach(entry -> keys.add(entry.key()));
        return keys;
    }
}
