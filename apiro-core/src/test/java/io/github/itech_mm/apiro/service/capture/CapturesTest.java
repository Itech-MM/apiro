package io.github.itech_mm.apiro.service.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Extractor.Source;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.capture.Captures.Outcome;
import io.github.itech_mm.apiro.service.capture.Captures.Result;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CapturesTest {

    private static final String BODY = "{\"data\":{\"accessToken\":\"tok\",\"expires\":3600},\"id\":\"abc-123\"}";

    private static ResponseData response(int status, String body) {
        return new ResponseData(status, "", 5, 2, body.length(), 1,
                List.of(KeyValue.of("X-Request-Id", "r-42")), List.of(), body);
    }

    private static Capture row(String name, Source source, String expression, Capture.Store store) {
        return new Capture(name, source, expression, store, true);
    }

    private static Outcome run(List<Capture> captures, LocalState state, SessionValues session) {
        return Captures.apply(captures, response(200, BODY), "dev", state, session);
    }

    @Test
    void readsEverySourceLikeScenarioExtractors() {
        List<Result> results = Captures.evaluate(List.of(
                Capture.of("token", Source.JSON_PATH, "$.data.accessToken"),
                Capture.of("rid", Source.HEADER, "x-request-id"),
                Capture.of("code", Source.STATUS, ""),
                Capture.of("num", Source.REGEX, "\"id\":\"([a-z]+)-")), response(201, BODY));
        assertEquals(List.of("tok", "r-42", "201", "abc"), results.stream().map(Result::value).toList());
        assertTrue(results.stream().allMatch(Result::success));
    }

    @Test
    void skipsDisabledRows() {
        Capture off = new Capture("a", Source.STATUS, "", Capture.Store.SESSION, false);
        assertTrue(Captures.evaluate(List.of(off), response(200, BODY)).isEmpty());
    }

    @Test
    void sessionRowsGoToMemoryOnly() {
        SessionValues session = new SessionValues();
        Outcome outcome = run(List.of(row("token", Source.JSON_PATH, "$.data.accessToken", Capture.Store.SESSION)),
                LocalState.empty(), session);
        assertEquals(Map.of("token", "tok"), session.snapshot("dev"));
        assertTrue(outcome.state().captured().isEmpty());
    }

    @Test
    void environmentRowsGoToTheLocalState() {
        SessionValues session = new SessionValues();
        Outcome outcome = run(List.of(row("token", Source.JSON_PATH, "$.data.accessToken",
                Capture.Store.ENVIRONMENT)), LocalState.empty(), session);
        assertEquals(Map.of("token", "tok"), outcome.state().captured("dev"));
        assertEquals(Map.of(), session.snapshot("dev"));
    }

    @Test
    void valuesAreStoredUnderTheGivenEnvironmentOnly() {
        SessionValues session = new SessionValues();
        Captures.apply(List.of(Capture.of("code", Source.STATUS, "")), response(200, BODY), "prod",
                LocalState.empty(), session);
        assertEquals(Map.of("code", "200"), session.snapshot("prod"));
        assertEquals(Map.of(), session.snapshot("dev"));
    }

    @Test
    void movingARowToAnotherStoreRemovesTheOldValue() {
        SessionValues session = new SessionValues();
        session.put("dev", "token", "stale");
        LocalState state = LocalState.empty().withCaptured("dev", "other", "keep");
        Outcome toEnvironment = run(List.of(row("token", Source.JSON_PATH, "$.data.accessToken",
                Capture.Store.ENVIRONMENT)), state, session);
        assertEquals(Map.of(), session.snapshot("dev"));
        assertEquals(Map.of("other", "keep", "token", "tok"), toEnvironment.state().captured("dev"));

        Outcome toSession = run(List.of(row("token", Source.JSON_PATH, "$.data.accessToken", Capture.Store.SESSION)),
                toEnvironment.state(), session);
        assertEquals(Map.of("token", "tok"), session.snapshot("dev"));
        assertEquals(Map.of("other", "keep"), toSession.state().captured("dev"));
    }

    @Test
    void aFailedRowKeepsTheExistingValueAndReportsWhy() {
        SessionValues session = new SessionValues();
        session.put("dev", "token", "old");
        LocalState state = LocalState.empty().withCaptured("dev", "saved", "old");
        Outcome outcome = run(List.of(
                row("token", Source.JSON_PATH, "$.missing", Capture.Store.SESSION),
                row("saved", Source.HEADER, "X-None", Capture.Store.ENVIRONMENT)), state, session);
        assertEquals(Map.of("token", "old"), session.snapshot("dev"));
        assertEquals(Map.of("saved", "old"), outcome.state().captured("dev"));
        assertTrue(outcome.results().stream().noneMatch(Result::success));
        assertTrue(outcome.results().get(0).error().contains("$.missing"));
        assertTrue(outcome.results().get(1).error().contains("X-None"));
    }

    @Test
    void goodRowsStillApplyWhenAnotherRowFails() {
        SessionValues session = new SessionValues();
        Outcome outcome = run(List.of(
                Capture.of("bad", Source.JSON_PATH, "$.nope"),
                Capture.of("code", Source.STATUS, "")), LocalState.empty(), session);
        assertFalse(outcome.results().get(0).success());
        assertTrue(outcome.results().get(1).success());
        assertEquals(Map.of("code", "200"), session.snapshot("dev"));
    }

    @Test
    void rejectsEmptyAndReservedNames() {
        SessionValues session = new SessionValues();
        Outcome outcome = run(List.of(
                Capture.of("", Source.STATUS, ""),
                Capture.of("request.url", Source.STATUS, ""),
                Capture.of("bad name", Source.STATUS, ""),
                Capture.of("$random", Source.STATUS, "")), LocalState.empty(), session);
        assertTrue(outcome.results().stream().noneMatch(Result::success));
        assertTrue(outcome.results().get(0).error().contains("empty"));
        assertTrue(outcome.results().get(1).error().contains("not an allowed"));
        assertEquals(Map.of(), session.snapshot("dev"));
    }

    @Test
    void aJsonPathOnANonJsonBodyFailsWithAMessage() {
        List<Result> results = Captures.evaluate(List.of(Capture.of("a", Source.JSON_PATH, "$.x")),
                response(200, "<html></html>"));
        assertFalse(results.get(0).success());
        assertTrue(results.get(0).error().contains("not JSON"));
    }

    @Test
    void nothingToApplyKeepsTheSameState() {
        LocalState state = LocalState.empty().withCaptured("dev", "a", "1");
        SessionValues session = new SessionValues();
        assertSame(state, run(List.of(), state, session).state());
        assertSame(state, run(List.of(Capture.of("bad", Source.JSON_PATH, "$.nope")), state, session).state());
    }

    @Test
    void laterRowsWinWhenTwoRowsShareAName() {
        SessionValues session = new SessionValues();
        run(List.of(Capture.of("v", Source.STATUS, ""), Capture.of("v", Source.HEADER, "X-Request-Id")),
                LocalState.empty(), session);
        assertEquals(Map.of("v", "r-42"), session.snapshot("dev"));
    }

    @Test
    void capturedValuesFeedTheResolverLayerRightAway() {
        SessionValues session = new SessionValues();
        Outcome outcome = run(List.of(Capture.of("token", Source.JSON_PATH, "$.data.accessToken")),
                LocalState.empty(), session);
        assertEquals("tok", CapturedValues.layer(outcome.state(), session, "dev").get(0).value());
    }
}
