package io.github.itech_mm.apiro.service.history;

import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class RequestHistories {

    public static final int LIMIT = 200;

    private RequestHistories() {
    }

    public static Optional<RequestHistoryEntry> of(RequestItem sent, String environmentName, long sentAtMillis,
                                                   long elapsedMillis, SendOutcome outcome) {
        return of(sent, environmentName, sentAtMillis, elapsedMillis, outcome, false, "");
    }

    public static Optional<RequestHistoryEntry> of(RequestItem sent, String environmentName, long sentAtMillis,
                                                   long elapsedMillis, SendOutcome outcome, boolean mockedEnvironment) {
        return of(sent, environmentName, sentAtMillis, elapsedMillis, outcome, mockedEnvironment, "");
    }

    public static Optional<RequestHistoryEntry> of(RequestItem sent, String environmentName, long sentAtMillis,
                                                   long elapsedMillis, SendOutcome outcome, boolean mockedEnvironment,
                                                   String origin) {
        String safeOrigin = origin == null ? "" : origin;
        if (outcome instanceof SendOutcome.Done done) {
            ResponseData data = done.result().response();
            boolean mocked = mockedEnvironment || done.result().mocked();
            return Optional.of(new RequestHistoryEntry(null, sent.id(), sent.name(), sent.method().name(),
                    sent.url(), environmentName, sentAtMillis, data.status(), data.totalMillis(), data.sizeBytes(),
                    null, mocked, done.result().mockRuleName(), safeOrigin));
        }
        if (outcome instanceof SendOutcome.Failed failed) {
            return Optional.of(new RequestHistoryEntry(null, sent.id(), sent.name(), sent.method().name(),
                    sent.url(), environmentName, sentAtMillis, 0, elapsedMillis, 0, failed.kind().name(),
                    mockedEnvironment, "", safeOrigin));
        }
        return Optional.empty();
    }

    public static Optional<HistoryPayload> payloadOf(RequestHistoryEntry entry, RequestItem sent,
                                                     PreparedRequest prepared, SendOutcome outcome) {
        if (entry == null || outcome instanceof SendOutcome.Cancelled) {
            return Optional.empty();
        }
        String method = prepared != null ? prepared.method().name()
                : (sent != null ? sent.method().name() : entry.method());
        String urlTemplate = sent != null ? sent.url() : entry.urlTemplate();
        String resolvedUrl = prepared != null ? prepared.url()
                : (sent != null ? sent.url() : entry.urlTemplate());
        List<KeyValue> reqHeaders = prepared != null ? prepared.headers()
                : (sent != null ? sent.headers() : List.of());
        RequestBody reqBody = prepared != null ? prepared.body()
                : (sent != null ? sent.body() : RequestBody.none());
        if (outcome instanceof SendOutcome.Done done) {
            if (resolvedUrl.isBlank() && done.result().sent() != null && done.result().sent().uri() != null) {
                resolvedUrl = done.result().sent().uri();
            }
            ResponseData data = done.result().response();
            return Optional.of(new HistoryPayload(entry.id(), method, urlTemplate, resolvedUrl, reqHeaders, reqBody,
                    data.status(), data.headers(), data.body()));
        }
        if (outcome instanceof SendOutcome.Failed) {
            return Optional.of(new HistoryPayload(entry.id(), method, urlTemplate, resolvedUrl, reqHeaders, reqBody,
                    0, List.of(), ""));
        }
        return Optional.empty();
    }

    public static List<RequestHistoryEntry> add(List<RequestHistoryEntry> existing, RequestHistoryEntry next,
                                                int limit) {
        List<RequestHistoryEntry> merged = new ArrayList<>();
        merged.add(next);
        for (RequestHistoryEntry entry : existing) {
            if (!entry.id().equals(next.id())) {
                merged.add(entry);
            }
        }
        int keep = Math.max(1, limit);
        return List.copyOf(merged.size() > keep ? merged.subList(0, keep) : merged);
    }

    public static List<RequestHistoryEntry> matching(List<RequestHistoryEntry> entries, String filter) {
        String needle = filter == null ? "" : filter.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return entries;
        }
        return entries.stream().filter(entry -> text(entry).contains(needle)).toList();
    }

    private static String text(RequestHistoryEntry entry) {
        String status = entry.status() > 0 ? String.valueOf(entry.status()) : "";
        String originTag = entry.origin().isBlank() ? "" : entry.origin();
        return String.join("\n", entry.requestName(), entry.method(), entry.urlTemplate(), entry.environmentName(),
                status, entry.failure(), originTag).toLowerCase(Locale.ROOT);
    }
}
