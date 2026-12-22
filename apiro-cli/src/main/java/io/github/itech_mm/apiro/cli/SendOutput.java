package io.github.itech_mm.apiro.cli;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.format.JsonPretty;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class SendOutput {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record Header(String name, String value) {
    }

    record Response(String requestId, String request, String method, String url, int status, String statusText,
                    long timeMillis, long sizeBytes, List<Header> headers, String body, boolean mocked) {
    }

    record Failure(String requestId, String request, String method, String url, String error, String message,
                   boolean mocked) {
    }

    private SendOutput() {
    }

    static void json(PrintStream out, Object value) {
        write(out, GSON.toJson(value) + System.lineSeparator());
    }

    static Response response(ProjectLookup.Found found, String method, String url, ResponseData data, String body,
                             boolean mocked) {
        List<Header> headers = data.headers().stream()
                .map(header -> new Header(header.key(), header.value()))
                .toList();
        return new Response(found.request().id(), found.path(), method, url, data.status(), data.statusText(),
                data.totalMillis(), data.sizeBytes(), headers, body, mocked);
    }

    static String pretty(String body) {
        String trimmed = body.strip();
        boolean json = trimmed.startsWith("{") && trimmed.endsWith("}")
                || trimmed.startsWith("[") && trimmed.endsWith("]");
        if (json) {
            return JsonPretty.format(trimmed).orElse(body);
        }
        return XmlPretty.looksLikeXml(trimmed) ? XmlPretty.format(trimmed).orElse(body) : body;
    }

    static void headers(PrintStream out, ResponseData data) {
        StringBuilder text = new StringBuilder();
        text.append("HTTP ").append(data.status()).append(' ').append(data.statusText()).append(System.lineSeparator());
        for (KeyValue header : data.headers()) {
            text.append(header.key()).append(": ").append(header.value()).append(System.lineSeparator());
        }
        text.append(System.lineSeparator());
        write(out, text.toString());
    }

    static void body(PrintStream out, String body) {
        boolean needsNewLine = System.console() != null && !body.isEmpty() && !body.endsWith("\n");
        write(out, needsNewLine ? body + System.lineSeparator() : body);
    }

    private static void write(PrintStream out, String text) {
        if (System.console() == null) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            out.write(bytes, 0, bytes.length);
        } else {
            out.print(text);
        }
        out.flush();
    }
}
