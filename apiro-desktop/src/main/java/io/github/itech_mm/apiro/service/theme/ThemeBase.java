package io.github.itech_mm.apiro.service.theme;

import java.util.Locale;

public enum ThemeBase {
    LIGHT("light-plus"),
    DARK("monokai");

    private final String defaultEditorBase;

    ThemeBase(String defaultEditorBase) {
        this.defaultEditorBase = defaultEditorBase;
    }

    public boolean dark() {
        return this == DARK;
    }

    public ThemeBase opposite() {
        return dark() ? LIGHT : DARK;
    }

    public String defaultEditorBase() {
        return defaultEditorBase;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ThemeBase parse(String text) {
        if (text != null) {
            String normalized = text.trim().toLowerCase(Locale.ROOT);
            for (ThemeBase base : values()) {
                if (base.id().equals(normalized)) {
                    return base;
                }
            }
        }
        throw new ThemeException("Theme base must be \"light\" or \"dark\"");
    }
}
