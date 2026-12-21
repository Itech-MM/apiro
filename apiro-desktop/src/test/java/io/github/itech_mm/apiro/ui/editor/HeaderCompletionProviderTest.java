package io.github.itech_mm.apiro.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.code_editor.completion.CompletionItem;
import java.util.List;
import org.junit.jupiter.api.Test;

class HeaderCompletionProviderTest {

    @Test
    void completesHeaderNamesByPrefixAndSubstring() {
        HeaderCompletionProvider names = HeaderCompletionProvider.forName();

        List<CompletionItem> content = names.complete("content-", 8);
        assertFalse(content.isEmpty());
        assertTrue(content.stream().allMatch(item -> item.label().toLowerCase().contains("content-")));
        assertTrue(content.get(0).label().startsWith("Content-"));
        int lastPrefix = -1;
        int firstSubstring = Integer.MAX_VALUE;
        for (int i = 0; i < content.size(); i++) {
            if (content.get(i).label().toLowerCase().startsWith("content-")) {
                lastPrefix = i;
            } else {
                firstSubstring = Math.min(firstSubstring, i);
            }
        }
        assertTrue(lastPrefix < firstSubstring);
        assertTrue(content.stream().anyMatch(item -> "Content-Type".equals(item.label())));
        assertTrue(content.stream().anyMatch(item -> "Content-Length".equals(item.label())));
        assertEquals(0, content.get(0).start());
        assertEquals(8, content.get(0).end());
        assertEquals(CompletionItem.Kind.KEYWORD, content.get(0).kind());

        List<CompletionItem> length = names.complete("length", 6);
        assertEquals("Content-Length", length.get(0).label());
    }

    @Test
    void completesHeaderValuesCaseInsensitivelyAndSupportsCommaLists() {
        HeaderCompletionProvider contentType = HeaderCompletionProvider.forValue(() -> "content-type");
        List<CompletionItem> json = contentType.complete("json", 4);
        assertFalse(json.isEmpty());
        assertTrue(json.stream().anyMatch(item -> "application/json".equals(item.insertText())));
        assertEquals(CompletionItem.Kind.WORD, json.get(0).kind());

        HeaderCompletionProvider auth = HeaderCompletionProvider.forValue(() -> "Authorization");
        List<CompletionItem> authAll = auth.complete("", 0);
        assertTrue(authAll.stream().anyMatch(item -> "Bearer ${token}".equals(item.insertText())));

        HeaderCompletionProvider cache = HeaderCompletionProvider.forValue(() -> "Cache-Control");
        String text = "no-cache, mu";
        List<CompletionItem> second = cache.complete(text, text.length());
        assertEquals(1, second.size());
        assertEquals("must-revalidate", second.get(0).insertText());
        assertEquals(10, second.get(0).start());
        assertEquals(text.length(), second.get(0).end());

        HeaderCompletionProvider unknown = HeaderCompletionProvider.forValue(() -> "X-Custom-Header");
        assertTrue(unknown.complete("abc", 3).isEmpty());
    }

    @Test
    void keepsVariableCompletionWorkingInsideHeaderValuesAndNames() {
        HeaderCompletionProvider auth = HeaderCompletionProvider.forValue(() -> "Authorization");
        String text = "Bearer ${$uu";
        List<CompletionItem> items = auth.complete(text, text.length());
        assertFalse(items.isEmpty());
        assertTrue(items.stream().anyMatch(item -> item.kind() == CompletionItem.Kind.VARIABLE));
    }
}
