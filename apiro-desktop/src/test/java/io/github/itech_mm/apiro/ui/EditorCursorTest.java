package io.github.itech_mm.apiro.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.itech_mm.apiro.ui.EditorCursor.Position;
import org.junit.jupiter.api.Test;

class EditorCursorTest {

    @Test
    void formatsFirstLineAndColumnForEmptyOrZeroCaret() {
        assertEquals(EditorCursor.DEFAULT, EditorCursor.format(null));
        Position pos = EditorCursor.position(0, 0, offset -> 0, line -> 0);
        assertEquals("1:1", pos.format());
    }

    @Test
    void computesOneBasedLineAndColumnFromOffsetAndLineStart() {
        Position pos = EditorCursor.position(15, 25, offset -> 2, line -> 11);
        assertEquals(new Position(3, 5), pos);
        assertEquals("3:5", pos.format());
    }

    @Test
    void clampsOutOfRangeCaretOffsets() {
        Position negative = EditorCursor.position(-4, 10, offset -> 0, line -> 0);
        assertEquals("1:1", negative.format());

        Position pastEnd = EditorCursor.position(99, 10, offset -> 1, line -> 6);
        assertEquals("2:5", pastEnd.format());
    }
}
