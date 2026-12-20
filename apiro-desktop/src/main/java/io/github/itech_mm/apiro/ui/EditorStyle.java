package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.theme.EditorTheme;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeFonts;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import java.util.HashSet;
import java.util.Set;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;

public final class EditorStyle {
    private static final String STYLESHEET = "/static/css/editor.css";
    private static final String LISTENER_KEY = "apiro.editor.theme.listener";
    private static final String ID_PREFIX = "apiro-";
    private static final String INSET_SUFFIX = "-inset";
    private static final Set<String> REGISTERED = new HashSet<>();

    private EditorStyle() {
    }

    public static void apply(CodeEditor editor) {
        follow(editor, null);
        editor.setFontSize(MonoFont.EDITOR_SIZE);
        editor.setHighlightCurrentLine(false);
        editor.getStylesheets().add(EditorStyle.class.getResource(STYLESHEET).toExternalForm());
    }

    public static void applyInset(CodeEditor editor) {
        editor.setFontSize(MonoFont.EDITOR_SIZE);
        editor.setHighlightCurrentLine(false);
        editor.getStylesheets().add(EditorStyle.class.getResource(STYLESHEET).toExternalForm());
        select(editor, ThemeManager.get().active(), null, true);
        listen(editor, null, true);
    }

    public static void follow(CodeEditor editor, String stockLightId) {
        select(editor, ThemeManager.get().active(), stockLightId, false);
        listen(editor, stockLightId, false);
    }

    public static void reapply(CodeEditor editor, boolean inset) {
        if (editor == null) {
            return;
        }
        select(editor, ThemeManager.get().active(), null, inset);
    }

    private static void listen(CodeEditor editor, String stockLightId, boolean inset) {
        ChangeListener<ThemeDefinition> listener = (observable, previous, theme) ->
                select(editor, theme, stockLightId, inset);
        editor.getProperties().put(LISTENER_KEY, listener);
        ThemeManager.get().activeProperty().addListener(new WeakChangeListener<>(listener));
    }

    private static void select(CodeEditor editor, ThemeDefinition theme, String stockLightId, boolean inset) {
        editor.setFontFamily(monoFamily(theme));
        if (stockLightId != null && !inset && ThemeCatalog.LIGHT_ID.equals(theme.id())) {
            editor.setTheme(stockLightId);
            return;
        }
        String id = ID_PREFIX + theme.revisionKey() + (inset ? INSET_SUFFIX : "");
        if (REGISTERED.add(id)) {
            editor.setTheme(build(id, theme, inset));
        } else {
            editor.setTheme(id);
        }
    }

    private static String monoFamily(ThemeDefinition theme) {
        ThemeDefinition base = ThemeManager.get().catalog().fallback(theme.base());
        ThemeFonts resolved = theme.fonts().resolve(base.fonts());
        return resolved.hasMono() ? resolved.mono() : MonoFont.family();
    }

    private static EditorTheme build(String id, ThemeDefinition theme, boolean inset) {
        EditorTheme.Builder builder = EditorTheme.builder(id, theme.name() + (inset ? " Inset" : ""),
                theme.base().dark()).extending(theme.editorBase());
        theme.editor().forEach((key, value) -> {
            if (!key.equals(ThemeDefinition.INSET_BACKGROUND)) {
                builder.color(key, value);
            }
        });
        String inner = theme.editor().get(ThemeDefinition.INSET_BACKGROUND);
        if (inset && inner != null) {
            builder.color("background", inner);
        }
        return builder.build();
    }
}
