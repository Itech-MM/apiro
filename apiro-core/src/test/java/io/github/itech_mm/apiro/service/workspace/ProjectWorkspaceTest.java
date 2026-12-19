package io.github.itech_mm.apiro.service.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectWorkspaceTest {

    @TempDir
    Path tempDir;

    @Test
    void registersResolvesAndLooksUpWorkspaceItems() throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                new Variable("token", "secret-token", true, true)));
        RequestItem health = new RequestItem(
                "r-health",
                "Health",
                HttpMethod.GET,
                "${baseUrl}/health",
                List.of(),
                List.of(),
                AuthConfig.bearer("${token}"),
                RequestBody.of(BodyType.NONE, ""),
                null);
        Folder system = new Folder("f-system", "System", null, List.of(), List.of(), null, List.of(health));
        ScenarioItem smoke = new ScenarioItem("s-smoke", "Smoke", List.of(), List.of(), List.of(), null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(system, smoke));

        Path projectFile = tempDir.resolve("shop.apiro.json");
        ProjectStore.save(project, LocalState.empty(), projectFile);

        ProjectWorkspace workspace = ProjectWorkspace.at(tempDir.resolve("home"));
        workspace.registry().add(new ProjectRegistry.Entry("shop", projectFile.toString(), null));

        assertEquals(projectFile.toString(), workspace.resolve("shop"));
        Project loaded = workspace.open("shop").project();

        ProjectLookup.Found found = workspace.findRequest(loaded, "r-health");
        assertEquals("System / Health", found.path());
        assertEquals("f-system", workspace.findFolder(loaded, "System").folder().id());
        assertEquals("s-smoke", workspace.findScenario(loaded, "Smoke").scenario().id());
        Environment env = workspace.findEnvironment(loaded, "DEV");
        assertEquals("dev", env.name());

        RequestDetails details = workspace.requestDetails(loaded, found, env);
        assertEquals("Bearer", details.auth().type());
        assertEquals("${token}", details.auth().token());
        assertTrue(details.variables().stream()
                .anyMatch(used -> used.name().equals("token") && used.secret() && "(hidden)".equals(used.value())));
    }

    @Test
    void throwsWorkspaceExceptionForMissingProjectOrItem() {
        ProjectWorkspace workspace = ProjectWorkspace.at(tempDir.resolve("empty-home"));
        assertThrows(WorkspaceException.class, () -> workspace.resolve("missing"));
        Project empty = Project.create("empty");
        assertThrows(WorkspaceException.class, () -> workspace.findRequest(empty, "no-such-id"));
        assertThrows(WorkspaceException.class, () -> workspace.findEnvironment(empty, "dev"));
        assertThrows(WorkspaceException.class, () -> workspace.findFolder(empty, "Orders"));
        assertThrows(WorkspaceException.class, () -> workspace.findScenario(empty, "Smoke"));
    }
}
