package io.github.itech_mm.apiro.service.capture;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.scenario.Extractors;
import io.github.itech_mm.apiro.service.scenario.ResponseContext;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.ArrayList;
import java.util.List;

public final class Captures {

    private static final String RESERVED_PREFIX = "request.";

    public record Result(Capture capture, boolean success, String value, String error) {

        static Result ok(Capture capture, String value) {
            return new Result(capture, true, value, "");
        }

        static Result failed(Capture capture, String error) {
            return new Result(capture, false, "", error);
        }
    }

    public record Outcome(List<Result> results, LocalState state) {
    }

    private Captures() {
    }

    public static List<Result> evaluate(List<Capture> captures, ResponseData response) {
        ResponseContext context = ResponseContext.of(response);
        List<Result> results = new ArrayList<>();
        for (Capture capture : captures) {
            if (capture.enabled()) {
                results.add(evaluate(capture, context));
            }
        }
        return List.copyOf(results);
    }

    public static Outcome apply(List<Capture> captures, ResponseData response, String environmentId,
                                LocalState state, SessionValues session) {
        List<Result> results = evaluate(captures, response);
        LocalState next = state;
        for (Result result : results) {
            if (!result.success()) {
                continue;
            }
            Capture capture = result.capture();
            if (capture.store() == Capture.Store.ENVIRONMENT) {
                next = next.withCaptured(environmentId, capture.name(), result.value());
                session.remove(environmentId, capture.name());
            } else {
                session.put(environmentId, capture.name(), result.value());
                next = next.withoutCaptured(environmentId, capture.name());
            }
        }
        return new Outcome(results, next);
    }

    private static Result evaluate(Capture capture, ResponseContext context) {
        if (capture.name().isEmpty()) {
            return Result.failed(capture, "Name is empty");
        }
        if (!VariableResolver.isValidName(capture.name()) || capture.name().startsWith(RESERVED_PREFIX)) {
            return Result.failed(capture, "'" + capture.name() + "' is not an allowed variable name");
        }
        Extractors.Result found = Extractors.extract(capture.extractor(), context);
        return found.success() ? Result.ok(capture, found.value()) : Result.failed(capture, found.error());
    }
}
