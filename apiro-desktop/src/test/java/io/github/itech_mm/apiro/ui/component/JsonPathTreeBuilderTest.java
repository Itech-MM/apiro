package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.JsonNodeItem;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.ValueKind;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JsonPathTreeBuilderTest {

    @Test
    void buildsPathsAcrossObjectsArraysAndSpecialKeys() {
        String json = """
                {
                  "user": {
                    "id": 42,
                    "access-token": "tok_abc",
                    "active": true
                  },
                  "items": [
                    { "sku": "A-1" }
                  ]
                }
                """;
        Optional<JsonNodeItem> built = JsonPathTreeBuilder.tryBuild(json);
        assertTrue(built.isPresent());
        JsonNodeItem root = built.get();
        assertEquals("$", root.jsonPath());
        assertEquals(ValueKind.OBJECT, root.kind());

        JsonNodeItem user = root.children().get(0);
        assertEquals("$.user", user.jsonPath());
        assertEquals("$.user.id", user.children().get(0).jsonPath());
        assertEquals("42", user.children().get(0).rawValue());
        assertEquals("$.user['access-token']", user.children().get(1).jsonPath());
        assertEquals("tok_abc", user.children().get(1).rawValue());
        assertEquals(ValueKind.BOOLEAN, user.children().get(2).kind());

        JsonNodeItem items = root.children().get(1);
        assertEquals("$.items[0].sku", items.children().get(0).children().get(0).jsonPath());
        assertEquals("A-1", items.children().get(0).children().get(0).rawValue());
        assertEquals("access_token", JsonPathTreeBuilder.suggestedVarName(user.children().get(1)));
    }

    @Test
    void filtersTreeByKeyOrValueOrPathAndRejectsNonJson() {
        assertTrue(JsonPathTreeBuilder.tryBuild("<html>not json</html>").isEmpty());
        JsonNodeItem root = JsonPathTreeBuilder.tryBuild("{\"alpha\":{\"code\":\"xyz\"},\"beta\":123}").orElseThrow();
        JsonNodeItem filtered = JsonPathTreeBuilder.filterTree(root, "xyz").orElseThrow();
        assertEquals(1, filtered.children().size());
        assertEquals("alpha", filtered.children().get(0).keyLabel());
        assertEquals("$.alpha.code", filtered.children().get(0).children().get(0).jsonPath());
    }
}
