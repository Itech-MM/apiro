package io.github.itech_mm.apiro.model;

import java.util.List;

public record HistoryPayload(String entryId, String method, String urlTemplate, String resolvedUrl,
                             List<KeyValue> requestHeaders, RequestBody requestBody, int status,
                             List<KeyValue> responseHeaders, String responseBodySnippet) {

    public static final int MAX_SNIPPET_CHARS = 65_536;

    public HistoryPayload {
        entryId = entryId == null ? "" : entryId;
        method = method == null ? "" : method;
        urlTemplate = urlTemplate == null ? "" : urlTemplate;
        resolvedUrl = resolvedUrl == null ? "" : resolvedUrl;
        requestHeaders = requestHeaders == null ? List.of() : List.copyOf(requestHeaders);
        requestBody = truncateBody(requestBody == null ? RequestBody.none() : requestBody);
        status = Math.max(0, status);
        responseHeaders = responseHeaders == null ? List.of() : List.copyOf(responseHeaders);
        responseBodySnippet = truncate(responseBodySnippet);
    }

    private static RequestBody truncateBody(RequestBody body) {
        String text = truncate(body.text());
        if (text.equals(body.text())) {
            return body;
        }
        return new RequestBody(body.type(), text, body.contentType(), body.charset(), body.form(), body.parts(),
                body.filePath());
    }

    private static String truncate(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.length() <= MAX_SNIPPET_CHARS ? text : text.substring(0, MAX_SNIPPET_CHARS);
    }
}
