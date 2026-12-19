package io.github.itech_mm.apiro.service.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RedactorTest {

    @Test
    void replacesLongestSecretFirstWithPlaceholder() {
        Map<String, String> secrets = new LinkedHashMap<>();
        secrets.put("shortKey", "abc123");
        secrets.put("fullKey", "abc123-super-secret-value");
        Redactor redactor = Redactor.of(secrets);

        String result = redactor.redactText("Using abc123-super-secret-value and abc123");
        assertEquals("Using ${fullKey} and ${shortKey}", result);
    }

    @Test
    void masksJwtAndBearerTokens() {
        Redactor redactor = Redactor.empty();
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3OCJ9.abcdefghijklmnop";
        assertEquals("***", redactor.redactText(jwt));
        assertEquals("Bearer ***", redactor.redactText("Bearer sk_live_1234567890"));
    }

    @Test
    void masksSensitiveHeadersAndLeavesNormalHeaders() {
        Redactor redactor = Redactor.of(Map.of("apiKey", "my-secret-999"));
        assertEquals("***", redactor.redactHeader("Authorization", "Basic dXNlcjpwYXNz"));
        assertEquals("***", redactor.redactHeader("x-api-key", "raw-value"));
        assertEquals("application/json", redactor.redactHeader("Content-Type", "application/json"));
        assertEquals("trace-${apiKey}", redactor.redactHeader("X-Trace", "trace-my-secret-999"));
    }

    @Test
    void redactsSensitiveJsonKeysRecursivelyAndPreservesVariableRefs() {
        Redactor redactor = Redactor.of(Map.of("token", "tok-live-987654"));
        JsonObject input = JsonParser.parseString("""
                {
                  "user": "alice",
                  "password": "hunter2-password",
                  "clientSecret": "${clientSecret}",
                  "nested": {
                    "access_token": "tok-live-987654",
                    "note": "leaked tok-live-987654"
                  }
                }
                """).getAsJsonObject();

        JsonObject redacted = redactor.redactJson(input).getAsJsonObject();
        assertEquals("alice", redacted.get("user").getAsString());
        assertEquals("***", redacted.get("password").getAsString());
        assertEquals("${clientSecret}", redacted.get("clientSecret").getAsString());
        JsonObject nested = redacted.getAsJsonObject("nested");
        assertEquals("***", nested.get("access_token").getAsString());
        assertEquals("leaked ${token}", nested.get("note").getAsString());
        assertFalse(redacted.toString().contains("hunter2-password"));
        assertTrue(redacted.toString().contains("${token}"));
    }
}
