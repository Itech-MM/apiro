package io.github.itech_mm.apiro.service.theme;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ThemeSheet {

    private ThemeSheet() {
    }

    public static String css(ThemeDefinition theme, ThemeDefinition base) {
        Map<String, String> variables = new LinkedHashMap<>(base.ui());
        variables.putAll(theme.ui());
        StringBuilder css = new StringBuilder(".root {\n");
        variables.forEach((key, value) -> css.append("    ").append(key).append(": ").append(value).append(";\n"));
        return css.append("}\n").toString();
    }

    public static String dataUri(String css) {
        return "data:text/css;base64," + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8));
    }
}
