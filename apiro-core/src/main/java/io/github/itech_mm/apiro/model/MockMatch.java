package io.github.itech_mm.apiro.model;

import java.util.List;

public record MockMatch(HttpMethod method, String path, List<KeyValue> query, List<KeyValue> headers,
                        List<Assertion> body) {

    public MockMatch {
        path = path == null ? "" : path.trim();
        query = query == null ? List.of() : List.copyOf(query);
        headers = headers == null ? List.of() : List.copyOf(headers);
        body = body == null ? List.of() : List.copyOf(body);
    }

    public static MockMatch of(HttpMethod method, String path) {
        return new MockMatch(method, path, null, null, null);
    }
}
