package io.github.itech_mm.apiro.ui.page.history;

import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.history.HistoryItems;
import java.util.List;
import java.util.Locale;

public final class HistoryFilter {

    public enum KindFilter {
        ALL("All"),
        REQUESTS("Requests"),
        SCENARIOS("Scenarios"),
        MOCKED("Mocked");

        private final String label;

        KindFilter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum StatusFilter {
        ALL("All"),
        SUCCESS("2xx"),
        REDIRECT("3xx"),
        CLIENT_ERROR("4xx"),
        SERVER_OR_ERROR("5xx / Err");

        private final String label;

        StatusFilter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Summary(int totalCount, int shownCount, int errorCount, long averageMillis) {
    }

    private HistoryFilter() {
    }

    public static List<HistoryItem> filter(List<HistoryItem> items, String query, KindFilter kind,
                                           StatusFilter status, String method) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<HistoryItem> textMatched = HistoryItems.matching(items, query);
        KindFilter effectiveKind = kind == null ? KindFilter.ALL : kind;
        StatusFilter effectiveStatus = status == null ? StatusFilter.ALL : status;
        String effectiveMethod = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        if (effectiveMethod.equals("ALL") || effectiveMethod.equals("ALL METHODS")) {
            effectiveMethod = "";
        }
        String targetMethod = effectiveMethod;
        return textMatched.stream()
                .filter(item -> matchesKind(item, effectiveKind))
                .filter(item -> matchesStatus(item, effectiveStatus))
                .filter(item -> targetMethod.isEmpty() || item.method().equalsIgnoreCase(targetMethod))
                .toList();
    }

    public static Summary summarize(List<HistoryItem> all, List<HistoryItem> shown) {
        int total = all == null ? 0 : all.size();
        if (shown == null || shown.isEmpty()) {
            return new Summary(total, 0, 0, 0L);
        }
        int errors = 0;
        long totalMillis = 0L;
        for (HistoryItem item : shown) {
            if (isError(item)) {
                errors++;
            }
            totalMillis += Math.max(0L, item.durationMillis());
        }
        return new Summary(total, shown.size(), errors, Math.round((double) totalMillis / shown.size()));
    }

    public static boolean isError(HistoryItem item) {
        if (item == null) {
            return false;
        }
        if (item.scenario()) {
            return "FAILED".equalsIgnoreCase(item.state()) || "INVALID".equalsIgnoreCase(item.state());
        }
        return !item.failure().isBlank() || item.status() >= 400;
    }

    public static ResponseData toResponseData(HistoryItem item, HistoryPayload payload) {
        int status = payload != null && payload.status() > 0 ? payload.status() : (item == null ? 0 : item.status());
        long millis = item == null ? 0L : Math.max(0L, item.durationMillis());
        String body = payload == null ? "" : payload.responseBodySnippet();
        long size = item != null && item.sizeBytes() > 0
                ? item.sizeBytes()
                : body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        return new ResponseData(
                status,
                "",
                millis,
                0L,
                size,
                1,
                payload == null ? List.of() : payload.responseHeaders(),
                List.of(),
                body);
    }

    private static boolean matchesKind(HistoryItem item, KindFilter kind) {
        return switch (kind) {
            case ALL -> true;
            case REQUESTS -> !item.scenario();
            case SCENARIOS -> item.scenario();
            case MOCKED -> item.mocked();
        };
    }

    private static boolean matchesStatus(HistoryItem item, StatusFilter filter) {
        if (filter == StatusFilter.ALL) {
            return true;
        }
        if (item.scenario()) {
            return switch (filter) {
                case SUCCESS -> "PASSED".equalsIgnoreCase(item.state());
                case REDIRECT -> "CANCELLED".equalsIgnoreCase(item.state());
                case CLIENT_ERROR -> false;
                case SERVER_OR_ERROR -> "FAILED".equalsIgnoreCase(item.state())
                        || "INVALID".equalsIgnoreCase(item.state());
                case ALL -> true;
            };
        }
        int status = item.status();
        boolean hasFailure = !item.failure().isBlank();
        return switch (filter) {
            case SUCCESS -> !hasFailure && status >= 200 && status < 300;
            case REDIRECT -> !hasFailure && status >= 300 && status < 400;
            case CLIENT_ERROR -> !hasFailure && status >= 400 && status < 500;
            case SERVER_OR_ERROR -> hasFailure || status >= 500;
            case ALL -> true;
        };
    }
}
