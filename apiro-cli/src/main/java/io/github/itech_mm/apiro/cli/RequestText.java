package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.service.workspace.RequestDetails;
import java.util.List;

final class RequestText {

    private final StringBuilder text = new StringBuilder();

    private RequestText() {
    }

    static String of(RequestDetails details) {
        RequestText result = new RequestText();
        result.line(details.request());
        result.line("  Id:     " + details.id());
        result.line("  Method: " + details.method());
        result.line("  URL:    " + details.url());
        result.entries("Query", details.query(), " = ");
        result.entries("Headers", details.headers(), ": ");
        result.auth(details.auth());
        result.body(details.body());
        result.variables(details.variables());
        return result.text.toString();
    }

    private void line(String content) {
        text.append(content).append(System.lineSeparator());
    }

    private void section(String title) {
        line("");
        line(title);
    }

    private void entries(String title, List<RequestDetails.Entry> entries, String separator) {
        if (entries.isEmpty()) {
            return;
        }
        section(title);
        entries.forEach(entry -> line("  " + entry.name() + separator + entry.value() + off(entry.enabled())));
    }

    private void auth(RequestDetails.Auth auth) {
        section("Authorization (from " + auth.from() + ")");
        switch (auth.type()) {
            case "Basic" -> line("  Basic, username " + filled(auth.username()) + ", password "
                    + filled(auth.password()));
            case "Bearer" -> line("  Bearer " + filled(auth.token()));
            case "API key" -> line("  API key, header " + filled(auth.keyName()) + ", value "
                    + filled(auth.keyValue()));
            default -> line("  " + auth.type());
        }
    }

    private void body(RequestDetails.Body body) {
        if (body.type().equals("NONE")) {
            section("Body: none");
            return;
        }
        section("Body (" + body.type() + ", " + body.contentType() + ")");
        if (body.text() != null) {
            line(body.text().isEmpty() ? "  (empty)" : body.text().stripTrailing());
        } else if (body.form() != null) {
            body.form().forEach(entry -> line("  " + entry.name() + " = " + entry.value() + off(entry.enabled())));
        } else if (body.parts() != null) {
            body.parts().forEach(part -> line("  " + part.name() + " = "
                    + (part.file() == null ? part.value() : "file " + filled(part.file())) + off(part.enabled())));
        } else {
            line("  File: " + filled(body.file()));
        }
    }

    private void variables(List<RequestDetails.Used> variables) {
        if (variables.isEmpty()) {
            return;
        }
        section("Variables");
        int width = variables.stream().mapToInt(variable -> variable.name().length()).max().orElse(1);
        for (RequestDetails.Used variable : variables) {
            String start = "  " + String.format("%-" + width + "s", variable.name()) + "  ";
            if (variable.value() == null) {
                line(start + "(" + variable.from() + ")");
            } else {
                String value = variable.secret() && !variable.value().isEmpty() ? "(secret)"
                        : filled(variable.value());
                line(start + value + "  from " + variable.from());
            }
        }
    }

    private static String filled(String value) {
        return value.isEmpty() ? "(empty)" : value;
    }

    private static String off(boolean enabled) {
        return enabled ? "" : "  (disabled)";
    }
}
