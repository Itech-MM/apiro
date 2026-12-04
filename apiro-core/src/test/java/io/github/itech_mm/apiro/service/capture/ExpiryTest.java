package io.github.itech_mm.apiro.service.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor.Source;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.SecretSplitter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExpiryTest {

    private static final Instant NOW = Instant.ofEpochSecond(1_000_000);
    private static final String BODY = "{\"token\":\"tok\",\"expires_in\":3600}";

    private static ResponseData response() {
        return new ResponseData(200, "", 1, 1, BODY.length(), 1, List.of(), List.of(), BODY);
    }

    private static Capture row(Capture.Store store, String lifetime) {
        return new Capture("token", Source.JSON_PATH, "$.token", store, true, lifetime);
    }

    private static String jwt(String payload) {
        return "e30." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".sig";
    }

    @Test
    void lifetimeComesFromSecondsOrAJsonPath() {
        for (String lifetime : List.of("3600", "$.expires_in")) {
            Captures.Result result = Captures.evaluate(List.of(row(Capture.Store.SESSION, lifetime)),
                    response(), NOW).get(0);
            assertEquals(Long.valueOf(1_003_600_000L), result.expiresAt());
        }
    }

    @Test
    void aBadLifetimeStillCapturesTheValue() {
        Captures.Result result = Captures.evaluate(List.of(row(Capture.Store.SESSION, "$.nope")),
                response(), NOW).get(0);
        assertTrue(result.success());
        assertEquals("tok", result.value());
        assertTrue(result.error().contains("$.nope"));
    }

    @Test
    void expiryIsStoredWithTheValueAndReplacedByTheNextCapture() {
        for (Capture.Store store : Capture.Store.values()) {
            SessionValues session = new SessionValues();
            LocalState state = Captures.apply(List.of(row(store, "60")), response(), "dev",
                    LocalState.empty(), session, NOW).state();
            assertEquals(Long.valueOf(1_000_060_000L), CapturedValues.entries(state, session, "dev").get(0).expiresAt());
            state = Captures.apply(List.of(row(store, "")), response(), "dev", state, session, NOW).state();
            assertEquals(null, CapturedValues.entries(state, session, "dev").get(0).expiresAt());
        }
    }

    @Test
    void splittingSecretsKeepsTheExpiry() {
        Project project = Project.create("p").withEnvironments(
                List.of(new Environment("dev", "Dev", List.of())));
        LocalState state = LocalState.empty().withCaptured("dev", "token", "tok")
                .withCapturedExpiry("dev", "token", 5L);
        assertEquals(Long.valueOf(5L),
                SecretSplitter.split(project, state).state().capturedExpiry("dev", "token"));
    }

    @Test
    void aValueExpiresShortlyBeforeItsTime() {
        assertFalse(Expiry.isExpired("tok", NOW.toEpochMilli() + 60_000, NOW));
        assertTrue(Expiry.isExpired("tok", NOW.toEpochMilli() + 10_000, NOW));
        assertFalse(Expiry.isExpired("tok", null, NOW));
    }

    @Test
    void jwtExpIsUsedWhenNoLifetimeWasStored() {
        assertTrue(Expiry.isExpired(jwt("{\"exp\":999999}"), null, NOW));
        assertFalse(Expiry.isExpired(jwt("{\"exp\":1000600}"), null, NOW));
        assertFalse(Expiry.isExpired(jwt("{\"sub\":\"a\"}"), null, NOW));
        assertFalse(Expiry.isExpired("a.b.c", null, NOW));
        assertFalse(Expiry.isExpired(jwt("{\"exp\":999999}"), NOW.toEpochMilli() + 600_000, NOW));
    }
}
