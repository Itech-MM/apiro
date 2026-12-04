package io.github.itech_mm.apiro.service.capture;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.scenario.Extractors;
import io.github.itech_mm.apiro.service.scenario.ResponseContext;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class Captures {

    private static final String RESERVED_PREFIX = "request.";

    public record Result(Capture capture, boolean success, String value, String error, Long expiresAt) {

        static Result ok(Capture capture, String value) {
            return new Result(capture, true, value, "", null);
        }

        static Result failed(Capture capture, String error) {
            return new Result(capture, false, "", error, null);
        }
    }

    public record Outcome(List<Result> results, LocalState state) {
    }

    private Captures() {
    }

    public static List<Result> evaluate(List<Capture> captures, ResponseData response) {
        return evaluate(captures, response, Instant.now());
    }

    public static List<Result> evaluate(List<Capture> captures, ResponseData response, Instant now) {
        ResponseContext context = ResponseContext.of(response);
        List<Result> results = new ArrayList<>();
        for (Capture capture : captures) {
            if (capture.enabled()) {
                results.add(evaluate(capture, context, now));
            }
        }
        return List.copyOf(results);
    }

    public static Outcome apply(List<Capture> captures, ResponseData response, String environmentId,
                                LocalState state, SessionValues session) {
        return apply(captures, response, environmentId, state, session, Instant.now());
    }

    public static Outcome apply(List<Capture> captures, ResponseData response, String environmentId,
                                LocalState state, SessionValues session, Instant now) {
        List<Result> results = evaluate(captures, response, now);
        LocalState next = state;
        for (Result result : results) {
            if (!result.success()) {
                continue;
            }
            Capture capture = result.capture();
            if (capture.store() == Capture.Store.ENVIRONMENT) {
                next = next.withCaptured(environmentId, capture.name(), result.value())
                        .withCapturedExpiry(environmentId, capture.name(), result.expiresAt());
                session.remove(environmentId, capture.name());
            } else {
                session.put(environmentId, capture.name(), result.value(), result.expiresAt());
                next = next.withoutCaptured(environmentId, capture.name());
            }
        }
        return new Outcome(results, next);
    }

    private static Result evaluate(Capture capture, ResponseContext context, Instant now) {
        if (capture.name().isEmpty()) {
            return Result.failed(capture, "Name is empty");
        }
        if (!VariableResolver.isValidName(capture.name()) || capture.name().startsWith(RESERVED_PREFIX)) {
            return Result.failed(capture, "'" + capture.name() + "' is not an allowed variable name");
        }
        Extractors.Result found = Extractors.extract(capture.extractor(), context);
        if (!found.success()) {
            return Result.failed(capture, found.error());
        }
        return withLifetime(capture, found.value(), context, now);
    }

    private static Result withLifetime(Capture capture, String value, ResponseContext context, Instant now) {
        String lifetime = capture.lifetime();
        if (lifetime.isEmpty()) {
            return Result.ok(capture, value);
        }
        try {
            String text = lifetime;
            if (lifetime.startsWith("$")) {
                text = context.jsonValue(lifetime).map(ResponseContext::text)
                        .orElseThrow(() -> new IllegalArgumentException("JSON path " + lifetime + " not found"));
            }
            long seconds = new BigDecimal(text.trim()).longValue();
            long expiresAt = Math.addExact(now.toEpochMilli(), Math.multiplyExact(seconds, 1000L));
            return new Result(capture, true, value, "", expiresAt);
        } catch (NumberFormatException error) {
            return new Result(capture, true, value, "Lifetime is not a number of seconds", null);
        } catch (IllegalArgumentException | ArithmeticException error) {
            return new Result(capture, true, value, "Lifetime ignored: " + error.getMessage(), null);
        }
    }
}
