package io.github.itech_mm.apiro.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CurrentRequestRowsTest {

    @Test
    void clearingPreviousHandlersDoesNotRemoveNewerHandlers() {
        CurrentRequestRows rows = new CurrentRequestRows();
        AtomicInteger oldCalls = new AtomicInteger();
        AtomicInteger newCalls = new AtomicInteger();

        Runnable oldBefore = oldCalls::incrementAndGet;
        Runnable newBefore = newCalls::incrementAndGet;
        rows.setOpener(oldBefore);
        rows.setOpener(newBefore);
        rows.clearOpener(oldBefore);
        rows.open();
        assertEquals(0, oldCalls.get());
        assertEquals(1, newCalls.get());

        rows.clearOpener(newBefore);
        rows.open();
        assertEquals(1, newCalls.get());

        Runnable oldAfter = oldCalls::incrementAndGet;
        Runnable newAfter = newCalls::incrementAndGet;
        rows.setAfterResponseOpener(oldAfter);
        rows.setAfterResponseOpener(newAfter);
        rows.clearAfterResponseOpener(oldAfter);
        rows.openAfterResponse();
        assertEquals(0, oldCalls.get());
        assertEquals(2, newCalls.get());

        Runnable oldCleared = oldCalls::incrementAndGet;
        Runnable newCleared = newCalls::incrementAndGet;
        rows.setCapturedClearedHandler(oldCleared);
        rows.setCapturedClearedHandler(newCleared);
        rows.clearCapturedClearedHandler(oldCleared);
        rows.capturedCleared();
        assertEquals(0, oldCalls.get());
        assertEquals(3, newCalls.get());
    }
}
