package io.github.itech_mm.apiro.service.theme;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ThemeSheet {
    private static final List<String> MONO_SELECTORS = List.of(
            ".method-text",
            ".combo-box.field-combo .list-cell",
            ".diagram-node-url",
            ".text-field.url-field",
            ".text-field.url-field:focused",
            ".protocol-label",
            ".section-preview",
            ".text-field.kv-field",
            ".text-field.kv-field:focused",
            ".code-editor .text.var-ref",
            ".welcome-shortcut",
            ".step-log-details",
            ".url-bar",
            ".url-bar .text-field.url-field",
            ".url-bar .protocol-label",
            ".section-row .section-preview",
            ".section-row .content-type-label",
            ".kv-table .text-field.kv-field");

    private ThemeSheet() {
    }

    public static String css(ThemeDefinition theme, ThemeDefinition base) {
        return css(theme, base, null, null);
    }

    public static String css(ThemeDefinition theme, ThemeDefinition base,
                             IconPackDefinition iconPack, IconPackDefinition defaultPack) {
        Map<String, String> variables = new LinkedHashMap<>(base.ui());
        variables.putAll(theme.ui());
        ThemeFonts fonts = theme.fonts().resolve(base.fonts());
        StringBuilder css = new StringBuilder(".root {\n");
        variables.forEach((key, value) -> css.append("    ").append(key).append(": ").append(value).append(";\n"));
        if (fonts.hasUi()) {
            css.append("    -fx-font-family: \"").append(fonts.ui()).append("\";\n");
        }
        css.append("}\n");
        if (fonts.hasMono()) {
            css.append(String.join(",\n", MONO_SELECTORS))
                    .append(" {\n    -fx-font-family: \"")
                    .append(fonts.mono())
                    .append("\";\n}\n");
        }
        appendIcons(css, iconPack, defaultPack);
        return css.toString();
    }

    private static void appendIcons(StringBuilder css, IconPackDefinition iconPack, IconPackDefinition defaultPack) {
        Map<String, String> resolved = new LinkedHashMap<>();
        if (defaultPack != null) {
            resolved.putAll(defaultPack.icons());
        }
        if (iconPack != null) {
            resolved.putAll(iconPack.icons());
        }
        if (resolved.isEmpty()) {
            return;
        }
        String customFolder = iconPack == null ? null : iconPack.icons().get("folder");
        String customFolderOpen = iconPack == null ? null : iconPack.icons().get("folder-open");
        boolean keepCustomFolderShapeOnExpand = customFolder != null && !customFolder.isEmpty()
                && (customFolderOpen == null || customFolderOpen.isEmpty());
        for (Map.Entry<String, List<String>> entry : IconPackCatalog.SELECTORS.entrySet()) {
            String key = entry.getKey();
            String path = "folder-open".equals(key) && keepCustomFolderShapeOnExpand
                    ? customFolder
                    : resolved.get(key);
            if (path != null && !path.isEmpty()) {
                css.append(String.join(",\n", entry.getValue()))
                        .append(" {\n    -fx-shape: \"")
                        .append(path)
                        .append("\";\n}\n");
            }
        }
    }

    public static String dataUri(String css) {
        return "data:text/css;base64," + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8));
    }
}
