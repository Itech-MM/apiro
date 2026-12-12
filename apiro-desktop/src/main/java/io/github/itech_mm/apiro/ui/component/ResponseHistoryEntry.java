package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.ResponseData;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record ResponseHistoryEntry(
        String id,
        int status,
        String failure,
        long durationMillis,
        long sizeBytes,
        long sentAtMillis,
        String environmentName,
        boolean mocked,
        String mockRuleName,
        ResponseData responseData,
        boolean hasPayload) {

    public static final int MAX_ENTRIES = 50;

    public ResponseHistoryEntry {
        id = id == null ? "" : id;
        failure = failure == null ? "" : failure;
        durationMillis = Math.max(0L, durationMillis);
        sizeBytes = Math.max(0L, sizeBytes);
        sentAtMillis = Math.max(0L, sentAtMillis);
        environmentName = environmentName == null ? "" : environmentName;
        mockRuleName = mockRuleName == null ? "" : mockRuleName;
    }

    public boolean truncatedPayload() {
        return hasPayload && responseData != null
                && responseData.body().length() >= HistoryPayload.MAX_SNIPPET_CHARS;
    }

    public static List<ResponseHistoryEntry> forRequest(String requestId,
                                                        List<RequestHistoryEntry> entries,
                                                        Map<String, HistoryPayload> payloads) {
        if (requestId == null || requestId.isBlank() || entries == null || entries.isEmpty()) {
            return List.of();
        }
        Map<String, HistoryPayload> safePayloads = payloads == null ? Map.of() : payloads;
        List<RequestHistoryEntry> matching = new ArrayList<>();
        for (RequestHistoryEntry entry : entries) {
            if (entry != null && requestId.equals(entry.requestId())) {
                matching.add(entry);
            }
        }
        if (matching.isEmpty()) {
            return List.of();
        }
        matching.sort(Comparator.comparingLong(RequestHistoryEntry::sentAtMillis).reversed());
        int count = Math.min(matching.size(), MAX_ENTRIES);
        List<ResponseHistoryEntry> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            RequestHistoryEntry entry = matching.get(i);
            HistoryPayload payload = safePayloads.get(entry.id());
            boolean hasPayload = payload != null;
            ResponseData data = toResponseData(entry, payload);
            result.add(new ResponseHistoryEntry(
                    entry.id(),
                    entry.status(),
                    entry.failure(),
                    entry.durationMillis(),
                    entry.sizeBytes(),
                    entry.sentAtMillis(),
                    entry.environmentName(),
                    entry.mocked(),
                    entry.mockRuleName(),
                    data,
                    hasPayload));
        }
        return List.copyOf(result);
    }

    public static String diffSummary(ResponseData baseline, ResponseData current) {
        if (baseline == null || current == null) {
            return "";
        }
        ResponseDiff.Result result = ResponseDiff.compare(baseline, current);
        if (!result.hasChanges()) {
            return "identical";
        }
        return String.format(Locale.ROOT, "+%d/-%d", result.addedCount(), result.removedCount());
    }

    private static ResponseData toResponseData(RequestHistoryEntry entry, HistoryPayload payload) {
        if (payload == null) {
            return null;
        }
        int status = payload.status() > 0 ? payload.status() : entry.status();
        String body = payload.responseBodySnippet();
        long size = entry.sizeBytes() > 0
                ? entry.sizeBytes()
                : body.getBytes(StandardCharsets.UTF_8).length;
        return new ResponseData(
                status,
                "",
                entry.durationMillis(),
                0L,
                size,
                1,
                payload.responseHeaders(),
                List.of(),
                body);
    }
}
