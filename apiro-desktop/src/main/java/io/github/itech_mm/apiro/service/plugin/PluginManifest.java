package io.github.itech_mm.apiro.service.plugin;

import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeValidator;
import java.util.List;
import java.util.regex.Pattern;

public record PluginManifest(String id, String name, String version, String apiro,
                             List<ThemeContribution> themes, List<FontContribution> fonts,
                             List<IconPackContribution> iconPacks) {
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public PluginManifest {
        if (id == null || !ID.matcher(id).matches()) {
            throw new PluginException("Plugin id must be 1 to 64 lowercase letters, digits, dots, dashes or underscores");
        }
        if (name == null || name.isBlank()) {
            throw new PluginException("Plugin name is required");
        }
        if (version == null || version.isBlank()) {
            throw new PluginException("Plugin version is required");
        }
        name = name.trim();
        version = version.trim();
        apiro = apiro == null ? "" : apiro.trim();
        themes = themes == null ? List.of() : List.copyOf(themes);
        fonts = fonts == null ? List.of() : List.copyOf(fonts);
        iconPacks = iconPacks == null ? List.of() : List.copyOf(iconPacks);
    }

    public PluginManifest(String id, String name, String version, String apiro, List<ThemeContribution> themes) {
        this(id, name, version, apiro, themes, List.of(), List.of());
    }

    public PluginManifest(String id, String name, String version, String apiro,
                          List<ThemeContribution> themes, List<FontContribution> fonts) {
        this(id, name, version, apiro, themes, fonts, List.of());
    }

    public record ThemeContribution(String id, String name, ThemeBase base, String file) {
        public ThemeContribution {
            if (id == null || !ID.matcher(id).matches()) {
                throw new PluginException("Contributed theme id must be 1 to 64 lowercase letters, digits, dots, dashes or underscores");
            }
            if (name == null || name.isBlank()) {
                throw new PluginException("Contributed theme name is required");
            }
            if (base == null) {
                throw new PluginException("Contributed theme base is required");
            }
            if (file == null || file.isBlank()) {
                throw new PluginException("Contributed theme file is required");
            }
            name = name.trim();
            file = file.trim();
        }
    }

    public record FontContribution(String family, List<String> files) {
        public FontContribution {
            if (!ThemeValidator.validFontFamily(family)) {
                throw new PluginException("Contributed font family is invalid");
            }
            if (files == null || files.isEmpty()) {
                throw new PluginException("Contributed font must list at least one font file");
            }
            family = family.trim();
            files = List.copyOf(files);
        }
    }

    public record IconPackContribution(String id, String name, String file) {
        public IconPackContribution {
            if (id == null || !ID.matcher(id).matches()) {
                throw new PluginException("Contributed icon pack id must be 1 to 64 lowercase letters, digits, dots, dashes or underscores");
            }
            if (name == null || name.isBlank()) {
                throw new PluginException("Contributed icon pack name is required");
            }
            if (file == null || file.isBlank()) {
                throw new PluginException("Contributed icon pack file is required");
            }
            name = name.trim();
            file = file.trim();
        }
    }
}
