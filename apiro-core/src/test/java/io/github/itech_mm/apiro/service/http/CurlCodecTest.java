package io.github.itech_mm.apiro.service.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class CurlCodecTest {

    @Test
    void parsesMultilinePostWithBearerAuthAndJsonBody() {
        String cmd = "curl -X POST 'https://api.example.com/v1/users?notify=true' \\\n"
                + "  -H 'Authorization: Bearer tok_live_123' \\\n"
                + "  -H 'Content-Type: application/json' \\\n"
                + "  -H 'X-Trace: abc' \\\n"
                + "  --data-raw '{\"name\":\"Ada\"}'";

        RequestItem item = CurlCodec.parse(cmd);

        assertEquals(HttpMethod.POST, item.method());
        assertEquals("https://api.example.com/v1/users", item.url());
        assertEquals(1, item.query().size());
        assertEquals("notify", item.query().get(0).key());
        assertEquals("true", item.query().get(0).value());
        assertNotNull(item.auth());
        assertEquals(AuthType.BEARER, item.auth().type());
        assertEquals("tok_live_123", item.auth().token());
        assertEquals(1, item.headers().size());
        assertEquals("X-Trace", item.headers().get(0).key());
        assertEquals(BodyType.JSON, item.body().type());
        assertEquals("{\"name\":\"Ada\"}", item.body().text());
    }

    @Test
    void parsesGetFlagAndCaretContinuationAndPreservesTemplateVars() {
        String cmd = "curl -G ^\r\n"
                + "  \"${baseUrl}/search?filter=active\" ^\r\n"
                + "  --data-urlencode \"q=${queryVar}\" ^\r\n"
                + "  -d \"page=2\"";

        RequestItem item = CurlCodec.parse(cmd);

        assertEquals(HttpMethod.GET, item.method());
        assertEquals("${baseUrl}/search", item.url());
        assertEquals(BodyType.NONE, item.body().type());
        assertEquals(3, item.query().size());
        assertEquals("filter", item.query().get(0).key());
        assertEquals("q", item.query().get(1).key());
        assertEquals("${queryVar}", item.query().get(1).value());
        assertEquals("page", item.query().get(2).key());
        assertEquals("2", item.query().get(2).value());
    }

    @Test
    void parsesMultipartFormPartsIncludingFiles() {
        String cmd = "curl -F \"file=@/tmp/avatar.png;type=image/png\" -F \"label=profile\" https://api.example.com/upload";

        RequestItem item = CurlCodec.parse(cmd);

        assertEquals(HttpMethod.POST, item.method());
        assertEquals(BodyType.MULTIPART, item.body().type());
        assertEquals(2, item.body().parts().size());
        assertEquals(PartKind.FILE, item.body().parts().get(0).kind());
        assertEquals("/tmp/avatar.png", item.body().parts().get(0).filePath());
        assertEquals(PartKind.TEXT, item.body().parts().get(1).kind());
        assertEquals("profile", item.body().parts().get(1).value());
    }

    @Test
    void formatsAndMasksSensitiveHeadersAndExplicitSecrets() {
        PreparedRequest prepared = new PreparedRequest(
                HttpMethod.POST,
                "https://api.example.com/items?secret=my-secret-val",
                List.of(
                        KeyValue.of("Authorization", "Bearer top-secret-token"),
                        KeyValue.of("X-Api-Key", "key_999"),
                        KeyValue.of("Content-Type", "application/json")),
                RequestBody.of(BodyType.JSON, "{\"token\":\"my-secret-val\"}"),
                RequestSettings.defaults(),
                List.of());

        String masked = CurlCodec.format(prepared, true, List.of("my-secret-val"));
        assertTrue(masked.contains("Bearer ***"));
        assertTrue(masked.contains("X-Api-Key: ***"));
        assertFalse(masked.contains("top-secret-token"));
        assertFalse(masked.contains("key_999"));
        assertFalse(masked.contains("my-secret-val"));

        String revealed = CurlCodec.format(prepared, false);
        assertTrue(revealed.contains("top-secret-token"));
        assertTrue(revealed.contains("key_999"));

        RequestItem roundtrip = CurlCodec.parse(revealed);
        assertEquals(HttpMethod.POST, roundtrip.method());
        assertEquals(AuthType.BEARER, roundtrip.auth().type());
        assertEquals("top-secret-token", roundtrip.auth().token());
        assertEquals(BodyType.JSON, roundtrip.body().type());
    }

    @Test
    void rejectsMalformedOrEmptyCommands() {
        assertThrows(IllegalArgumentException.class, () -> CurlCodec.parse("  "));
        assertThrows(IllegalArgumentException.class, () -> CurlCodec.parse("wget https://example.com"));
        assertThrows(IllegalArgumentException.class, () -> CurlCodec.parse("curl 'https://unterminated"));
    }
}
