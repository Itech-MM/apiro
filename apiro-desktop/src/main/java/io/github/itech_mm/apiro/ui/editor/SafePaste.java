package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.CodeEditor;
import java.nio.ByteBuffer;
import java.util.Locale;
import javafx.application.Platform;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

public final class SafePaste {

    private static final String INSTALLED_KEY = "apiro.editor.safe.paste";

    private static final KeyCodeCombination PASTE_SHORTCUT =
            new KeyCodeCombination(KeyCode.V, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCodeCombination PASTE_SHIFT_INSERT =
            new KeyCodeCombination(KeyCode.INSERT, KeyCombination.SHIFT_DOWN);
    private static final KeyCodeCombination COPY_SHORTCUT =
            new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCodeCombination COPY_CTRL_INSERT =
            new KeyCodeCombination(KeyCode.INSERT, KeyCombination.CONTROL_DOWN);
    private static final KeyCodeCombination CUT_SHORTCUT =
            new KeyCodeCombination(KeyCode.X, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCodeCombination CUT_SHIFT_DELETE =
            new KeyCodeCombination(KeyCode.DELETE, KeyCombination.SHIFT_DOWN);

    private SafePaste() {
    }

    public static void install(CodeEditor editor) {
        if (editor == null || editor.getProperties().putIfAbsent(INSTALLED_KEY, Boolean.TRUE) != null) {
            return;
        }
        editor.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (isPaste(event)) {
                sanitizeClipboard();
            } else if (isCopyOrCut(event)) {
                Platform.runLater(SafePaste::sanitizeClipboard);
            }
        });
        editor.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> sanitizeClipboard());
    }

    private static boolean isPaste(KeyEvent event) {
        return PASTE_SHORTCUT.match(event) || PASTE_SHIFT_INSERT.match(event);
    }

    private static boolean isCopyOrCut(KeyEvent event) {
        return COPY_SHORTCUT.match(event)
                || COPY_CTRL_INSERT.match(event)
                || CUT_SHORTCUT.match(event)
                || CUT_SHIFT_DELETE.match(event);
    }

    private static void sanitizeClipboard() {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        if (!needsSanitize(clipboard)) {
            return;
        }
        String plain = clipboard.getString();
        if (plain == null) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(plain);
        clipboard.setContent(content);
    }

    private static boolean needsSanitize(Clipboard clipboard) {
        if (!clipboard.hasString() || clipboard.hasFiles() || clipboard.hasImage()) {
            return false;
        }
        for (DataFormat format : clipboard.getContentTypes()) {
            if (isStandardFormat(format)) {
                continue;
            }
            if (isRichTextFormat(format)) {
                return true;
            }
            try {
                if (clipboard.getContent(format) instanceof ByteBuffer) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStandardFormat(DataFormat format) {
        return DataFormat.PLAIN_TEXT.equals(format)
                || DataFormat.HTML.equals(format)
                || DataFormat.RTF.equals(format)
                || DataFormat.URL.equals(format)
                || DataFormat.IMAGE.equals(format)
                || DataFormat.FILES.equals(format);
    }

    private static boolean isRichTextFormat(DataFormat format) {
        if (format == null) {
            return false;
        }
        for (String id : format.getIdentifiers()) {
            if (id == null) {
                continue;
            }
            String lower = id.toLowerCase(Locale.ROOT);
            if (lower.contains("richtext") || lower.contains("fxmisc")) {
                return true;
            }
        }
        return false;
    }
}
