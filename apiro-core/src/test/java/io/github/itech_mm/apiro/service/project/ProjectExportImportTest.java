package io.github.itech_mm.apiro.service.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.ProjectExporter.ExportSummary;
import io.github.itech_mm.apiro.service.project.ProjectImporter.ImportedProject;
import io.github.itech_mm.apiro.service.project.ProjectImporter.SourceFormat;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectExportImportTest {

    private static Project sampleProject() {
        RequestItem listUsers = new RequestItem(
                "req-users",
                "List Users",
                HttpMethod.GET,
                "${baseUrl}/users/${orgId}",
                List.of(KeyValue.of("limit", "25")),
                List.of(KeyValue.of("X-Client", "apiro")),
                AuthConfig.inherit(),
                RequestBody.none(),
                null, null, null, null, null, null);
        RequestItem createUser = new RequestItem(
                "req-create",
                "Create User",
                HttpMethod.POST,
                "${baseUrl}/users",
                List.of(),
                List.of(KeyValue.of("Content-Type", "application/json")),
                AuthConfig.bearer("hardcoded-secret-token"),
                RequestBody.of(BodyType.JSON, "{\"name\":\"Ada\"}"),
                null, null, null, null, null, null);
        Folder usersFolder = new Folder(
                "fld-users",
                "Users",
                AuthConfig.inherit(),
                List.of(),
                List.of(),
                null,
                List.of(listUsers, createUser),
                List.of(),
                List.of());
        ScenarioItem smoke = ScenarioItem.of("Smoke Flow");

        Environment dev = new Environment("env-dev", "Development", List.of(
                Variable.of("baseUrl", "https://dev.example.com"),
                new Variable("apiSecret", "top-secret-dev", true, true)), false);
        Environment prod = new Environment("env-prod", "Production", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                new Variable("apiSecret", "top-secret-prod", true, true)), false);

        MockRule mock = MockRule.of("Mock Users", MockMatch.of(HttpMethod.GET, "/users"), MockResponse.of(200, "{\"ok\":true}"));

        return new Project(
                Project.FORMAT,
                Project.CURRENT_VERSION,
                "proj-orig-1",
                "Payments API",
                "Core billing endpoints",
                null,
                AuthConfig.none(),
                List.of(KeyValue.of("Accept", "application/json")),
                List.of(Variable.of("baseUrl", "https://api.example.com")),
                List.of(dev, prod),
                List.of(usersFolder, smoke),
                List.of(),
                List.of(),
                List.of(mock),
                null);
    }

    @Test
    void exportsAndReimportsApiroProjectWithSecretRedactionAndFreshId(@TempDir Path temp) throws IOException {
        Project original = sampleProject();
        Path exported = temp.resolve("payments.apiro.json");
        List<Double> exportProgress = new ArrayList<>();

        ExportSummary summary = ProjectExporter.exportToFile(
                original,
                ProjectExportOptions.defaults(),
                exported,
                (fraction, message) -> exportProgress.add(fraction),
                () -> false);

        assertEquals(2, summary.requestCount());
        assertEquals(1, summary.folderCount());
        assertEquals(1, summary.scenarioCount());
        assertEquals(1, summary.mockCount());
        assertEquals(2, summary.environmentCount());
        assertEquals(2, summary.secretCount());
        assertFalse(exportProgress.isEmpty());
        assertEquals(1.0, exportProgress.get(exportProgress.size() - 1), 1e-6);

        String raw = Files.readString(exported, StandardCharsets.UTF_8);
        assertFalse(raw.contains("top-secret-dev"), "Secret env values must be stripped by default");
        assertFalse(raw.contains("top-secret-prod"), "Secret env values must be stripped by default");

        List<Double> importProgress = new ArrayList<>();
        ImportedProject imported = ProjectImporter.importFile(
                exported,
                (fraction, message) -> importProgress.add(fraction),
                () -> false);

        assertEquals(SourceFormat.APIRO_PROJECT, imported.sourceFormat());
        assertEquals("Payments API", imported.project().name());
        assertEquals("Core billing endpoints", imported.project().description());
        assertNotEquals(original.id(), imported.project().id(), "Imported project must receive a fresh ID");
        assertEquals(2, imported.requestCount());
        assertEquals(1, imported.folderCount());
        assertEquals(1, imported.scenarioCount());
        assertEquals(1, imported.mockCount());
        assertEquals(2, imported.environmentCount());
        assertEquals(1.0, importProgress.get(importProgress.size() - 1), 1e-6);
    }

    @Test
    void respectsExportFiltersAndOptInSecrets(@TempDir Path temp) throws IOException {
        Project original = sampleProject();
        ProjectExportOptions opts = new ProjectExportOptions(
                ProjectTransferFormat.APIRO_JSON,
                false,
                false,
                true,
                Set.of("env-dev"),
                true);

        Path exported = temp.resolve("filtered.apiro.json");
        ProjectExporter.exportToFile(original, opts, exported, null, null);
        String raw = Files.readString(exported, StandardCharsets.UTF_8);
        assertTrue(raw.contains("top-secret-dev"), "Opt-in includeSecrets should retain selected env secret");
        assertFalse(raw.contains("top-secret-prod"), "Unselected environment should be excluded");

        ImportedProject imported = ProjectImporter.importFile(exported);
        assertEquals(0, imported.scenarioCount());
        assertEquals(0, imported.mockCount());
        assertEquals(1, imported.environmentCount());
        assertEquals("Development", imported.project().environments().get(0).name());
    }

    @Test
    void exportsAndReimportsPostmanV21Collection(@TempDir Path temp) throws IOException {
        Project original = sampleProject();
        ProjectExportOptions opts = new ProjectExportOptions(
                ProjectTransferFormat.POSTMAN_V21,
                false, false, false, Set.of(), false);
        Path exported = temp.resolve("payments.postman_collection.json");
        ProjectExporter.exportToFile(original, opts, exported, null, null);

        String json = Files.readString(exported, StandardCharsets.UTF_8);
        assertTrue(json.contains("collection/v2.1.0/collection.json"));
        assertTrue(json.contains("{{baseUrl}}/users/{{orgId}}"));
        assertFalse(json.contains("hardcoded-secret-token"), "Hardcoded auth tokens must be stripped by default");

        ImportedProject imported = ProjectImporter.importFile(exported);
        assertEquals(SourceFormat.POSTMAN, imported.sourceFormat());
        assertEquals("Payments API", imported.project().name());
        assertEquals(2, imported.requestCount());
    }

    @Test
    void exportsAndReimportsOpenApi30Spec(@TempDir Path temp) throws IOException {
        Project original = sampleProject();
        ProjectExportOptions opts = new ProjectExportOptions(
                ProjectTransferFormat.OPENAPI_30,
                false, false, false, Set.of(), false);
        Path exported = temp.resolve("payments.openapi.json");
        ProjectExporter.exportToFile(original, opts, exported, null, null);

        String json = Files.readString(exported, StandardCharsets.UTF_8);
        assertTrue(json.contains("\"openapi\": \"3.0.3\""));
        assertTrue(json.contains("\"/users/{orgId}\""));
        assertTrue(json.contains("https://api.example.com"));

        ImportedProject imported = ProjectImporter.importFile(exported);
        assertEquals(SourceFormat.OPENAPI, imported.sourceFormat());
        assertEquals("Payments API", imported.project().name());
        assertEquals(2, imported.requestCount());
    }

    @Test
    void supportsCancellationAndRejectsInvalidFiles(@TempDir Path temp) throws IOException {
        Path yaml = temp.resolve("spec.yaml");
        Files.writeString(yaml, "openapi: 3.0.0\ninfo:\n  title: Demo\n", StandardCharsets.UTF_8);
        IOException yamlErr = assertThrows(IOException.class, () -> ProjectImporter.importFile(yaml));
        assertTrue(yamlErr.getMessage().contains("YAML"));

        Path valid = temp.resolve("ok.apiro.json");
        ProjectExporter.exportToFile(sampleProject(), ProjectExportOptions.defaults(), valid, null, null);
        assertThrows(CancellationException.class,
                () -> ProjectImporter.importFile(valid, null, () -> true));
    }
}
