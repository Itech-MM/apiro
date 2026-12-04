package io.github.itech_mm.apiro.service.theme;

public record ThemeFonts(String ui, String mono) {
    public static final ThemeFonts EMPTY = new ThemeFonts("", "");

    public ThemeFonts {
        ui = ui == null ? "" : ui.trim();
        mono = mono == null ? "" : mono.trim();
    }

    public boolean hasUi() {
        return !ui.isEmpty();
    }

    public boolean hasMono() {
        return !mono.isEmpty();
    }

    public boolean empty() {
        return ui.isEmpty() && mono.isEmpty();
    }

    public ThemeFonts resolve(ThemeFonts fallback) {
        if (fallback == null) {
            return this;
        }
        String resolvedUi = hasUi() ? ui : fallback.ui();
        String resolvedMono = hasMono() ? mono : fallback.mono();
        return new ThemeFonts(resolvedUi, resolvedMono);
    }
}
