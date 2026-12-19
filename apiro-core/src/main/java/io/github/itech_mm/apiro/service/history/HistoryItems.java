package io.github.itech_mm.apiro.service.history;

import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RunRecord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class HistoryItems {

    public static final String SCENARIO_METHOD = "RUN";

    private HistoryItems() {
    }

    public static HistoryItem ofRequest(RequestHistoryEntry entry) {
        return new HistoryItem(HistoryItem.Kind.REQUEST, entry.requestId(), entry.requestName(), entry.method(),
                entry.urlTemplate(), entry.environmentName(), entry.sentAtMillis(), entry.status(), "",
                entry.failure(), entry.durationMillis(), entry.sizeBytes(), entry.mocked(), entry.mockRuleName(),
                entry.id(), entry.origin());
    }

    public static HistoryItem ofRun(String scenarioId, RunRecord run) {
        return new HistoryItem(HistoryItem.Kind.SCENARIO, scenarioId, run.scenarioName(), SCENARIO_METHOD,
                detail(run), run.environmentName(), run.startedAt(), 0, run.state(), "", run.millis(), 0,
                run.mocked(), "", run.id(), run.origin());
    }

    public static List<HistoryItem> merge(List<HistoryItem> requests, List<HistoryItem> runs) {
        List<HistoryItem> merged = new ArrayList<>(requests.size() + runs.size());
        merged.addAll(requests);
        merged.addAll(runs);
        merged.sort(Comparator.comparingLong(HistoryItem::sentAtMillis).reversed());
        return List.copyOf(merged);
    }

    public static List<HistoryItem> matching(List<HistoryItem> items, String filter) {
        String needle = filter == null ? "" : filter.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return items;
        }
        return items.stream().filter(item -> text(item).contains(needle)).toList();
    }

    private static String detail(RunRecord run) {
        String steps = run.count("PASSED") + "/" + run.steps().size() + " steps passed";
        return run.message().isBlank() ? steps : steps + " \u00b7 " + run.message();
    }

    private static String text(HistoryItem item) {
        String status = item.status() > 0 ? String.valueOf(item.status()) : "";
        String kind = item.scenario() ? "scenario" : "";
        String mockTag = item.mocked() ? "mock" : "";
        String originTag = item.origin().isBlank() ? "" : item.origin();
        return String.join("\n", item.name(), item.method(), item.detail(), item.environmentName(), status,
                item.state(), item.failure(), kind, mockTag, item.mockRuleName(), originTag).toLowerCase(Locale.ROOT);
    }
}
