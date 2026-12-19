package io.github.itech_mm.apiro.mcp;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

public final class Pagination {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    public record Page<T>(List<T> items, String nextCursor, int total) {
    }

    private Pagination() {
    }

    public static <T> Page<T> slice(List<T> all, String cursor, Integer requestedLimit) {
        return slice(all, cursor, requestedLimit, DEFAULT_LIMIT, MAX_LIMIT);
    }

    public static <T> Page<T> slice(List<T> all, String cursor, Integer requestedLimit, int defaultLimit,
                                    int maxLimit) {
        int limit = requestedLimit == null ? defaultLimit : Math.max(1, Math.min(maxLimit, requestedLimit));
        int offset = decode(cursor);
        int total = all.size();
        if (offset >= total) {
            return new Page<>(List.of(), null, total);
        }
        int end = Math.min(total, offset + limit);
        String nextCursor = end < total ? encode(end) : null;
        return new Page<>(List.copyOf(all.subList(offset, end)), nextCursor, total);
    }

    private static String encode(int offset) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("off:" + offset).getBytes(StandardCharsets.UTF_8));
    }

    private static int decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
            if (!raw.startsWith("off:")) {
                throw new McpException(McpError.validation(
                        "Invalid pagination cursor.",
                        "Pass the exact nextCursor value returned by the previous call, or omit cursor."));
            }
            int parsed = Integer.parseInt(raw.substring(4));
            return Math.max(0, parsed);
        } catch (IllegalArgumentException error) {
            throw new McpException(McpError.validation(
                    "Invalid pagination cursor.",
                    "Pass the exact nextCursor value returned by the previous call, or omit cursor."));
        }
    }
}
