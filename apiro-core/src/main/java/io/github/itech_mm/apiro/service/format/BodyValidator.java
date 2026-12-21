package io.github.itech_mm.apiro.service.format;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

public final class BodyValidator {

    public record Issue(int start, int end, String message) {
    }

    public record LineColumn(int line, int column) {
    }

    private BodyValidator() {
    }

    public static List<Issue> validate(String language, String text) {
        if (language == null || text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = language.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "json" -> validateJson(text);
            case "xml" -> validateXml(text);
            default -> List.of();
        };
    }

    public static LineColumn offsetToLineColumn(String text, int offset) {
        if (text == null || text.isEmpty() || offset <= 0) {
            return new LineColumn(1, 1);
        }
        int target = Math.min(offset, text.length());
        int line = 1;
        int column = 1;
        int i = 0;
        while (i < target) {
            char c = text.charAt(i);
            if (c == '\r') {
                line++;
                column = 1;
                i++;
                if (i < target && text.charAt(i) == '\n') {
                    i++;
                }
            } else if (c == '\n') {
                line++;
                column = 1;
                i++;
            } else {
                column++;
                i++;
            }
        }
        return new LineColumn(line, column);
    }

    public static String formatIssue(String language, String text, Issue issue) {
        String format = switch (language == null ? "" : language.trim().toLowerCase(Locale.ROOT)) {
            case "json" -> "JSON";
            case "xml" -> "XML";
            case "html" -> "HTML";
            default -> language == null || language.isBlank() ? "body" : language.trim().toUpperCase(Locale.ROOT);
        };
        if (issue == null) {
            return "Invalid " + format + " body";
        }
        LineColumn pos = offsetToLineColumn(text, issue.start());
        String msg = issue.message() == null || issue.message().isBlank() ? "Syntax error" : issue.message();
        return "Invalid " + format + " body at line " + pos.line() + ", column " + pos.column() + ": " + msg;
    }

    public static List<Issue> validateJson(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        JsonParser parser = new JsonParser(text);
        return parser.parse();
    }

