package io.github.itech_mm.apiro.service.theme;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

public record ThemeDefinition(String id, String name, ThemeBase base, String editorBase,
                              Map<String, String> ui, Map<String, String> editor,
                              ThemeFonts fonts, String iconPack, boolean builtin) {
    public static final String INSET_BACKGROUND = "background-inset";
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public ThemeDefinition {
        if (id == null || !ID.matcher(id).matches()) {
            throw new ThemeException("Theme id must be 1 to 64 lowercase letters, digits, dots, dashes or underscores");
        }
        if (name == null || name.isBlank()) {
            throw new ThemeException("Theme name is required");
        }
        if (base == null) {
            throw new ThemeException("Theme base is required");
        }
        name = name.trim();
        editorBase = editorBase == null || editorBase.isBlank() ? base.defaultEditorBase() : editorBase.trim();
        ui = frozen(ui);
        editor = frozen(editor);
        fonts = fonts == null ? ThemeFonts.EMPTY : fonts;
        iconPack = iconPack == null ? "" : iconPack.trim();
    }

    public ThemeDefinition(String id, String name, ThemeBase base, String editorBase,
                           Map<String, String> ui, Map<String, String> editor, boolean builtin) {
        this(id, name, base, editorBase, ui, editor, ThemeFonts.EMPTY, "", builtin);
    }

    public ThemeDefinition(String id, String name, ThemeBase base, String editorBase,
                           Map<String, String> ui, Map<String, String> editor, ThemeFonts fonts, boolean builtin) {
        this(id, name, base, editorBase, ui, editor, fonts, "", builtin);
    }

    public String revisionKey() {
        return id + "-" + Integer.toHexString(hashCode());
    }

    private static Map<String, String> frozen(Map<String, String> source) {
        return source == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
