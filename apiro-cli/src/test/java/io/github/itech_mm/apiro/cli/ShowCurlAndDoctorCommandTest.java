package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShowCurlAndDoctorCommandTest {

    @TempDir
    Path tempDir;

    @Test
    void showCurlMasksSecretsByDefaultAndRevealsWhenRequested() throws Exception {
        Environment dev = Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.example.com"),
                Variable.secret("apiToken")));
        RequestItem postOrder = new RequestItem(
                "r-order",
                "Create Order",
                HttpMethod.POST,
                "${baseUrl}/orders",
                List.of(),
                List.of(KeyValue.of("X-Debug", "1")),
                AuthConfig.bearer("${apiToken}"),
                RequestBody.of(BodyType.JSON, "{\"item\":\"book\"}"),
                null);
        Project project = Project.create("shop")
                .withEnvironments(List.of(dev))
                .withItems(List.of(postOrder));
        LocalState state = new LocalState(dev.id(), Map.of(dev.id(), Map.of("apiToken", "super-secret-xyz")), null, null, null);
        Path projectFile = tempDir.resolve("shop.apiro.json");
        ProjectStore.save(project, state, projectFile);

        ShowCommand show = new ShowCommand();
        ByteArrayOutputStream maskedOut = new ByteArrayOutputStream();
        int code = show.run(
                Arguments.parse(List.of(projectFile.toString(), "r-order", "-e", "dev", "--curl"),
                        show.valueOptions(), show.flagOptions()),
                new PrintStream(maskedOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(0, code);
        String masked = maskedOut.toString(StandardCharsets.UTF_8);
        assertTrue(masked.contains("curl -X POST 'https://api.example.com/orders'"));
        assertTrue(masked.contains("Bearer ***"));
        assertFalse(masked.contains("super-secret-xyz"));

        ByteArrayOutputStream revealOut = new ByteArrayOutputStream();
        int revealCode = show.run(
                Arguments.parse(List.of(projectFile.toString(), "r-order", "-e", "dev", "--curl", "--reveal"),
                        show.valueOptions(), show.flagOptions()),
                new PrintStream(revealOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(0, revealCode);
        String revealed = revealOut.toString(StandardCharsets.UTF_8);
        assertTrue(revealed.contains("super-secret-xyz"));

        assertThrows(CliException.class, () -> show.run(
                Arguments.parse(List.of(projectFile.toString(), "r-order", "--reveal"),
                        show.valueOptions(), show.flagOptions()),
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream())));
    }

    @Test
    void doctorReportsIssuesPrintsJsonAndRespectsFailFlag() throws Exception {
        Environment dev = Environment.of("dev", List.of(Variable.secret("apiToken")));
        RequestItem req = new RequestItem(
                "r-1",
                "List",
                HttpMethod.GET,
                "${baseUrl}/v1/${tenant}/items",
                List.of(),
                List.of(),
                AuthConfig.bearer("${apiToken}"),
                null,
                null);
        Project project = Project.create("billing")
                .withEnvironments(List.of(dev))
                .withItems(List.of(req));
        Path projectFile = tempDir.resolve("billing.apiro.json");
        ProjectStore.save(project, LocalState.empty(), projectFile);

        DoctorCommand doctor = new DoctorCommand();
        ByteArrayOutputStream jsonOut = new ByteArrayOutputStream();
        int exitFail = doctor.run(
                Arguments.parse(List.of(projectFile.toString(), "-e", "dev", "--json", "--fail"),
                        doctor.valueOptions(), doctor.flagOptions()),
                new PrintStream(jsonOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(1, exitFail);
        String json = jsonOut.toString(StandardCharsets.UTF_8);
        assertTrue(json.contains("MISSING_BASE_URL"));
        assertTrue(json.contains("EMPTY_SECRET"));
        assertTrue(json.contains("UNRESOLVED_VAR"));

        Project fixed = project.withEnvironments(List.of(Environment.of("dev", List.of(
                Variable.of("baseUrl", "https://api.billing.test"),
                Variable.of("tenant", "t1"),
                new Variable("apiToken", "tok_ok", true, true)))));
        Path fixedFile = tempDir.resolve("billing-fixed.apiro.json");
        ProjectStore.save(fixed, LocalState.empty(), fixedFile);

        ByteArrayOutputStream okOut = new ByteArrayOutputStream();
        int exitOk = doctor.run(
                Arguments.parse(List.of(fixedFile.toString(), "--fail"),
                        doctor.valueOptions(), doctor.flagOptions()),
                new PrintStream(okOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(0, exitOk);
        assertTrue(okOut.toString(StandardCharsets.UTF_8).contains("All checks passed"));
    }
}
