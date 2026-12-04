package io.github.itech_mm.apiro.service.plugin;

import io.github.itech_mm.apiro.service.theme.IconPackDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import java.nio.file.Path;
import java.util.List;

public record PluginScanResult(Path directory, List<PluginRecord> plugins, List<ThemeDefinition> themes,
                               List<Path> fonts, List<IconPackDefinition> iconPacks) {
    public PluginScanResult {
        plugins = plugins == null ? List.of() : List.copyOf(plugins);
        themes = themes == null ? List.of() : List.copyOf(themes);
        fonts = fonts == null ? List.of() : List.copyOf(fonts);
        iconPacks = iconPacks == null ? List.of() : List.copyOf(iconPacks);
    }

    public PluginScanResult(Path directory, List<PluginRecord> plugins, List<ThemeDefinition> themes) {
        this(directory, plugins, themes, List.of(), List.of());
    }

    public PluginScanResult(Path directory, List<PluginRecord> plugins, List<ThemeDefinition> themes,
                            List<Path> fonts) {
        this(directory, plugins, themes, fonts, List.of());
    }

    public static PluginScanResult empty(Path directory) {
        return new PluginScanResult(directory, List.of(), List.of(), List.of(), List.of());
    }
}
