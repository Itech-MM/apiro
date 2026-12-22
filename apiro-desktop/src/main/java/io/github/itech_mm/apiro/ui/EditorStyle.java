package io.github.itech_mm.apiro.ui;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.language.LanguageRegistry;
import io.github.itech_framework.code_editor.theme.EditorTheme;
import io.github.itech_framework.code_editor.theme.ThemeRegistry;
import io.github.itech_framework.code_editor.theme.ThemeTokens;
import io.github.itech_mm.apiro.service.editor.EditorConfig;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeFonts;
import io.github.itech_mm.apiro.ui.editor.EditorConfigManager;
import io.github.itech_mm.apiro.ui.editor.SafePaste;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import java.util.HashSet;
import java.util.Set;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;

public final class EditorStyle {

    private static final String STYLESHEET = "/static/css/editor.css";
    private static final String LISTENER_KEY = "apiro.editor.theme.listener";
    private static final String CONFIG_LISTENER_KEY = "apiro.editor.config.listener";
    private static final String ID_PREFIX = "apiro-";
    private static final String INSET_SUFFIX = "-inset";
    private static final Set<String> REGISTERED = new HashSet<>();

    private EditorStyle() {
    }

    public static void apply(CodeEditor editor) {
        follow(editor, null);
        applyPreferences(editor, EditorConfigManager.get().active());
        editor.getStylesheets().add(EditorStyle.class.getResource(STYLESHEET).toExternalForm());
    }

    public static void applyInset(CodeEditor editor) {
        applyPreferences(editor, EditorConfigManager.get().active());
        editor.getStylesheets().add(EditorStyle.class.getResource(STYLESHEET).toExternalForm());
        select(editor, ThemeManager.get().active(), EditorConfigManager.get().active(), null, true);
        listen(editor, null, true);
    }

    public static void follow(CodeEditor editor, String stockLightId) {
        select(editor, ThemeManager.get().active(), EditorConfigManager.get().active(), stockLightId, false);
        listen(editor, stockLightId, false);
    }

    public static void reapply(CodeEditor editor, boolean inset) {
        if (editor == null) {
            return;
        }
        select(editor, ThemeManager.get().active(), null, inset);
    }

    private static void listen(CodeEditor editor, String stockLightId, boolean inset) {
        SafePaste.install(editor);
        ChangeListener<ThemeDefinition> listener = (observable, previous, theme) ->
                select(editor, theme, EditorConfigManager.get().active(), stockLightId, inset);
        editor.getProperties().put(LISTENER_KEY, listener);
        ThemeManager.get().activeProperty().addListener(new WeakChangeListener<>(listener));

        ChangeListener<EditorConfig> configListener = (observable, previous, config) -> {
            applyPreferences(editor, config);
            select(editor, ThemeManager.get().active(), config, stockLightId, inset);
            refreshLanguage(editor);
        };
        editor.getProperties().put(CONFIG_LISTENER_KEY, configListener);
        EditorConfigManager.get().configProperty().addListener(new WeakChangeListener<>(configListener));
    }

    public static void reapply(CodeEditor editor, boolean inset) {
        if (editor == null) {
            return;
        }
        ThemeDefinition theme = ThemeManager.get().active();
        EditorConfig config = EditorConfigManager.get().active();
        applyPreferences(editor, config);
        editor.setFontFamily(monoFamily(theme, config));
        boolean hasColorOverrides = config != null && !config.colors().isEmpty();
        String cfgSuffix = hasColorOverrides ? "-cfg" + EditorConfigManager.get().revision() : "";
        String target = ID_PREFIX + theme.revisionKey() + cfgSuffix + (inset ? INSET_SUFFIX : "");
        if (ensureRegistered(editor, target, theme, config, inset)) {
            return;
        }
        if (target.equals(editor.getTheme())) {
            String alt = theme.base().dark() ? ThemeRegistry.DARK_PLUS : ThemeRegistry.LIGHT_PLUS;
            if (!alt.equals(target) && ThemeRegistry.getDefault().find(alt).isPresent()) {
                editor.setTheme(alt);
            }
        }
        editor.setTheme(target);
    }

