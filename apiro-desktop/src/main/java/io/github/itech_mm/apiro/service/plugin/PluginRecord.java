package io.github.itech_mm.apiro.service.plugin;

import io.github.itech_mm.apiro.service.theme.IconPackDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import java.nio.file.Path;
import java.util.List;

public record PluginRecord(Path folder, PluginManifest manifest, List<ThemeDefinition> themes,
                           List<Path> fonts, List<IconPackDefinition> iconPacks,
                           List<String> warnings, String error, boolean disabled) {
    public enum Status {
        LOADED,
        WARNING,
        ERROR,
        DISABLED
    }

    public PluginRecord {
        themes = themes == null ? List.of() : List.copyOf(themes);
        fonts = fonts == null ? List.of() : List.copyOf(fonts);
        iconPacks = iconPacks == null ? List.of() : List.copyOf(iconPacks);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        error = error == null ? "" : error;
    }

    public PluginRecord(Path folder, PluginManifest manifest, List<ThemeDefinition> themes,
                        List<String> warnings, String error) {
        this(folder, manifest, themes, List.of(), List.of(), warnings, error, false);
    }

    public PluginRecord(Path folder, PluginManifest manifest, List<ThemeDefinition> themes,
                        List<Path> fonts, List<String> warnings, String error) {
        this(folder, manifest, themes, fonts, List.of(), warnings, error, false);
    }

    public PluginRecord(Path folder, PluginManifest manifest, List<ThemeDefinition> themes,
                        List<Path> fonts, List<IconPackDefinition> iconPacks,
                        List<String> warnings, String error) {
        this(folder, manifest, themes, fonts, iconPacks, warnings, error, false);
    }

    public Status status() {
        if (disabled) {
            return Status.DISABLED;
        }
        if (!error.isEmpty()) {
            return Status.ERROR;
        }
        return warnings.isEmpty() ? Status.LOADED : Status.WARNING;
    }

    public boolean loaded() {
        return !disabled && error.isEmpty();
    }

    public String displayName() {
        if (manifest != null) {
            return manifest.name();
        }
        Path name = folder == null ? null : folder.getFileName();
        return name == null ? "Unknown plugin" : name.toString();
    }
}
