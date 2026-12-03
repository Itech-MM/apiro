package io.github.itech_mm.apiro.service.compute;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;

final class Binary {

    private Binary() {
    }

    static byte[] decode(String value, String encoding) {
        return switch (encoding) {
            case "hex" -> HexFormat.of().parseHex(value.trim());
            case "base64" -> Base64.getDecoder().decode(value.trim());
            case "base64url" -> Base64.getUrlDecoder().decode(value.trim());
            default -> value.getBytes(StandardCharsets.UTF_8);
        };
    }

    static byte[] decode(String value, String encoding, String charset) {
        return "text".equals(encoding) ? value.getBytes(Charset.forName(charset)) : decode(value, encoding);
    }

    static String encode(byte[] value, String encoding) {
        return switch (encoding) {
            case "hex" -> HexFormat.of().formatHex(value);
            case "HEX" -> HexFormat.of().withUpperCase().formatHex(value);
            case "base64" -> Base64.getEncoder().encodeToString(value);
            case "base64url" -> Base64.getUrlEncoder().withoutPadding().encodeToString(value);
            default -> new String(value, StandardCharsets.UTF_8);
        };
    }
}
