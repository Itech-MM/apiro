package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.format.JsonPretty;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure diff engine comparing two HTTP responses (status, latency/size deltas, headers, and formatted body lines).
 */
public final class ResponseDiff {
    public enum LineKind {
        UNCHANGED,
        ADDED,
        REMOVED
    }

    public record DiffLine(LineKind kind, String text, int baselineLine, int currentLine) {
    }

    public enum SideKind {
        UNCHANGED,
        REMOVED,
        ADDED,
        EMPTY
    }

    public record SideCell(SideKind kind, int lineNumber, String text) {
        public SideCell {
            text = text == null ? "" : text;
        }
    }

    public record SideRow(SideCell left, SideCell right) {
        public boolean isChanged() {
            return left.kind() != SideKind.UNCHANGED || right.kind() != SideKind.UNCHANGED;
        }
    }

    public record HeaderDelta(LineKind kind, String name, String baselineValue, String currentValue) {
    }

    public record Result(
            int baselineStatus,
            int currentStatus,
            long millisDelta,
            long bytesDelta,
            List<HeaderDelta> headerChanges,
            List<DiffLine> bodyLines,
            int addedCount,
            int removedCount,
            boolean bodyTruncated) {
        public boolean hasChanges() {
            return baselineStatus != currentStatus || !headerChanges.isEmpty() || addedCount > 0 || removedCount > 0;
        }
    }

    private static final int MAX_DIFF_LINES = 2000;

    private ResponseDiff() {
    }

    public static Result compare(ResponseData baseline, ResponseData current) {
        ResponseData left = baseline == null ? emptyResponse() : baseline;
        ResponseData right = current == null ? emptyResponse() : current;

        List<HeaderDelta> headerChanges = diffHeaders(left.headers(), right.headers());
        String leftBody = formatBody(left.body());
        String rightBody = formatBody(right.body());
        List<String> leftLines = splitLines(leftBody);
        List<String> rightLines = splitLines(rightBody);

        boolean truncated = false;
        if (leftLines.size() > MAX_DIFF_LINES || rightLines.size() > MAX_DIFF_LINES) {
            truncated = true;
            leftLines = leftLines.subList(0, Math.min(leftLines.size(), MAX_DIFF_LINES));
            rightLines = rightLines.subList(0, Math.min(rightLines.size(), MAX_DIFF_LINES));
        }

        List<DiffLine> diffLines = computeLineDiff(leftLines, rightLines);
        int added = 0;
        int removed = 0;
        for (DiffLine line : diffLines) {
            if (line.kind() == LineKind.ADDED) {
                added++;
            } else if (line.kind() == LineKind.REMOVED) {
                removed++;
            }
        }
        return new Result(
                left.status(),
                right.status(),
                right.totalMillis() - left.totalMillis(),
                right.sizeBytes() - left.sizeBytes(),
                List.copyOf(headerChanges),
                List.copyOf(diffLines),
                added,
                removed,
                truncated);
    }

    public static List<SideRow> sideBySideRows(List<DiffLine> bodyLines) {
        if (bodyLines == null || bodyLines.isEmpty()) {
            return List.of();
        }
        List<SideRow> rows = new ArrayList<>(bodyLines.size());
        List<DiffLine> removedRun = new ArrayList<>();
        List<DiffLine> addedRun = new ArrayList<>();

        for (DiffLine line : bodyLines) {
            if (line.kind() == LineKind.REMOVED) {
                removedRun.add(line);
            } else if (line.kind() == LineKind.ADDED) {
                addedRun.add(line);
            } else {
                flushRuns(removedRun, addedRun, rows);
                rows.add(new SideRow(
                        new SideCell(SideKind.UNCHANGED, line.baselineLine(), line.text()),
                        new SideCell(SideKind.UNCHANGED, line.currentLine(), line.text())));
            }
        }
        flushRuns(removedRun, addedRun, rows);
        return List.copyOf(rows);
    }

