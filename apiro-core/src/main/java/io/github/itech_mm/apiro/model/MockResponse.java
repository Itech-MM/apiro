package io.github.itech_mm.apiro.model;

import io.github.itech_mm.apiro.service.http.FailureKind;
import java.util.List;

public record MockResponse(int status, List<KeyValue> headers, String body, long delayMillis, FailureKind failure) {

    public MockResponse {
        status = status <= 0 ? 200 : status;
        headers = headers == null ? List.of() : List.copyOf(headers);
        body = body == null ? "" : body;
        delayMillis = Math.max(0, delayMillis);
    }

    public static MockResponse of(int status, String body) {
        return new MockResponse(status, null, body, 0, null);
    }
}
