package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.LineKind;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.Result;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.SideKind;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.SideRow;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResponseDiffTest {

    @Test
    void detectsIdenticalAndChangedResponsesAcrossHeadersAndFormattedJson() {
        ResponseData left = new ResponseData(
                200, "OK", 150, 50, 120, 1,
                List.of(new KeyValue("Content-Type", "application/json", true)),
                List.of(),
                "{\"id\":1,\"status\":\"draft\"}");
        ResponseData rightSame = new ResponseData(
                200, "OK", 110, 40, 120, 1,
                List.of(new KeyValue("Content-Type", "application/json", true)),
                List.of(),
                "{ \"id\": 1, \"status\": \"draft\" }");

        Result identical = ResponseDiff.compare(left, rightSame);
        assertFalse(identical.hasChanges());
        assertEquals(-40, identical.millisDelta());

        ResponseData rightChanged = new ResponseData(
                201, "Created", 210, 60, 145, 1,
                List.of(
                        new KeyValue("Content-Type", "application/json", true),
                        new KeyValue("X-Request-Id", "req-9", true)),
                List.of(),
                "{\"id\":1,\"status\":\"published\"}");

        Result changed = ResponseDiff.compare(left, rightChanged);
        assertTrue(changed.hasChanges());
        assertEquals(200, changed.baselineStatus());
        assertEquals(201, changed.currentStatus());
        assertEquals(1, changed.headerChanges().size());
        assertEquals(LineKind.ADDED, changed.headerChanges().get(0).kind());
        assertEquals(1, changed.addedCount());
        assertEquals(1, changed.removedCount());
    }

    @Test
    void alignsChangedAndUnbalancedRowsForSideBySideHighlighting() {
        ResponseData left = new ResponseData(
                200, "OK", 100, 30, 80, 1, List.of(), List.of(),
                "{\n  \"status\": \"draft\",\n  \"legacy\": true\n}");
        ResponseData right = new ResponseData(
                200, "OK", 100, 30, 90, 1, List.of(), List.of(),
                "{\n  \"status\": \"published\"\n}");

        Result diff = ResponseDiff.compare(left, right);
        List<SideRow> rows = ResponseDiff.sideBySideRows(diff.bodyLines());

        List<SideRow> changed = rows.stream().filter(SideRow::isChanged).toList();
        assertEquals(2, changed.size());
        assertEquals(SideKind.REMOVED, changed.get(0).left().kind());
        assertEquals(SideKind.ADDED, changed.get(0).right().kind());
        assertEquals(SideKind.REMOVED, changed.get(1).left().kind());
        assertEquals(SideKind.EMPTY, changed.get(1).right().kind());
    }
}
