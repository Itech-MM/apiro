package io.github.itech_mm.apiro.service.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.service.capture.CapturedValues.Entry;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CapturedValuesTest {

    @Test
    void sessionValuesAreKeptPerEnvironment() {
        SessionValues session = new SessionValues();
        session.put("dev", "token", "t1");
        session.put("prod", "token", "t2");
        assertEquals(Map.of("token", "t1"), session.snapshot("dev"));
        assertEquals(Map.of("token", "t2"), session.snapshot("prod"));
        assertEquals(Map.of(), session.snapshot("none"));
    }

    @Test
    void aSnapshotIsACopy() {
        SessionValues session = new SessionValues();
        session.put("dev", "a", "1");
        Map<String, String> copy = session.snapshot("dev");
        copy.put("b", "2");
        session.put("dev", "c", "3");
        assertEquals(Map.of("a", "1", "c", "3"), session.snapshot("dev"));
    }

    @Test
    void removesOneNameOneEnvironmentOrEverything() {
        SessionValues session = new SessionValues();
        session.put("dev", "a", "1");
        session.put("dev", "b", "2");
        session.put("prod", "a", "3");
        session.remove("dev", "a");
        assertEquals(Map.of("b", "2"), session.snapshot("dev"));
        session.clear("dev");
        assertEquals(Map.of(), session.snapshot("dev"));
        assertEquals(Map.of("a", "3"), session.snapshot("prod"));
        session.clear();
        assertEquals(Map.of(), session.snapshot("prod"));
    }

    @Test
    void listsEnvironmentAndSessionValuesWithTheirStore() {
        LocalState state = LocalState.empty().withCaptured("dev", "saved", "s");
        SessionValues session = new SessionValues();
        session.put("dev", "temp", "t");
        assertEquals(List.of(new Entry("saved", "s", Capture.Store.ENVIRONMENT),
                new Entry("temp", "t", Capture.Store.SESSION)), CapturedValues.entries(state, session, "dev"));
    }

    @Test
    void aSessionValueWinsOverAnEnvironmentValueOfTheSameName() {
        LocalState state = LocalState.empty().withCaptured("dev", "token", "saved");
        SessionValues session = new SessionValues();
        session.put("dev", "token", "fresh");
        assertEquals(List.of(new Entry("token", "fresh", Capture.Store.SESSION)),
                CapturedValues.entries(state, session, "dev"));
    }

    @Test
    void buildsAVariableLayerForTheResolver() {
        LocalState state = LocalState.empty().withCaptured("dev", "a", "1");
        SessionValues session = new SessionValues();
        session.put("dev", "b", "2");
        assertEquals(List.of(Variable.of("a", "1"), Variable.of("b", "2")),
                CapturedValues.layer(state, session, "dev"));
    }

    @Test
    void otherEnvironmentsContributeNothing() {
        LocalState state = LocalState.empty().withCaptured("prod", "a", "1");
        SessionValues session = new SessionValues();
        session.put("prod", "b", "2");
        assertTrue(CapturedValues.layer(state, session, "dev").isEmpty());
    }
}
