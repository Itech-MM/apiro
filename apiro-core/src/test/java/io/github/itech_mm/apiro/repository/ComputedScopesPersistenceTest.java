package io.github.itech_mm.apiro.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ComputedScopesPersistenceTest {

    private static final ComputedVariable PROJECT_ROW = ComputedVariable.of("stamp", "uuid", Map.of());

    private static final ComputedVariable FOLDER_ROW = ComputedVariable.of("trace", "uuid", Map.of());

    private static Project project(List<ComputedVariable> projectRows, List<ComputedVariable> folderRows) {
        RequestItem request = RequestItem.of("r", HttpMethod.GET, "http://api.test");
        Folder folder = new Folder("f", "f", null, null, null, null, List.of(request), folderRows);
        return new Project(null, 0, null, "p", null, null, null, null, null, null, List.of(folder), projectRows);
    }

    private static Folder folderOf(Project project) {
        return (Folder) project.items().get(0);
    }

    @Test
    void keepsProjectAndFolderRowsAcrossSaveAndLoad() {
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(List.of(PROJECT_ROW), List.of(FOLDER_ROW))));
        assertEquals(List.of(PROJECT_ROW), loaded.computed());
        assertEquals(List.of(FOLDER_ROW), folderOf(loaded).computed());
        assertEquals(Project.COMPUTED_VERSION, loaded.version());
    }

    @Test
    void stampsTheNewVersionForFolderRowsAlone() {
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(List.of(), List.of(FOLDER_ROW))));
        assertEquals(Project.COMPUTED_VERSION, loaded.version());
    }

    @Test
    void stampsTheNewVersionForProjectRowsAlone() {
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(List.of(PROJECT_ROW), List.of())));
        assertEquals(Project.COMPUTED_VERSION, loaded.version());
    }

    @Test
    void keepsTheOldVersionWithoutRows() {
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(List.of(), List.of())));
        assertEquals(Project.BASE_VERSION, loaded.version());
        assertTrue(loaded.computed().isEmpty());
        assertTrue(folderOf(loaded).computed().isEmpty());
    }

    @Test
    void readsFilesWrittenBeforeTheFieldExisted() {
        String json = "{\"format\":\"apiro-project\",\"version\":8,\"name\":\"p\","
                + "\"items\":[{\"type\":\"folder\",\"name\":\"f\",\"items\":[]}]}";
        Project loaded = ProjectJson.fromJson(json);
        assertTrue(loaded.computed().isEmpty());
        assertTrue(folderOf(loaded).computed().isEmpty());
    }

    @Test
    void treeEditsKeepProjectAndFolderRows() {
        Project source = project(List.of(PROJECT_ROW), List.of(FOLDER_ROW));
        ProjectItem added = RequestItem.of("n", HttpMethod.GET, "http://api.test/n");
        Project edited = ProjectTree.withAdded(source, "f", added);
        edited = ProjectTree.withRenamed(edited, "f", "renamed");
        edited = ProjectTree.withMoved(edited, added.id(), "", "", false);
        assertEquals(List.of(PROJECT_ROW), edited.computed());
        Folder folder = edited.items().stream().filter(Folder.class::isInstance).map(Folder.class::cast)
                .findFirst().orElseThrow();
        assertEquals("renamed", folder.name());
        assertEquals(List.of(FOLDER_ROW), folder.computed());
    }

    @Test
    void duplicatingAFolderCopiesItsRows() {
        Folder copy = (Folder) ProjectTree.copyOf(folderOf(project(List.of(), List.of(FOLDER_ROW))));
        assertEquals(List.of(FOLDER_ROW), copy.computed());
        assertEquals("f copy", copy.name());
    }
}
