package io.github.itech_mm.apiro.service.theme;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

public record IconPackDefinition(String id, String name, Map<String, String> icons, boolean builtin) {
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    public IconPackDefinition {
        if (id == null || !ID.matcher(id).matches()) {
            throw new ThemeException("Icon pack id must be 1 to 64 lowercase letters, digits, dots, dashes or underscores");
        }
        if (name == null || name.isBlank()) {
            throw new ThemeException("Icon pack name is required");
        }
        name = name.trim();
        icons = icons == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(icons));
    }
}
