package io.github.itech_mm.apiro.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectSessionSaveTest {

    private static Project sampleProject() {
        RequestItem first = new RequestItem("r1", "First", HttpMethod.GET, "https://example.test/one", null, null,
                null, null, null);
        RequestItem second = new RequestItem("r2", "Second", HttpMethod.POST, "https://example.test/two", null, null,
                null, null, null);
        Folder folder = new Folder("f1", "Auth", null, null, List.of(), null, List.of(first));
        return new Project(null, 0, "p1", "Demo", null, null, null, null, null, null, List.of(folder, second));
    }

    @Test
    void saveProjectWritesFileWithoutFlushingOpenTabEdits(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("demo.apiro.json");
        ProjectSession session = new ProjectSession(new ProjectRegistry(dir.resolve("cli-home")));
        session.create(file, sampleProject());

        AtomicBoolean flushed = new AtomicBoolean(false);
        session.registerFlush(() -> flushed.set(true));

        session.saveProject();
        assertFalse(flushed.get());

        session.save();
        assertTrue(flushed.get());
    }

    @Test
    void folderChangesAutoSaveWithoutFlushingOrLosingOpenRequestDrafts(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("demo.apiro.json");
        ProjectSession session = new ProjectSession(new ProjectRegistry(dir.resolve("cli-home")));
        session.create(file, sampleProject());

        OpenProject open = session.activeProperty().get();
        RequestItem unsavedDraft = new RequestItem("r1", "First", HttpMethod.GET, "https://example.test/edited", null,
                null, null, null, null);
        open.setDrafts(Map.of("r1", unsavedDraft));

        AtomicBoolean flushed = new AtomicBoolean(false);
        session.registerFlush(() -> flushed.set(true));

        session.updateProject(current -> {
            Folder folder = (Folder) current.findItem("f1").orElseThrow();
            return ProjectTree.withFolder(current, folder.withVariables(List.of(Variable.of("env", "staging"))));
        });
        session.saveProject();

        assertFalse(flushed.get());
        Project reloaded = ProjectStore.open(file).project();
        Folder savedFolder = (Folder) reloaded.findItem("f1").orElseThrow();
        assertEquals(List.of(Variable.of("env", "staging")), savedFolder.variables());
        assertEquals("https://example.test/one", ((RequestItem) reloaded.findItem("r1").orElseThrow()).url());
        assertEquals("https://example.test/edited", open.drafts().get("r1").url());
    }

    @Test
    void duplicateDoesNotFlushUnrelatedDirtyTabs(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("demo.apiro.json");
        ProjectSession session = new ProjectSession(new ProjectRegistry(dir.resolve("cli-home")));
        session.create(file, sampleProject());

        AtomicBoolean flushed = new AtomicBoolean(false);
        session.registerFlush(() -> flushed.set(true));

        String copyId = session.duplicate("f1").orElseThrow();

        assertFalse(flushed.get());
        Project reloaded = ProjectStore.open(file).project();
        assertTrue(reloaded.findItem(copyId).isPresent());
    }
}
