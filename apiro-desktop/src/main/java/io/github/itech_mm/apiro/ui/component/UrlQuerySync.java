package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.KeyValue;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.collections.ObservableList;

public final class UrlQuerySync {

    private UrlQuerySync() {
    }

    public static String stripQuery(String url) {
        String text = url == null ? "" : url;
        int hash = fragmentIndex(text);
        String beforeHash = hash >= 0 ? text.substring(0, hash) : text;
        String fragment = hash >= 0 ? text.substring(hash) : "";
        int query = beforeHash.indexOf('?');
        String base = query >= 0 ? beforeHash.substring(0, query) : beforeHash;
        return base + fragment;
    }

    public static String formatUrl(String baseOrFullUrl, List<KeyValue> query) {
        String text = baseOrFullUrl == null ? "" : baseOrFullUrl;
        int hash = fragmentIndex(text);
        String beforeHash = hash >= 0 ? text.substring(0, hash) : text;
        String fragment = hash >= 0 ? text.substring(hash) : "";
        int queryIndex = beforeHash.indexOf('?');
        String base = queryIndex >= 0 ? beforeHash.substring(0, queryIndex) : beforeHash;
        StringBuilder out = new StringBuilder(base);
        boolean first = true;
        if (query != null) {
            for (KeyValue entry : query) {
                if (!entry.enabled() || entry.key().isBlank()) {
                    continue;
                }
                out.append(first ? '?' : '&');
                out.append(entry.key()).append('=').append(entry.value());
                first = false;
            }
        }
        out.append(fragment);
        return out.toString();
    }

    public static String formatUrlFromRows(String baseOrFullUrl, List<KeyValueRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return stripQuery(baseOrFullUrl);
        }
        List<KeyValue> items = new ArrayList<>(rows.size());
        for (KeyValueRow row : rows) {
            items.add(row.toKeyValue());
        }
        return formatUrl(baseOrFullUrl, items);
    }

    public static List<KeyValue> parseUrlQuery(String url) {
        String text = url == null ? "" : url;
        int hash = fragmentIndex(text);
        String beforeHash = hash >= 0 ? text.substring(0, hash) : text;
        int queryIndex = beforeHash.indexOf('?');
        if (queryIndex < 0) {
            return List.of();
        }
        String rawQuery = beforeHash.substring(queryIndex + 1);
        if (rawQuery.isEmpty()) {
            return List.of();
        }
        List<KeyValue> parsed = new ArrayList<>();
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            if (key.isBlank()) {
                continue;
            }
            parsed.add(new KeyValue(key, value, true));
        }
        return List.copyOf(parsed);
    }

    public static List<KeyValue> mergeInitialQuery(String url, List<KeyValue> existing) {
        List<KeyValue> base = existing == null ? List.of() : existing;
        List<KeyValue> inline = parseUrlQuery(url);
        if (inline.isEmpty()) {
            return base;
        }
        List<KeyValue> merged = new ArrayList<>(base);
        Set<String> present = new LinkedHashSet<>();
        for (KeyValue item : base) {
            if (!item.key().isBlank()) {
                present.add(item.key() + "\0" + item.value());
            }
        }
        for (KeyValue item : inline) {
            if (present.add(item.key() + "\0" + item.value())) {
                merged.add(item);
            }
        }
        return List.copyOf(merged);
    }

    public static void applyUrlToRows(String url, ObservableList<KeyValueRow> rows) {
        List<KeyValue> parsed = parseUrlQuery(url);
        List<KeyValueRow> activeRows = new ArrayList<>();
        for (KeyValueRow row : rows) {
            if (row.isEnabled() && !row.getKey().isBlank()) {
                activeRows.add(row);
            }
        }
        if (samePairs(activeRows, parsed)) {
            return;
        }
        int shared = Math.min(activeRows.size(), parsed.size());
        for (int i = 0; i < shared; i++) {
            KeyValueRow row = activeRows.get(i);
            KeyValue target = parsed.get(i);
            if (!row.getKey().equals(target.key())) {
                row.keyProperty().set(target.key());
            }
            if (!row.getValue().equals(target.value())) {
                row.valueProperty().set(target.value());
            }
        }
        if (activeRows.size() > parsed.size()) {
            for (int i = activeRows.size() - 1; i >= parsed.size(); i--) {
                rows.remove(activeRows.get(i));
            }
        } else if (parsed.size() > activeRows.size()) {
            int insertAt = insertionIndex(rows);
            for (int i = shared; i < parsed.size(); i++) {
                KeyValue entry = parsed.get(i);
                rows.add(insertAt++, new KeyValueRow(entry.key(), entry.value(), true));
            }
        }
    }

    private static int insertionIndex(ObservableList<KeyValueRow> rows) {
        int lastNonBlank = -1;
        for (int i = 0; i < rows.size(); i++) {
            KeyValueRow row = rows.get(i);
            if (!row.getKey().isBlank() || !row.getValue().isBlank()) {
                lastNonBlank = i;
            }
        }
        return lastNonBlank + 1;
    }

    private static boolean samePairs(List<KeyValueRow> activeRows, List<KeyValue> parsed) {
        if (activeRows.size() != parsed.size()) {
            return false;
        }
        for (int i = 0; i < activeRows.size(); i++) {
            KeyValueRow row = activeRows.get(i);
            KeyValue entry = parsed.get(i);
            if (!row.getKey().equals(entry.key()) || !row.getValue().equals(entry.value())) {
                return false;
            }
        }
        return true;
    }

    private static int fragmentIndex(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '$' && i + 1 < text.length() && text.charAt(i + 1) == '{') {
                depth++;
                i++;
            } else if (c == '}' && depth > 0) {
                depth--;
            } else if (c == '#' && depth == 0) {
                return i;
            }
        }
        return -1;
    }
}
