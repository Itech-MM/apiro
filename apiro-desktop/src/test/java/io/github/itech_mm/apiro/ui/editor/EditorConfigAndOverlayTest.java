package io.github.itech_mm.apiro.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.code_editor.language.LineTokens;
import io.github.itech_framework.code_editor.language.Token;
import io.github.itech_framework.code_editor.language.Tokenizer;
import io.github.itech_framework.code_editor.language.TokenizerState;
import io.github.itech_mm.apiro.service.editor.EditorConfig;
import io.github.itech_mm.apiro.service.editor.EditorConfig.LanguageConfig;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EditorConfigAndOverlayTest {

    @Test
    void roundTripsJsonAndResolvesOverrides() {
        EditorConfig config = new EditorConfig(
                EditorConfig.CURRENT_VERSION,
                "JetBrains Mono",
                14,
                2,
                true,
                true,
                true,
                Map.of("token-keyword", "#c678dd", "background", "#1e1e2e"),
                Map.of("xml", new LanguageConfig("xml", 4, false, List.of("SOAPAction", "Envelope"))));

        EditorConfig restored = EditorConfig.fromJson(config.toJson());
        assertEquals("JetBrains Mono", restored.fontFamily());
        assertEquals(14.0, restored.fontSize());
        assertEquals(4, restored.effectiveTabSize("xml"));
        assertFalse(restored.effectiveInsertSpaces("xml"));
        assertTrue(restored.effectiveInsertSpaces("json"));
        assertEquals("xml", restored.effectiveFormatter("xml"));
        assertEquals(List.of("SOAPAction", "Envelope"), restored.language("xml").keywords());
        assertEquals("", EditorConfig.validate(restored, Set.of("token-keyword", "background")));
    }

    @Test
    void rejectsUnknownColorTokenOrBadHex() {
        EditorConfig badColor = new EditorConfig(1, "", 13, 2, true, true, false,
                Map.of("token-keyword", "not-a-color"), Map.of());
        assertFalse(EditorConfig.validate(badColor, Set.of("token-keyword")).isEmpty());

        EditorConfig badToken = new EditorConfig(1, "", 13, 2, true, true, false,
                Map.of("token-nope", "#ffffff"), Map.of());
        assertFalse(EditorConfig.validate(badToken, Set.of("token-keyword")).isEmpty());
    }

    @Test
    void overlaysCustomKeywordsWithoutOverwritingExistingTokens() {
        TokenizerState state0 = new TokenizerState() {
        };
        Tokenizer base = new Tokenizer() {
            @Override
            public TokenizerState initialState() {
                return state0;
            }

            @Override
            public LineTokens tokenize(String line, TokenizerState state) {
                int q = line.indexOf('"');
                if (q >= 0) {
                    return new LineTokens(List.of(new Token(q, line.length(), "string")), state);
                }
                return new LineTokens(List.of(), state);
            }
        };
        KeywordOverlayTokenizer overlay = new KeywordOverlayTokenizer(base, List.of("customKw"));
        LineTokens tokens = overlay.tokenize("customKw \"customKw\"", overlay.initialState());
        assertEquals(2, tokens.tokens().size());
        assertEquals("keyword", tokens.tokens().get(0).scope());
        assertEquals(0, tokens.tokens().get(0).start());
        assertEquals("string", tokens.tokens().get(1).scope());
    }

    @Test
    void parsesKeywordsColorsAndPartialJsonDefaults() {
        assertFalse(EditorConfig.isValidColor("#fff8"));
        assertTrue(EditorConfig.isValidColor("#ffffff80"));
        assertTrue(EditorConfig.isValidColor("rgba(30, 30, 46, 0.8)"));
        assertTrue(EditorConfig.isValidColor("rgb(255, 128, 0)"));
        assertFalse(EditorConfig.isValidColor("rgba(30, 30, 46, 1.5)"));
        assertEquals(List.of("SELECT", "FROM", "WHERE", "JOIN"), EditorConfig.parseKeywords("SELECT, FROM  WHERE\nJOIN"));

        EditorConfig partial = EditorConfig.fromJson("{\"fontSize\": 15}");
        assertEquals(15.0, partial.fontSize());
        assertEquals(EditorConfig.DEFAULT_TAB_SIZE, partial.tabSize());
        assertTrue(partial.insertSpaces());
        assertTrue(partial.showLineNumbers());
        assertFalse(partial.highlightCurrentLine());
    }
}
