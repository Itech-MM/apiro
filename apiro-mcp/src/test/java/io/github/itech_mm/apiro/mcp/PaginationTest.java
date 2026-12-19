package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PaginationTest {

    @Test
    void slicesPagesDeterministicallyWithOpaqueCursor() {
        List<String> items = List.of("a", "b", "c", "d", "e");
        Pagination.Page<String> first = Pagination.slice(items, null, 2);
        assertEquals(List.of("a", "b"), first.items());
        assertEquals(5, first.total());
        assertNotNull(first.nextCursor());

        Pagination.Page<String> second = Pagination.slice(items, first.nextCursor(), 2);
        assertEquals(List.of("c", "d"), second.items());
        assertNotNull(second.nextCursor());

        Pagination.Page<String> third = Pagination.slice(items, second.nextCursor(), 2);
        assertEquals(List.of("e"), third.items());
        assertNull(third.nextCursor());
    }

    @Test
    void clampsLimitsToBounds() {
        List<Integer> items = List.of(1, 2, 3);
        assertEquals(1, Pagination.slice(items, null, 0).items().size());
        assertEquals(3, Pagination.slice(items, null, 999).items().size());
    }

    @Test
    void rejectsMalformedCursor() {
        McpException error = assertThrows(McpException.class,
                () -> Pagination.slice(List.of("a"), "not-a-cursor", 10));
        assertEquals("VALIDATION", error.error().code());
        assertTrue(!error.error().hint().isBlank());
    }
}
