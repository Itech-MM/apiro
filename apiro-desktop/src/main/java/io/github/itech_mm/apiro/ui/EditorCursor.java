package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.code_editor.CodeEditor;
import java.util.function.IntUnaryOperator;

public final class EditorCursor {

    public static final String DEFAULT = "1:1";

    public record Position(int line, int column) {
        public String format() {
            return line + ":" + column;
        }
    }

    private EditorCursor() {
    }

    public static String format(CodeEditor editor) {
        if (editor == null) {
            return DEFAULT;
        }
        return position(editor.getCaretPosition(), editor.getLength(),
                editor::getLineOfOffset, editor::getLineStart).format();
    }

    public static Position position(int caretPosition, int length,
                                    IntUnaryOperator lineOfOffset, IntUnaryOperator lineStart) {
        int safeLength = Math.max(0, length);
        int clamped = Math.max(0, Math.min(caretPosition, safeLength));
        int lineIndex = Math.max(0, lineOfOffset.applyAsInt(clamped));
        int start = Math.max(0, Math.min(lineStart.applyAsInt(lineIndex), clamped));
        return new Position(lineIndex + 1, (clamped - start) + 1);
    }
}
