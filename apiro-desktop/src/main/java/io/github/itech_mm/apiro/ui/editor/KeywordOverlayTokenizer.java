package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.language.LineTokens;
import io.github.itech_framework.code_editor.language.Token;
import io.github.itech_framework.code_editor.language.Tokenizer;
import io.github.itech_framework.code_editor.language.TokenizerState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KeywordOverlayTokenizer implements Tokenizer {

    private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_.:-]*");

    private final Tokenizer delegate;
    private final Set<String> keywords;

    public KeywordOverlayTokenizer(Tokenizer delegate, List<String> keywords) {
        this.delegate = delegate;
        this.keywords = new LinkedHashSet<>();
        if (keywords != null) {
            for (String word : keywords) {
                if (word != null && !word.isBlank()) {
                    this.keywords.add(word.trim());
                }
            }
        }
    }

    @Override
    public TokenizerState initialState() {
        return delegate.initialState();
    }

    @Override
    public LineTokens tokenize(String line, TokenizerState state) {
        LineTokens base = delegate.tokenize(line, state);
        if (keywords.isEmpty() || line == null || line.isEmpty()) {
            return base;
        }
        List<Token> additions = new ArrayList<>();
        Matcher matcher = WORD.matcher(line);
        while (matcher.find()) {
            String candidate = matcher.group();
            if (!keywords.contains(candidate)) {
                continue;
            }
            int start = matcher.start();
            int end = matcher.end();
            if (!overlapsProtected(base.tokens(), start, end)) {
                additions.add(new Token(start, end, "keyword"));
            }
        }
        if (additions.isEmpty()) {
            return base;
        }
        List<Token> merged = new ArrayList<>(base.tokens().size() + additions.size());
        merged.addAll(base.tokens());
        merged.addAll(additions);
        merged.sort(Comparator.comparingInt(Token::start).thenComparingInt(Token::end));
        return new LineTokens(merged, base.endState());
    }

    private static boolean overlapsProtected(List<Token> tokens, int start, int end) {
        for (Token token : tokens) {
            if (token.end() <= start) {
                continue;
            }
            if (token.start() >= end) {
                break;
            }
            return true;
        }
        return false;
    }
}