    private static void flushRuns(List<DiffLine> removedRun, List<DiffLine> addedRun, List<SideRow> rows) {
        int count = Math.max(removedRun.size(), addedRun.size());
        for (int i = 0; i < count; i++) {
            SideCell left = i < removedRun.size()
                    ? new SideCell(SideKind.REMOVED, removedRun.get(i).baselineLine(), removedRun.get(i).text())
                    : new SideCell(SideKind.EMPTY, -1, "");
            SideCell right = i < addedRun.size()
                    ? new SideCell(SideKind.ADDED, addedRun.get(i).currentLine(), addedRun.get(i).text())
                    : new SideCell(SideKind.EMPTY, -1, "");
            rows.add(new SideRow(left, right));
        }
        removedRun.clear();
        addedRun.clear();
    }

    public static String formatBody(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String trimmed = raw.stripLeading();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return JsonPretty.format(raw).orElse(raw);
        }
        if (XmlPretty.looksLikeXml(trimmed)) {
            return XmlPretty.format(raw).orElse(raw);
        }
        return raw;
    }

    private static List<HeaderDelta> diffHeaders(List<KeyValue> left, List<KeyValue> right) {
        Map<String, List<String>> leftMap = groupHeaders(left);
        Map<String, List<String>> rightMap = groupHeaders(right);
        List<HeaderDelta> deltas = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : leftMap.entrySet()) {
            String key = entry.getKey();
            String oldVal = String.join(", ", entry.getValue());
            List<String> nextVals = rightMap.get(key);
            if (nextVals == null) {
                deltas.add(new HeaderDelta(LineKind.REMOVED, key, oldVal, ""));
            } else {
                String newVal = String.join(", ", nextVals);
                if (!Objects.equals(oldVal, newVal)) {
                    deltas.add(new HeaderDelta(LineKind.REMOVED, key, oldVal, newVal));
                    deltas.add(new HeaderDelta(LineKind.ADDED, key, oldVal, newVal));
                }
            }
        }
        for (Map.Entry<String, List<String>> entry : rightMap.entrySet()) {
            String key = entry.getKey();
            if (!leftMap.containsKey(key)) {
                deltas.add(new HeaderDelta(LineKind.ADDED, key, "", String.join(", ", entry.getValue())));
            }
        }
        return deltas;
    }

    private static Map<String, List<String>> groupHeaders(List<KeyValue> headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        if (headers == null) {
            return map;
        }
        for (KeyValue kv : headers) {
            if (kv.key() == null || kv.key().isBlank()) {
                continue;
            }
            map.computeIfAbsent(kv.key(), ignored -> new ArrayList<>()).add(kv.value());
        }
        return map;
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        return List.of(text.replace("\r\n", "\n").split("\n", -1));
    }

    private static List<DiffLine> computeLineDiff(List<String> a, List<String> b) {
        int m = a.size();
        int n = b.size();
        if (m == 0 && n == 0) {
            return List.of();
        }
        int[][] dp = new int[m + 1][n + 1];
        for (int i = m - 1; i >= 0; i--) {
            for (int j = n - 1; j >= 0; j--) {
                if (a.get(i).equals(b.get(j))) {
                    dp[i][j] = dp[i + 1][j + 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }
        List<DiffLine> result = new ArrayList<>(m + n);
        int i = 0;
        int j = 0;
        while (i < m && j < n) {
            if (a.get(i).equals(b.get(j))) {
                result.add(new DiffLine(LineKind.UNCHANGED, a.get(i), i + 1, j + 1));
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                result.add(new DiffLine(LineKind.REMOVED, a.get(i), i + 1, -1));
                i++;
            } else {
                result.add(new DiffLine(LineKind.ADDED, b.get(j), -1, j + 1));
                j++;
            }
        }
        while (i < m) {
            result.add(new DiffLine(LineKind.REMOVED, a.get(i), i + 1, -1));
            i++;
        }
        while (j < n) {
            result.add(new DiffLine(LineKind.ADDED, b.get(j), -1, j + 1));
            j++;
        }
        return result;
    }

    private static ResponseData emptyResponse() {
        return new ResponseData(0, "", 0, 0, 0, 1, List.of(), List.of(), "");
    }
}
