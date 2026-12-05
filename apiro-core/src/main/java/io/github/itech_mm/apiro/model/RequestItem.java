package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.UUID;

public record RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                          List<KeyValue> headers, AuthConfig auth, RequestBody body,
                          RequestSettings settings, String manifestEndpointId, ImportedSnapshot imported,
                          List<ComputedVariable> computed, List<Capture> captures,
                          List<Prerequisite> prerequisites)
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
        captures = captures == null ? List.of() : List.copyOf(captures);
        prerequisites = prerequisites == null ? List.of() : List.copyOf(prerequisites);
    }

    public RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                       List<KeyValue> headers, AuthConfig auth, RequestBody body, RequestSettings settings,
                       String manifestEndpointId, ImportedSnapshot imported, List<ComputedVariable> computed,
                       List<Capture> captures) {
        this(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId, imported, computed,
                captures, null);
    }

    public RequestItem(String id, String name, HttpMethod method, String url, List<KeyValue> query,
                       List<KeyValue> headers, AuthConfig auth, RequestBody body, RequestSettings settings,
                       String manifestEndpointId, ImportedSnapshot imported, List<ComputedVariable> computed) {
        this(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId, imported, computed,
                null);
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

    public RequestItem withId(String next) {
        return new RequestItem(next, name, method, url, query, headers, auth, body, settings, manifestEndpointId,
                imported, computed, captures, prerequisites);
    }

    public RequestItem withName(String next) {
        return new RequestItem(id, next, method, url, query, headers, auth, body, settings, manifestEndpointId,
                imported, computed, captures, prerequisites);
    }

    public RequestItem withAuth(AuthConfig next) {
        return new RequestItem(id, name, method, url, query, headers, next, body, settings, manifestEndpointId,
                imported, computed, captures, prerequisites);
    }

    public RequestItem withBody(RequestBody next) {
        return new RequestItem(id, name, method, url, query, headers, auth, next, settings, manifestEndpointId,
                imported, computed, captures, prerequisites);
    }

    public RequestItem withManifest(String nextEndpointId, ImportedSnapshot nextImported) {
        return new RequestItem(id, name, method, url, query, headers, auth, body, settings, nextEndpointId,
                nextImported, computed, captures, prerequisites);
    }

    public RequestItem withComputed(List<ComputedVariable> next) {
        return new RequestItem(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId,
                imported, next, captures, prerequisites);
    }

    public RequestItem withCaptures(List<Capture> next) {
        return new RequestItem(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId,
                imported, computed, next, prerequisites);
    }

    public RequestItem withPrerequisites(List<Prerequisite> next) {
        return new RequestItem(id, name, method, url, query, headers, auth, body, settings, manifestEndpointId,
                imported, computed, captures, next);
    }

    public static RequestItem of(String name, HttpMethod method, String url) {
        return new RequestItem(null, name, method, url, null, null, null, null, null);
    }
}