    public static List<Issue> validateXml(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<Issue> issues = new ArrayList<>();
        String masked = maskVariables(text, issues);
        if (!issues.isEmpty()) {
            return issues;
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                }

                @Override
                public void error(SAXParseException exception) {
                    issues.add(toXmlIssue(text, exception));
                }

                @Override
                public void fatalError(SAXParseException exception) {
                    issues.add(toXmlIssue(text, exception));
                }
            });
            builder.parse(new InputSource(new StringReader(masked)));
        } catch (SAXParseException exception) {
            if (issues.isEmpty()) {
                issues.add(toXmlIssue(text, exception));
            }
        } catch (SAXException | IOException | ParserConfigurationException exception) {
            if (issues.isEmpty()) {
                String msg = exception.getMessage() == null || exception.getMessage().isBlank()
                        ? "Invalid XML"
                        : exception.getMessage();
                issues.add(clampedIssue(text, 0, Math.min(1, text.length()), msg));
            }
        }
        return issues;
    }

    private static String maskVariables(String text, List<Issue> issues) {
        if (text.indexOf("${") < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int len = text.length();
        while (i < len) {
            if (text.charAt(i) == '$' && i + 1 < len && text.charAt(i + 1) == '{') {
                int close = text.indexOf('}', i + 2);
                if (close < 0 || close == i + 2) {
                    int end = close < 0 ? Math.min(len, i + 2) : close + 1;
                    issues.add(clampedIssue(text, i, end, "Unclosed or empty variable reference"));
                    return text;
                }
                for (int k = i + 2; k < close; k++) {
                    char ch = text.charAt(k);
                    if (ch == '\n' || ch == '\r' || ch == ' ' || ch == '\t' || ch == '{') {
                        issues.add(clampedIssue(text, i, close + 1, "Invalid variable reference"));
                        return text;
                    }
                }
                for (int k = i; k <= close; k++) {
                    out.append('x');
                }
                i = close + 1;
                continue;
            }
            out.append(text.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static Issue toXmlIssue(String text, SAXParseException exception) {
        int offset = lineColumnToOffset(text, exception.getLineNumber(), exception.getColumnNumber());
        String msg = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "Invalid XML"
                : exception.getMessage();
        return clampedIssue(text, offset, offset + 1, msg);
    }

    private static int lineColumnToOffset(String text, int line, int column) {
        if (line <= 1 && column <= 1) {
            return 0;
        }
        int targetLine = Math.max(1, line);
        int targetCol = Math.max(1, column);
        int currentLine = 1;
        int index = 0;
        int len = text.length();
        while (index < len && currentLine < targetLine) {
            char c = text.charAt(index);
            if (c == '\r') {
                index++;
                if (index < len && text.charAt(index) == '\n') {
                    index++;
                }
                currentLine++;
            } else if (c == '\n') {
                index++;
                currentLine++;
            } else {
                index++;
            }
        }
        return Math.min(len, index + (targetCol - 1));
    }

    private static Issue clampedIssue(String text, int start, int end, String message) {
        int len = text.length();
        if (len == 0) {
            return new Issue(0, 0, message);
        }
        int s = Math.max(0, Math.min(start, len - 1));
        int e = Math.max(s + 1, Math.min(end, len));
        return new Issue(s, e, message);
    }

    private static final class JsonParser {

        private static final int MAX_DEPTH = 256;

        private final String text;
        private final int len;
        private int pos;
        private final List<Issue> issues = new ArrayList<>();

        JsonParser(String text) {
            this.text = text;
            this.len = text.length();
        }

        List<Issue> parse() {
            skipWhitespace();
            if (pos >= len) {
                return List.of();
            }
            parseValue(0);
            if (issues.isEmpty()) {
                skipWhitespace();
                if (pos < len) {
                    fail(pos, pos + 1, "Unexpected trailing character '" + text.charAt(pos) + "'");
                }
            }
            return issues;
        }

        private void parseValue(int depth) {
            if (!issues.isEmpty()) {
                return;
            }
            if (depth > MAX_DEPTH) {
                fail(pos, pos + 1, "JSON nesting is too deep");
                return;
            }
            skipWhitespace();
            if (pos >= len) {
                fail(Math.max(0, len - 1), len, "Unexpected end of JSON input");
                return;
            }
            char c = text.charAt(pos);
            if (c == '{') {
                parseObject(depth + 1);
            } else if (c == '[') {
                parseArray(depth + 1);
            } else if (c == '"') {
                parseString();
            } else if (c == 't') {
                parseLiteral("true");
            } else if (c == 'f') {
                parseLiteral("false");
            } else if (c == 'n') {
                parseLiteral("null");
            } else if (c == '-' || isDigit(c)) {
                parseNumber();
            } else if (c == '$' && pos + 1 < len && text.charAt(pos + 1) == '{') {
                parseVariablePlaceholder();
            } else if (c == '\'') {
                fail(pos, pos + 1, "JSON strings must use double quotes");
            } else {
                fail(pos, pos + 1, "Unexpected character '" + c + "'");
            }
        }

        private void parseObject(int depth) {
            int openPos = pos;
            pos++;
            skipWhitespace();
            if (pos >= len) {
                fail(openPos, openPos + 1, "Unclosed object '{'");
                return;
            }
            if (text.charAt(pos) == '}') {
                pos++;
                return;
            }
            while (issues.isEmpty()) {
                skipWhitespace();
                if (pos >= len) {
                    fail(openPos, openPos + 1, "Unclosed object '{'");
                    return;
                }
                if (text.charAt(pos) != '"') {
                    if (text.charAt(pos) == '}') {
                        fail(pos, pos + 1, "Trailing comma in object");
                    } else if (text.charAt(pos) == '\'') {
                        fail(pos, pos + 1, "Object keys must use double quotes");
                    } else {
                        fail(pos, pos + 1, "Expected quoted property name");
                    }
                    return;
                }
                parseString();
                if (!issues.isEmpty()) {
                    return;
                }
                skipWhitespace();
                if (pos >= len || text.charAt(pos) != ':') {
                    fail(pos, pos + 1, "Expected ':' after property name");
                    return;
                }
                pos++;
                parseValue(depth);
                if (!issues.isEmpty()) {
                    return;
                }
                skipWhitespace();
                if (pos >= len) {
                    fail(openPos, openPos + 1, "Unclosed object '{'");
                    return;
                }
                char sep = text.charAt(pos);
                if (sep == ',') {
                    pos++;
                } else if (sep == '}') {
                    pos++;
                    return;
                } else {
                    fail(pos, pos + 1, "Expected ',' or '}' in object");
                    return;
                }
            }
        }

        private void parseArray(int depth) {
            int openPos = pos;
            pos++;
            skipWhitespace();
            if (pos >= len) {
                fail(openPos, openPos + 1, "Unclosed array '['");
                return;
            }
            if (text.charAt(pos) == ']') {
                pos++;
                return;
            }
            while (issues.isEmpty()) {
                skipWhitespace();
                if (pos >= len) {
                    fail(openPos, openPos + 1, "Unclosed array '['");
                    return;
                }
                if (text.charAt(pos) == ']') {
                    fail(pos, pos + 1, "Trailing comma in array");
                    return;
                }
                parseValue(depth);
                if (!issues.isEmpty()) {
                    return;
                }
                skipWhitespace();
                if (pos >= len) {
                    fail(openPos, openPos + 1, "Unclosed array '['");
                    return;
                }
                char sep = text.charAt(pos);
                if (sep == ',') {
                    pos++;
                } else if (sep == ']') {
                    pos++;
                    return;
                } else {
                    fail(pos, pos + 1, "Expected ',' or ']' in array");
                    return;
                }
            }
        }

        private void parseString() {
            int start = pos;
            pos++;
            while (pos < len) {
                char c = text.charAt(pos);
                if (c == '"') {
                    pos++;
                    return;
                }
                if (c == '\\') {
                    if (pos + 1 >= len) {
                        fail(pos, pos + 1, "Incomplete escape sequence");
                        return;
                    }
                    char esc = text.charAt(pos + 1);
                    switch (esc) {
                        case '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> pos += 2;
                        case 'u' -> {
                            if (pos + 5 >= len) {
                                fail(pos, len, "Incomplete unicode escape sequence");
                                return;
                            }
                            for (int i = 2; i <= 5; i++) {
                                if (!isHex(text.charAt(pos + i))) {
                                    fail(pos + i, pos + i + 1, "Invalid unicode escape digit");
                                    return;
                                }
                            }
                            pos += 6;
                        }
                        default -> {
                            fail(pos, pos + 2, "Invalid escape sequence '\\" + esc + "'");
                            return;
                        }
                    }
                    continue;
                }
                if (c < 0x20) {
                    fail(pos, pos + 1, "Unescaped control character in string");
                    return;
                }
                pos++;
            }
            fail(start, len, "Unclosed string literal");
        }

        private void parseNumber() {
            int start = pos;
            if (text.charAt(pos) == '-') {
                pos++;
                if (pos >= len || !isDigit(text.charAt(pos))) {
                    fail(start, pos, "Invalid number");
                    return;
                }
            }
            if (text.charAt(pos) == '0') {
                pos++;
                if (pos < len && isDigit(text.charAt(pos))) {
                    fail(start, pos + 1, "Leading zeros are not allowed in JSON numbers");
                    return;
                }
            } else {
                while (pos < len && isDigit(text.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < len && text.charAt(pos) == '.') {
                pos++;
                if (pos >= len || !isDigit(text.charAt(pos))) {
                    fail(start, pos, "Expected digit after decimal point");
                    return;
                }
                while (pos < len && isDigit(text.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < len && (text.charAt(pos) == 'e' || text.charAt(pos) == 'E')) {
                pos++;
                if (pos < len && (text.charAt(pos) == '+' || text.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= len || !isDigit(text.charAt(pos))) {
                    fail(start, pos, "Expected digit in exponent");
                    return;
                }
                while (pos < len && isDigit(text.charAt(pos))) {
                    pos++;
                }
            }
        }

        private void parseLiteral(String expected) {
            int end = pos + expected.length();
            if (end <= len && text.regionMatches(pos, expected, 0, expected.length())) {
                pos = end;
                return;
            }
            int tokenEnd = pos;
            while (tokenEnd < len && Character.isLetterOrDigit(text.charAt(tokenEnd))) {
                tokenEnd++;
            }
            fail(pos, Math.max(pos + 1, tokenEnd), "Expected '" + expected + "'");
        }

        private void parseVariablePlaceholder() {
            int start = pos;
            int close = text.indexOf('}', pos + 2);
            if (close < 0 || close == pos + 2) {
                fail(start, Math.min(len, start + 2), "Unclosed or empty variable reference");
                return;
            }
            for (int i = pos + 2; i < close; i++) {
                char ch = text.charAt(i);
                if (ch == '\n' || ch == '\r' || ch == ' ' || ch == '\t' || ch == '{') {
                    fail(start, close + 1, "Invalid variable reference");
                    return;
                }
            }
            pos = close + 1;
        }

        private void skipWhitespace() {
            while (pos < len) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private void fail(int start, int end, String message) {
            issues.add(clampedIssue(text, start, end, message));
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static boolean isHex(char c) {
            return isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
        }
    }
}