    public static void refreshLanguage(CodeEditor editor) {
        if (editor == null) {
            return;
        }
        String current = editor.getLanguage();
        if (current == null || current.isBlank()) {
            return;
        }
        LanguageRegistry registry = LanguageRegistry.getDefault();
        if (registry.find(current).isEmpty()) {
            return;
        }
        String fallback = null;
        if (!LanguageRegistry.PLAIN_TEXT.equals(current) && registry.find(LanguageRegistry.PLAIN_TEXT).isPresent()) {
            fallback = LanguageRegistry.PLAIN_TEXT;
        } else {
            for (String id : registry.ids()) {
                if (!id.equals(current)) {
                    fallback = id;
                    break;
                }
            }
        }
        if (fallback != null) {
            editor.setLanguage(fallback);
            editor.setLanguage(current);
        }
    }

    private static void applyPreferences(CodeEditor editor, EditorConfig config) {
        if (config == null) {
            return;
        }
        editor.setFontSize(config.fontSize());
        editor.setTabSize(config.tabSize());
        editor.setInsertSpaces(config.insertSpaces());
        editor.setShowLineNumbers(config.showLineNumbers());
        editor.setHighlightCurrentLine(config.highlightCurrentLine());
    }

    private static void select(CodeEditor editor, ThemeDefinition theme, EditorConfig config,
                               String stockLightId, boolean inset) {
        editor.setFontFamily(monoFamily(theme, config));
        boolean hasColorOverrides = config != null && !config.colors().isEmpty();
        if (!hasColorOverrides && stockLightId != null && !inset && ThemeCatalog.LIGHT_ID.equals(theme.id())) {
            editor.setTheme(stockLightId);
            return;
        }
        String cfgSuffix = hasColorOverrides ? "-cfg" + EditorConfigManager.get().revision() : "";
        String id = ID_PREFIX + theme.revisionKey() + cfgSuffix + (inset ? INSET_SUFFIX : "");
        if (!ensureRegistered(editor, id, theme, config, inset)) {
            editor.setTheme(id);
        }
    }

    private static boolean ensureRegistered(CodeEditor editor, String id, ThemeDefinition theme,
                                            EditorConfig config, boolean inset) {
        if (REGISTERED.contains(id) && ThemeRegistry.getDefault().find(id).isPresent()) {
            return false;
        }
        editor.setTheme(build(id, theme, config, inset));
        REGISTERED.add(id);
        return true;
    }

    private static String monoFamily(ThemeDefinition theme, EditorConfig config) {
        if (config != null && !config.fontFamily().isBlank()) {
            return config.fontFamily();
        }
        ThemeDefinition base = ThemeManager.get().catalog().fallback(theme.base());
        ThemeFonts resolved = theme.fonts().resolve(base.fonts());
        return resolved.hasMono() ? resolved.mono() : MonoFont.family();
    }

    private static EditorTheme build(String id, ThemeDefinition theme, EditorConfig config, boolean inset) {
        EditorTheme.Builder builder = EditorTheme.builder(id, theme.name() + (inset ? " Inset" : ""),
                theme.base().dark());
        String editorBase = resolveEditorBase(theme);
        if (editorBase != null) {
            builder.extending(editorBase);
        }
        theme.editor().forEach((key, value) -> {
            if (!key.equals(ThemeDefinition.INSET_BACKGROUND)) {
                builder.color(key, value);
            }
        });
        String inner = theme.editor().get(ThemeDefinition.INSET_BACKGROUND);
        if (inset && inner != null) {
            builder.color("background", inner);
        }
        if (config != null && !config.colors().isEmpty()) {
            Set<String> valid = ThemeTokens.names();
            config.colors().forEach((key, value) -> {
                if (valid.contains(key) && EditorConfig.isValidColor(value)) {
                    builder.color(key, value);
                }
            });
        }
        return builder.build();
    }

    private static String resolveEditorBase(ThemeDefinition theme) {
        ThemeRegistry registry = ThemeRegistry.getDefault();
        String requested = theme.editorBase();
        if (requested != null && !requested.isBlank() && registry.find(requested).isPresent()) {
            return requested;
        }
        String baseDefault = theme.base().defaultEditorBase();
        if (baseDefault != null && !baseDefault.isBlank() && registry.find(baseDefault).isPresent()) {
            return baseDefault;
        }
        String fallback = theme.base().dark() ? ThemeRegistry.DARK_PLUS : ThemeRegistry.LIGHT_PLUS;
        return registry.find(fallback).isPresent() ? fallback : null;
    }
}
