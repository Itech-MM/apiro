package io.github.itech_mm.apiro.service.theme;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ThemeValidator {
    private static final Pattern UI_KEY = Pattern.compile("-[a-z][a-z0-9]*(?:-[a-z0-9]+)*");
    private static final Pattern EDITOR_KEY = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");
    private static final Pattern FONT_FAMILY = Pattern.compile("[^;{}\"'\\\\\\r\\n]{1,100}");
    private static final Pattern HEX = Pattern.compile("#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})");
    private static final Pattern RGB = Pattern.compile("rgb\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*\\)");
    private static final Pattern RGBA = Pattern.compile(
            "rgba\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(0(?:\\.\\d+)?|1(?:\\.0+)?|\\.\\d+)\\s*\\)");
    private static final int CHANNEL_MAX = 255;

    private ThemeValidator() {
    }

    public static boolean validUiKey(String key) {
        return key != null && key.length() <= 80 && UI_KEY.matcher(key).matches();
    }

    public static boolean validEditorKey(String key) {
        return key != null && key.length() <= 80 && EDITOR_KEY.matcher(key).matches();
    }

    public static boolean validFontFamily(String family) {
        if (family == null) {
            return false;
        }
        String trimmed = family.trim();
        return !trimmed.isEmpty()
                && FONT_FAMILY.matcher(trimmed).matches()
                && !trimmed.contains("/*")
                && !trimmed.contains("*/");
    }

    public static boolean validUiValue(String value) {
        return value != null && (validColor(value) || validUiKey(value));
    }

    public static boolean validColor(String value) {
        if (value == null) {
            return false;
        }
        String text = value.trim();
        if (text.equals("transparent") || HEX.matcher(text).matches()) {
            return true;
        }
        Matcher rgb = RGB.matcher(text);
        if (rgb.matches()) {
            return channelsInRange(rgb);
        }
        Matcher rgba = RGBA.matcher(text);
        return rgba.matches() && channelsInRange(rgba);
    }

    private static boolean channelsInRange(Matcher matcher) {
        for (int group = 1; group <= 3; group++) {
            if (Integer.parseInt(matcher.group(group)) > CHANNEL_MAX) {
                return false;
            }
        }
        return true;
    }
}
