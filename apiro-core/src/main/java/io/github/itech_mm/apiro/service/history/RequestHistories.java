package io.github.itech_mm.apiro.service.history;

import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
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
        return of(sent, environmentName, sentAtMillis, elapsedMillis, outcome, false);
    }

    public static Optional<RequestHistoryEntry> of(RequestItem sent, String environmentName, long sentAtMillis,
                                                   long elapsedMillis, SendOutcome outcome, boolean mockedEnvironment) {
        if (outcome instanceof SendOutcome.Done done) {
            ResponseData data = done.result().response();
            boolean mocked = mockedEnvironment || done.result().mocked();
            return Optional.of(new RequestHistoryEntry(null, sent.id(), sent.name(), sent.method().name(),
                    sent.url(), environmentName, sentAtMillis, data.status(), data.totalMillis(), data.sizeBytes(),
                    null, mocked, done.result().mockRuleName()));
        }
        if (outcome instanceof SendOutcome.Failed failed) {
            return Optional.of(new RequestHistoryEntry(null, sent.id(), sent.name(), sent.method().name(),
                    sent.url(), environmentName, sentAtMillis, 0, elapsedMillis, 0, failed.kind().name(),
                    mockedEnvironment, ""));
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
        return String.join("\n", entry.requestName(), entry.method(), entry.urlTemplate(), entry.environmentName(),
                status, entry.failure()).toLowerCase(Locale.ROOT);
    }
}
