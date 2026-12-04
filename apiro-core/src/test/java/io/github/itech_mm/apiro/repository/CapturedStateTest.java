package io.github.itech_mm.apiro.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CapturedStateTest {

    private static Project project(String... environmentIds) {
        List<Environment> environments = java.util.Arrays.stream(environmentIds)
                .map(id -> new Environment(id, id, List.of(Variable.of("a", "1")))).toList();
        return new Project(null, 0, "p1", "Shop", null, null, null, null, null, environments, null);
    }

    @Test
    void storesValuesPerEnvironment() {
        LocalState state = LocalState.empty().withCaptured("dev", "token", "t1").withCaptured("prod", "token", "t2");
        assertEquals(Map.of("token", "t1"), state.captured("dev"));
        assertEquals(Map.of("token", "t2"), state.captured("prod"));
        assertEquals(Map.of(), state.captured("other"));
    }

    @Test
    void replacesAnExistingValue() {
        LocalState state = LocalState.empty().withCaptured("dev", "token", "old").withCaptured("dev", "token", "new");
        assertEquals("new", state.captured("dev").get("token"));
    }

    @Test
    void removesOneNameOrAWholeEnvironment() {
        LocalState state = LocalState.empty().withCaptured("dev", "a", "1").withCaptured("dev", "b", "2");
        assertEquals(Map.of("b", "2"), state.withoutCaptured("dev", "a").captured("dev"));
        assertEquals(Map.of(), state.withoutCaptured("dev").captured("dev"));
        assertSame(state, state.withoutCaptured("dev", "missing"));
        assertSame(state, state.withoutCaptured("nowhere"));
    }

    @Test
    void anEmptyEnvironmentIsNotKept() {
        LocalState state = LocalState.empty().withCaptured("dev", "a", "1").withoutCaptured("dev", "a");
        assertTrue(state.captured().isEmpty());
    }

    @Test
    void everyOtherWithMethodKeepsCapturedValues() {
        LocalState state = LocalState.empty().withCaptured("dev", "token", "t1");
        RequestItem draft = RequestItem.of("r", HttpMethod.GET, "http://a");
        assertEquals("t1", state.withActiveEnvironment("dev").captured("dev").get("token"));
        assertEquals("t1", state.withSecret("dev", "k", "v").captured("dev").get("token"));
        assertEquals("t1", state.withDrafts(Map.of(draft.id(), draft)).captured("dev").get("token"));
        assertEquals("t1", state.withScenarioDrafts(Map.of()).captured("dev").get("token"));
        assertEquals("t1", state.withLastRun("r", null).captured("dev").get("token"));
    }

    @Test
    void theOlderConstructorStartsWithoutCapturedValues() {
        assertTrue(new LocalState("e1", null, null, null, null).captured().isEmpty());
    }

    @Test
    void splitKeepsValuesOfKnownEnvironmentsAndTheNoEnvironmentSlot() {
        LocalState state = LocalState.empty().withCaptured("dev", "a", "1").withCaptured("", "b", "2")
                .withCaptured("gone", "c", "3");
        LocalState saved = SecretSplitter.split(project("dev"), state).state();
        assertEquals(Map.of("a", "1"), saved.captured("dev"));
        assertEquals(Map.of("b", "2"), saved.captured(""));
        assertEquals(Map.of(), saved.captured("gone"));
    }

    @Test
    void valuesComeBackFromTheLocalFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("shop.apiro.json");
        LocalState state = LocalState.empty().withCaptured("dev", "token", "t1");
        LocalStateStore.save(state, file, "p1");
        assertEquals(Map.of("token", "t1"), LocalStateStore.load(file, "p1").captured("dev"));
    }

    @Test
    void capturedValuesStayOutOfTheProjectFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("shop.apiro.json");
        ProjectStore.save(project("dev"), LocalState.empty().withCaptured("dev", "token", "super-secret-value"), file);
        assertTrue(!Files.readString(file).contains("super-secret-value"));
        assertEquals("super-secret-value", ProjectStore.open(file).state().captured("dev").get("token"));
    }

    @Test
    void readsLocalFilesWrittenBeforeCapturedValuesExisted(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("shop.apiro.json");
        Path local = LocalStateStore.pathFor(file, "p1");
        Files.createDirectories(local.getParent());
        Files.writeString(local, "{\"activeEnvironmentId\":\"dev\",\"secrets\":{\"dev\":{\"k\":\"v\"}}}");
        LocalState loaded = LocalStateStore.load(file, "p1");
        assertTrue(loaded.captured().isEmpty());
        assertEquals("v", loaded.secret("dev", "k"));
    }
}
