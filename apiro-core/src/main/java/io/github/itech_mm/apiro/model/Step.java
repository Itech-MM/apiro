package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.UUID;

public record Step(String id, String requestId, String name, List<Extractor> extractors,
                   List<Assertion> assertions, List<KeyValue> headers, List<KeyValue> query,
                   String urlOverride, int delayMillis, OnFailure onFailure, double x, double y,
                   BodyOverride bodyOverride, AuthConfig auth, Kind kind, EndOutcome endOutcome,
                   String endMessage) {

    public enum Kind {
        REQUEST, END
    }

    public enum EndOutcome {
        FAIL, PASS
    }

    public Step {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        kind = kind == null ? Kind.REQUEST : kind;
        name = name == null ? "" : name;
        if (kind == Kind.END) {
            requestId = "";
            extractors = List.of();
            assertions = List.of();
            headers = List.of();
            query = List.of();
            urlOverride = "";
            delayMillis = 0;
            onFailure = null;
            bodyOverride = null;
            auth = null;
            endOutcome = endOutcome == null ? EndOutcome.FAIL : endOutcome;
            endMessage = endMessage == null ? "" : endMessage;
        } else {
            requestId = requestId == null ? "" : requestId;
            extractors = extractors == null ? List.of() : List.copyOf(extractors);
            assertions = assertions == null ? List.of() : List.copyOf(assertions);
            headers = headers == null ? List.of() : List.copyOf(headers);
            query = query == null ? List.of() : List.copyOf(query);
            urlOverride = urlOverride == null ? "" : urlOverride;
            delayMillis = Math.max(0, delayMillis);
            auth = auth == null || auth.isInherit() ? null : auth;
            endOutcome = null;
            endMessage = "";
        }
    }

    public Step(String id, String requestId, String name, List<Extractor> extractors,
                List<Assertion> assertions, List<KeyValue> headers, List<KeyValue> query,
                String urlOverride, int delayMillis, OnFailure onFailure, double x, double y,
                BodyOverride bodyOverride, AuthConfig auth) {
        this(id, requestId, name, extractors, assertions, headers, query, urlOverride, delayMillis, onFailure, x, y,
                bodyOverride, auth, Kind.REQUEST, null, "");
    }

    public Step(String id, String requestId, String name, List<Extractor> extractors,
                List<Assertion> assertions, List<KeyValue> headers, List<KeyValue> query,
                String urlOverride, int delayMillis, OnFailure onFailure, double x, double y,
                BodyOverride bodyOverride) {
        this(id, requestId, name, extractors, assertions, headers, query, urlOverride, delayMillis, onFailure, x, y,
                bodyOverride, null);
    }

    public Step(String id, String requestId, String name, List<Extractor> extractors,
                List<Assertion> assertions, List<KeyValue> headers, int delayMillis, OnFailure onFailure,
                double x, double y, BodyOverride bodyOverride) {
        this(id, requestId, name, extractors, assertions, headers, null, "", delayMillis, onFailure, x, y,
                bodyOverride);
    }

    public Step(String id, String requestId, String name, List<Extractor> extractors,
                List<Assertion> assertions, List<KeyValue> headers, int delayMillis, OnFailure onFailure,
                double x, double y) {
        this(id, requestId, name, extractors, assertions, headers, delayMillis, onFailure, x, y, null);
    }

    public Step(String id, String requestId, String name, List<Extractor> extractors,
                List<Assertion> assertions, int delayMillis, OnFailure onFailure, double x, double y) {
        this(id, requestId, name, extractors, assertions, null, delayMillis, onFailure, x, y);
    }

    public static Step of(String requestId, String name) {
        return new Step(null, requestId, name, null, null, null, 0, null, 0, 0);
    }

    public static Step end(String id, String name, EndOutcome outcome, String message, double x, double y) {
        return new Step(id, "", name, null, null, null, null, "", 0, null, x, y, null, null,
                Kind.END, outcome == null ? EndOutcome.FAIL : outcome, message == null ? "" : message);
    }

    public static Step end(String name, EndOutcome outcome, String message) {
        return end(null, name, outcome, message, 0, 0);
    }

    public boolean isEnd() {
        return kind == Kind.END;
    }

    public Step withAuth(AuthConfig next) {
        return new Step(id, requestId, name, extractors, assertions, headers, query, urlOverride, delayMillis,
                onFailure, x, y, bodyOverride, next, kind, endOutcome, endMessage);
    }

    public Step withEnd(String nextName, EndOutcome nextOutcome, String nextMessage) {
        return new Step(id, "", nextName, null, null, null, null, "", 0, null, x, y, null, null,
                Kind.END, nextOutcome == null ? EndOutcome.FAIL : nextOutcome, nextMessage == null ? "" : nextMessage);
    }

    public boolean hasManualPosition() {
        return x != 0 || y != 0;
    }

    public Step withPosition(double newX, double newY) {
        return new Step(id, requestId, name, extractors, assertions, headers, query, urlOverride, delayMillis,
                onFailure, newX, newY, bodyOverride, auth, kind, endOutcome, endMessage);
    }
}
