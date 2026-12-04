package io.github.itech_mm.apiro.service.theme;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IconPathValidator {
    private static final Pattern ALLOWED = Pattern.compile("[MmZzLlHhVvCcSsQqTtAa0-9eE+.,\\s-]+");
    private static final Pattern SEGMENT = Pattern.compile("([MmZzLlHhVvCcSsQqTtAa])|([+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?)");

    private IconPathValidator() {
    }

    public static boolean valid(String path) {
        if (path == null) {
            return false;
        }
        String text = path.trim();
        if (text.isEmpty() || text.length() > 4096) {
            return false;
        }
        if (text.indexOf(';') >= 0 || text.indexOf('{') >= 0 || text.indexOf('}') >= 0
                || text.indexOf('"') >= 0 || text.indexOf('\'') >= 0 || text.indexOf('\\') >= 0
                || text.contains("/*") || text.contains("*/")) {
            return false;
        }
        char first = text.charAt(0);
        if ((first != 'M' && first != 'm') || !ALLOWED.matcher(text).matches()) {
            return false;
        }
        String stripped = text.replace(',', ' ').trim();
        Matcher matcher = SEGMENT.matcher(stripped);
        int position = 0;
        boolean sawNumber = false;
        while (matcher.find()) {
            String gap = stripped.substring(position, matcher.start());
            if (!gap.isBlank()) {
                return false;
            }
            if (matcher.group(2) != null) {
                sawNumber = true;
            }
            position = matcher.end();
        }
        if (!stripped.substring(position).isBlank()) {
            return false;
        }
        return sawNumber;
    }
}
