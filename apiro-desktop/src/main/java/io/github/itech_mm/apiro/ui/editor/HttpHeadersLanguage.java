package io.github.itech_mm.apiro.ui.editor;

import io.github.itech_framework.code_editor.language.LanguageRegistry;
import io.github.itech_framework.code_editor.language.template.TemplateLanguages;
import io.github.itech_framework.code_editor.language.template.TemplateLoader;
import io.github.itech_mm.apiro.model.KeyValue;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class HttpHeadersLanguage {

    public static final String ID = "apiro-headers";
    private static final String RESOURCE = "/languages/apiro-headers.json";
    private static boolean registered;

    private HttpHeadersLanguage() {
    }

    public static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }
        try (InputStream in = HttpHeadersLanguage.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + RESOURCE);
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            LanguageRegistry.getDefault().register(TemplateLanguages.fromTemplate(TemplateLoader.load(RESOURCE, json)));
            registered = true;
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read " + RESOURCE, error);
        }
    }

    public static String format(List<KeyValue> headers) {
        if (headers == null || headers.isEmpty()) {
            return "(none)";
        }
        List<KeyValue> enabled = new ArrayList<>();
        for (KeyValue kv : headers) {
            if (kv != null && kv.enabled() && kv.key() != null && !kv.key().isBlank()) {
                enabled.add(kv);
            }
        }
        if (enabled.isEmpty()) {
            return "(none)";
        }
        enabled.sort(Comparator.comparing(kv -> kv.key().trim(), String.CASE_INSENSITIVE_ORDER));
        StringBuilder sb = new StringBuilder();
        for (KeyValue kv : enabled) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            String key = kv.key().trim();
            String value = kv.value() == null
                    ? ""
                    : kv.value().replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').trim();
            sb.append(key).append(": ").append(value);
        }
        return sb.length() == 0 ? "(none)" : sb.toString();
    }

    public static int enabledCount(List<KeyValue> headers) {
        if (headers == null || headers.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (KeyValue kv : headers) {
            if (kv != null && kv.enabled() && kv.key() != null && !kv.key().isBlank()) {
                count++;
            }
        }
        return count;
    }
}
