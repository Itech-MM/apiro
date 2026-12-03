package io.github.itech_mm.apiro.service.compute;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class DigestFunctions {

    private static final String GROUP = "Digest";

    private DigestFunctions() {
    }

    static List<ValueFunction> all() {
        return List.of(
                SimpleFunction.of(GROUP, "hash", "Hash", (in, context) -> hash(in),
                        Parameter.text("value", "Value"),
                        Parameter.choice("algorithm", "Algorithm", "SHA-256", "SHA-512", "SHA-384", "SHA-1", "MD5").asAdvanced(),
                        Parameter.choice("output", "Output", "hex", "HEX", "base64", "base64url").asAdvanced(),
                        Parameter.choice("input", "Value is", "text", "hex", "base64").asAdvanced(),
                        Parameter.text("charset", "Charset", "UTF-8").asAdvanced()),
                SimpleFunction.of(GROUP, "hmac", "HMAC", (in, context) -> hmac(in),
                        Parameter.text("value", "Value"),
                        Parameter.text("key", "Secret key"),
                        Parameter.choice("algorithm", "Algorithm", "SHA-256", "SHA-512", "SHA-384", "SHA-1", "MD5").asAdvanced(),
                        Parameter.choice("output", "Output", "hex", "HEX", "base64", "base64url").asAdvanced(),
                        Parameter.choice("keyEncoding", "Key is", "text", "hex", "base64").asAdvanced(),
                        Parameter.choice("input", "Value is", "text", "hex", "base64").asAdvanced(),
                        Parameter.text("charset", "Charset", "UTF-8").asAdvanced()));
    }

    private static String hash(Inputs in) {
        try {
            MessageDigest digest = MessageDigest.getInstance(in.text("algorithm"));
            return Binary.encode(digest.digest(Binary.decode(in.text("value"), in.text("input"), in.text("charset"))),
                    in.text("output"));
        } catch (GeneralSecurityException error) {
            throw new IllegalArgumentException(error.getMessage());
        }
    }

    private static String hmac(Inputs in) {
        String algorithm = "Hmac" + in.text("algorithm").replace("-", "");
        byte[] key = Binary.decode(in.required("key"), in.text("keyEncoding"));
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key, algorithm));
            return Binary.encode(mac.doFinal(Binary.decode(in.text("value"), in.text("input"), in.text("charset"))),
                    in.text("output"));
        } catch (GeneralSecurityException error) {
            throw new IllegalArgumentException(error.getMessage());
        }
    }
}
