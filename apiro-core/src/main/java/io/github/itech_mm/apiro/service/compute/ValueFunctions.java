package io.github.itech_mm.apiro.service.compute;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class ValueFunctions {

    private static final String GROUP = "Values";
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String DIGITS = "0123456789";
    private static final int MAX_RANDOM_LENGTH = 4096;

    private ValueFunctions() {
    }

    static List<ValueFunction> all() {
        return List.of(
                SimpleFunction.of(GROUP, "template", "Template", (in, context) -> in.text("value"),
                        Parameter.text("value", "Value")),
                SimpleFunction.of(GROUP, "uuid", "UUID", ValueFunctions::uuid,
                        Parameter.choice("format", "Format", "dashed", "plain").asAdvanced()),
                SimpleFunction.of(GROUP, "random", "Random text", ValueFunctions::random,
                        Parameter.choice("type", "Type", "alphanumeric", "digits", "letters", "hex"),
                        Parameter.text("length", "Length", "16")),
                SimpleFunction.of(GROUP, "timestamp", "Date and time", ValueFunctions::timestamp,
                        Parameter.choice("format", "Format", "epochSeconds", "epochMillis", "iso", "custom"),
                        Parameter.text("pattern", "Custom pattern", "yyyy-MM-dd'T'HH:mm:ss'Z'").asAdvanced(),
                        Parameter.text("zone", "Time zone", "UTC").asAdvanced(),
                        Parameter.text("offsetSeconds", "Offset in seconds", "0").asAdvanced()));
    }

    private static String uuid(Inputs in, FunctionContext context) {
        long high = (context.random().nextLong() & 0xffffffffffff0fffL) | 0x4000L;
        long low = (context.random().nextLong() & 0x3fffffffffffffffL) | 0x8000000000000000L;
        String value = new UUID(high, low).toString();
        return in.text("format").equals("plain") ? value.replace("-", "") : value;
    }

    private static String random(Inputs in, FunctionContext context) {
        String alphabet = switch (in.text("type")) {
            case "digits" -> DIGITS;
            case "letters" -> LETTERS;
            case "hex" -> "0123456789abcdef";
            default -> LETTERS + DIGITS;
        };
        long length = in.number("length", 16);
        if (length < 1 || length > MAX_RANDOM_LENGTH) {
            throw new IllegalArgumentException("'length' must be between 1 and " + MAX_RANDOM_LENGTH);
        }
        StringBuilder out = new StringBuilder();
        for (long i = 0; i < length; i++) {
            out.append(alphabet.charAt(context.random().nextInt(alphabet.length())));
        }
        return out.toString();
    }

    private static String timestamp(Inputs in, FunctionContext context) {
        try {
            Instant now = context.clock().instant().plusSeconds(in.number("offsetSeconds", 0));
            return switch (in.text("format")) {
                case "epochMillis" -> String.valueOf(now.toEpochMilli());
                case "iso" -> DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(now.atZone(ZoneId.of(in.text("zone"))));
                case "custom" -> DateTimeFormatter.ofPattern(in.text("pattern"), Locale.ROOT)
                        .format(now.atZone(ZoneId.of(in.text("zone"))));
                default -> String.valueOf(now.getEpochSecond());
            };
        } catch (DateTimeException error) {
            throw new IllegalArgumentException(error.getMessage());
        }
    }
}
