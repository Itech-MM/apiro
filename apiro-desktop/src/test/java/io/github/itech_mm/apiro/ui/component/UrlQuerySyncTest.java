package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.KeyValue;
import java.util.List;
import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.junit.jupiter.api.Test;

class UrlQuerySyncTest {

    @Test
    void parseAndStripPreserveVariablesAndFragments() {
        String url = "${baseUrl}/users?page=1&sort=${order}#results";
        assertEquals("${baseUrl}/users#results", UrlQuerySync.stripQuery(url));
        assertEquals(List.of(new KeyValue("page", "1", true), new KeyValue("sort", "${order}", true)),
                UrlQuerySync.parseUrlQuery(url));
    }

    @Test
    void formatUrlSkipsDisabledAndBlankRows() {
        List<KeyValue> query = List.of(
                new KeyValue("page", "1", true),
                new KeyValue("debug", "true", false),
                new KeyValue("", "ignored", true),
                new KeyValue("limit", "25", true));
        assertEquals("https://example.com/items?page=1&limit=25#top",
                UrlQuerySync.formatUrl("https://example.com/items?old=9#top", query));
        assertEquals("https://example.com/items#top",
                UrlQuerySync.formatUrl("https://example.com/items?old=9#top",
                        List.of(new KeyValue("debug", "true", false))));
    }

    @Test
    void applyUrlToRowsUpdatesInPlaceAndPreservesDisabledRows() {
        ObservableList<KeyValueRow> rows = FXCollections.observableArrayList(
                row -> new Observable[]{row.keyProperty(), row.valueProperty(), row.enabledProperty()});
        KeyValueRow disabled = new KeyValueRow("debug", "true", false);
        KeyValueRow page = new KeyValueRow("page", "1", true);
        KeyValueRow blank = new KeyValueRow();
        rows.addAll(disabled, page, blank);

        UrlQuerySync.applyUrlToRows("https://example.com/users?page=2&size=50", rows);

        assertEquals(4, rows.size());
        assertFalse(rows.get(0).isEnabled());
        assertEquals("debug", rows.get(0).getKey());
        assertEquals("page", rows.get(1).getKey());
        assertEquals("2", rows.get(1).getValue());
        assertEquals("size", rows.get(2).getKey());
        assertEquals("50", rows.get(2).getValue());
        assertTrue(rows.get(2).isEnabled());
        assertEquals("", rows.get(3).getKey());

        UrlQuerySync.applyUrlToRows("https://example.com/users", rows);

        assertEquals(2, rows.size());
        assertEquals("debug", rows.get(0).getKey());
        assertFalse(rows.get(0).isEnabled());
        assertEquals("", rows.get(1).getKey());
    }

    @Test
    void mergeInitialQueryAvoidsDuplicates() {
        List<KeyValue> merged = UrlQuerySync.mergeInitialQuery(
                "https://example.com/users?page=1&filter=active",
                List.of(new KeyValue("page", "1", true), new KeyValue("token", "abc", false)));
        assertEquals(List.of(
                new KeyValue("page", "1", true),
                new KeyValue("token", "abc", false),
                new KeyValue("filter", "active", true)), merged);
    }
}
