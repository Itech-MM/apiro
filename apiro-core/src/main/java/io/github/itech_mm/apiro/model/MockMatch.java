package io.github.itech_mm.apiro.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record MockMatch(HttpMethod method, String path, List<KeyValue> query, List<KeyValue> headers,
                        List<Assertion> body, List<String> absentHeaders) {

    public MockMatch {
        path = path == null ? "" : path.trim();
        query = query == null ? List.of() : List.copyOf(query);
        headers = headers == null ? List.of() : List.copyOf(headers);
        body = body == null ? List.of() : List.copyOf(body);
        absentHeaders = normalizeNames(absentHeaders);
    }

    public MockMatch(HttpMethod method, String path, List<KeyValue> query, List<KeyValue> headers,
                     List<Assertion> body) {
        this(method, path, query, headers, body, null);
    }

    public static MockMatch of(HttpMethod method, String path) {
        return new MockMatch(method, path, null, null, null, null);
    }

    public MockMatch withAbsentHeaders(List<String> next) {
        return new MockMatch(method, path, query, headers, body, next);
    }

    private static List<String> normalizeNames(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        List<String> kept = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String name : names) {
            if (name == null) {
                continue;
            }
            String trimmed = name.trim();
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty() && !seen.contains(lower)) {
                seen.add(lower);
                kept.add(trimmed);
            }
        }
        return List.copyOf(kept);
    }
}
