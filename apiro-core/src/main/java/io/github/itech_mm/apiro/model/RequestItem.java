package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.UUID;

public record RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                          List<KeyValue> headers, AuthConfig auth, RequestBody body,
                          RequestSettings settings, String manifestEndpointId, ImportedSnapshot imported,
                          List<ComputedVariable> computed)
        implements ProjectItem {

    public RequestItem {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        method = method == null ? HttpMethod.GET : method;
        url = url == null ? "" : url;
        query = query == null ? List.of() : List.copyOf(query);
        headers = headers == null ? List.of() : List.copyOf(headers);
        body = body == null ? RequestBody.none() : body;
        manifestEndpointId = manifestEndpointId == null || manifestEndpointId.isBlank() ? null : manifestEndpointId;
        computed = computed == null ? List.of() : List.copyOf(computed);
    }

    public RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                       List<KeyValue> headers, AuthConfig auth, RequestBody body, RequestSettings settings,
                       String manifestEndpointId, ImportedSnapshot imported) {
        this(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId, imported, null);
    }

    public RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                       List<KeyValue> headers, AuthConfig auth, RequestBody body, RequestSettings settings) {
        this(id, name, method, url, query, headers, auth, body, settings, null, null);
    }

    public static RequestItem of(String name, HttpMethod method, String url) {
        return new RequestItem(null, name, method, url, null, null, null, null, null);
    }
}