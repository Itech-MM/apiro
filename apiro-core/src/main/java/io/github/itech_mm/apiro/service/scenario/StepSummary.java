package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class StepSummary {

    private static final int LIMIT = 300;
    private static final int REQUEST_BODY_LIMIT = 500;
    private static final int RESPONSE_BODY_LIMIT = 1000;

    private StepSummary() {
    }

    public static String describe(StepResult result) {
        return describe(result, null);
    }

    public static String describe(StepResult result, Redactor redactor) {
        List<String> lines = new ArrayList<>();
        lines.add(headline(result));
        if (!result.message().isBlank() && result.state() != StepResult.State.PASSED) {
            lines.add(limit(result.message()));
        }
        for (Extractors.Result extraction : result.extractions()) {
            if (!extraction.success()) {
                lines.add(limit("Extract " + extraction.extractor().variable() + " failed: " + extraction.error()));
                break;
            }
        }
        List<Assertions.Result> assertions = result.assertions();
        if (!assertions.isEmpty()) {
            long passed = assertions.stream().filter(Assertions.Result::passed).count();
            lines.add("Assertions: " + passed + " of " + assertions.size() + " passed");
            Assertions.Result last = assertions.get(assertions.size() - 1);
            lines.add(limit("Last: " + last.message()));
            assertions.stream().filter(item -> !item.passed()).findFirst().filter(item -> item != last)
                    .ifPresent(item -> lines.add(limit("First failure: " + item.message())));
        }
        if (result.state() == StepResult.State.FAILED && result.exchange() != null) {
            Redactor safe = redactor == null ? Redactor.empty() : redactor;
            ExchangeResult exchange = result.exchange();
            PreparedRequest prepared = exchange.prepared();
            if (prepared != null) {
                lines.add(limitBody("Request: " + prepared.method().name() + " " + safe.redactUrl(prepared.url()),
                        REQUEST_BODY_LIMIT));
                if (prepared.body() != null && prepared.body().text() != null && !prepared.body().text().isBlank()) {
                    lines.add(limitBody("Request body: " + safe.redactBodyText(prepared.body().text()),
                            REQUEST_BODY_LIMIT));
                }
            }
            if (exchange.response() != null && exchange.response().body() != null
                    && !exchange.response().body().isBlank()) {
                lines.add(limitBody("Response body: " + safe.redactBodyText(exchange.response().body()),
                        RESPONSE_BODY_LIMIT));
            }
        }
        return String.join("\n", lines);
    }

    public static String duration(long millis) {
        return millis < 1000 ? millis + " ms" : String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
    }

    private static String headline(StepResult result) {
        String state = switch (result.state()) {
            case PENDING -> "Waiting";
            case RUNNING -> "Running";
            case PASSED -> "Passed";
            case FAILED -> "Failed";
            case SKIPPED -> "Skipped";
            case CANCELLED -> "Cancelled";
        };
        StringBuilder text = new StringBuilder(state);
        if (result.status() > 0) {
            text.append(" · ").append(result.status());
        }
        if (result.millis() > 0) {
            text.append(" · ").append(duration(result.millis()));
        }
        return text.toString();
    }

    private static String limit(String text) {
        return limitBody(text, LIMIT);
    }

    private static String limitBody(String text, int max) {
        String single = text.replace('\n', ' ').trim();
        return single.length() <= max ? single : single.substring(0, max) + "...";
    }
}
