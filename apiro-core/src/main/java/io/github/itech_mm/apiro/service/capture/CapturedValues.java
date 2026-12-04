package io.github.itech_mm.apiro.service.capture;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CapturedValues {

    public record Entry(String name, String value, Capture.Store store, Long expiresAt) {

        public Entry(String name, String value, Capture.Store store) {
            this(name, value, store, null);
        }

        public boolean expired(Instant now) {
            return Expiry.isExpired(value, expiresAt, now);
        }
    }

    private CapturedValues() {
    }

    public static List<Entry> entries(LocalState state, SessionValues session, String environmentId) {
        Map<String, Entry> merged = new LinkedHashMap<>();
        state.captured(environmentId).forEach((name, value) ->
                merged.put(name, new Entry(name, value, Capture.Store.ENVIRONMENT,
                        state.capturedExpiry(environmentId, name))));
        session.snapshot(environmentId).forEach((name, value) ->
                merged.put(name, new Entry(name, value, Capture.Store.SESSION,
                        session.expiresAt(environmentId, name))));
        return List.copyOf(merged.values());
    }

    public static List<Variable> layer(LocalState state, SessionValues session, String environmentId) {
        List<Variable> variables = new ArrayList<>();
        for (Entry entry : entries(state, session, environmentId)) {
            variables.add(Variable.of(entry.name(), entry.value()));
        }
        return List.copyOf(variables);
    }
}
