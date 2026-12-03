package io.github.itech_mm.apiro.service.compute;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class EncodingFunctions {

    private static final String ENCODING = "Encoding";
    private static final String TEXT = "Text";

    private EncodingFunctions() {
    }

    static List<ValueFunction> all() {
        return List.of(
                SimpleFunction.of(ENCODING, "base64Encode", "Base64 encode",
                        (in, context) -> Binary.encode(Binary.decode(in.text("value"), in.text("from")),
                                in.text("variant")),
                        Parameter.text("value", "Value"),
                        Parameter.choice("from", "Value is", "text", "hex").asAdvanced(),
                        Parameter.choice("variant", "Variant", "base64", "base64url").asAdvanced()),
                SimpleFunction.of(ENCODING, "base64Decode", "Base64 decode",
                        (in, context) -> Binary.encode(Binary.decode(in.text("value"), in.text("variant")),
                                in.text("to")),
                        Parameter.text("value", "Value"),
                        Parameter.choice("variant", "Variant", "base64", "base64url").asAdvanced(),
                        Parameter.choice("to", "Result as", "text", "hex").asAdvanced()),
                SimpleFunction.of(ENCODING, "hexEncode", "Hex encode",
                        (in, context) -> Binary.encode(Binary.decode(in.text("value"), "text"), in.text("case")),
                        Parameter.text("value", "Value"),
                        Parameter.choice("case", "Case", "hex", "HEX").asAdvanced()),
                SimpleFunction.of(ENCODING, "hexDecode", "Hex decode",
                        (in, context) -> Binary.encode(Binary.decode(in.text("value"), "hex"), "text"),
                        Parameter.text("value", "Value")),
                SimpleFunction.of(ENCODING, "urlEncode", "URL encode", (in, context) -> urlEncode(in),
                        Parameter.text("value", "Value"),
                        Parameter.choice("style", "Style", "form", "rfc3986").asAdvanced()),
                SimpleFunction.of(ENCODING, "urlDecode", "URL decode",
                        (in, context) -> URLDecoder.decode(in.text("value"), StandardCharsets.UTF_8),
                        Parameter.text("value", "Value")),
                SimpleFunction.of(TEXT, "textCase", "Change case",
                        (in, context) -> in.text("case").equals("lower") ? in.text("value").toLowerCase(Locale.ROOT)
                                : in.text("value").toUpperCase(Locale.ROOT),
                        Parameter.text("value", "Value"),
                        Parameter.choice("case", "Case", "upper", "lower")),
                SimpleFunction.of(TEXT, "trim", "Trim", (in, context) -> in.text("value").strip(),
                        Parameter.text("value", "Value")),
                SimpleFunction.of(TEXT, "substring", "Substring", (in, context) -> substring(in),
                        Parameter.text("value", "Value"),
                        Parameter.text("start", "Start", "0"),
                        Parameter.text("length", "Length")),
                SimpleFunction.of(TEXT, "replace", "Replace", (in, context) -> replace(in),
                        Parameter.text("value", "Value"),
                        Parameter.text("search", "Search"),
                        Parameter.text("replacement", "Replace with"),
                        Parameter.choice("mode", "Mode", "text", "regex").asAdvanced()));
    }

    private static String urlEncode(Inputs in) {
        String encoded = URLEncoder.encode(in.text("value"), StandardCharsets.UTF_8);
        return in.text("style").equals("rfc3986")
                ? encoded.replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
                : encoded;
    }

    private static String substring(Inputs in) {
        String value = in.text("value");
        int start = (int) Math.max(0, Math.min(value.length(), in.number("start", 0)));
        long length = Math.max(0, in.number("length", value.length()));
        int end = (int) Math.min(value.length(), start + Math.min(length, value.length()));
        return value.substring(start, end);
    }

    private static String replace(Inputs in) {
        String search = in.required("search");
        if (in.text("mode").equals("regex")) {
            return Pattern.compile(search).matcher(in.text("value")).replaceAll(in.text("replacement"));
        }
        return in.text("value").replace(search, in.text("replacement"));
    }
}
