package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScenarioCommandTest {
    @TempDir
    Path tempDir;

    @Test
    void listsRunsMockScenarioWritesReportsAndHandlesDatasetFailures() throws Exception {
        RequestItem login = new RequestItem("r-login", "Login", HttpMethod.POST,
                "${baseUrl}/login/${user}", null, null, null, null, null);
        RequestItem profile = new RequestItem("r-profile", "Profile", HttpMethod.GET,
                "${baseUrl}/profile?token=${tok}", null, null, null, null, null);
        Step step1 = new Step("s1", "r-login", "Login Step",
                List.of(new Extractor("tok", Extractor.Source.JSON_PATH, "$.token")),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                0, OnFailure.STOP, 0, 0);
        Step step2 = new Step("s2", "r-profile", "Profile Step", List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "${expected}")),
                0, OnFailure.STOP, 0, 0);
        ScenarioItem scenario = new ScenarioItem("sc-auth", "Auth Flow",
                List.of(Variable.of("user", "alice"), Variable.of("expected", "200")),
                List.of(step1, step2), List.of(), OnFailure.STOP, null);
        Environment mockEnv = Environment.mock("Mock",
                List.of(Variable.of("baseUrl", "http://mock.local/api")));
        MockRule loginRule = MockRule.of("Login Mock",
                MockMatch.of(HttpMethod.POST, "/login/alice"),
                MockResponse.of(200, "{\"token\":\"abc\"}"));
        MockRule loginBob = MockRule.of("Login Bob Mock",
                MockMatch.of(HttpMethod.POST, "/login/bob"),
                MockResponse.of(200, "{\"token\":\"bob-tok\"}"));
        MockRule profileOk = MockRule.of("Profile OK",
                MockMatch.of(HttpMethod.GET, "/profile"),
                MockResponse.of(200, "{\"ok\":true}"));
        Project project = new Project(null, 0, "p1", "Demo", null, null, null, null, null,
                List.of(mockEnv), List.of(login, profile, scenario))
                .withMocks(List.of(loginRule, loginBob, profileOk));

        Path projectFile = tempDir.resolve("demo.apiro.json");
        ProjectStore.save(project, LocalState.empty(), projectFile);

        ScenarioCommand command = new ScenarioCommand();
        command.transport((request, token, ssl, cookies) -> {
            throw new AssertionError("Should use mock environment");
        });

        ByteArrayOutputStream listOut = new ByteArrayOutputStream();
        int listCode = command.run(
                Arguments.parse(List.of("list", projectFile.toString(), "--json"),
                        command.valueOptions(), command.flagOptions()),
                new PrintStream(listOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(0, listCode);
        String listJson = listOut.toString(StandardCharsets.UTF_8);
        assertTrue(listJson.contains("\"Auth Flow\""));

        Path junitFile = tempDir.resolve("reports/junit.xml");
        Path htmlFile = tempDir.resolve("reports/report.html");
        ByteArrayOutputStream runOut = new ByteArrayOutputStream();
        int runCode = command.run(
                Arguments.parse(List.of("run", projectFile.toString(), "Auth Flow",
                        "-e", "Mock", "--junit", junitFile.toString(), "--html", htmlFile.toString(), "--fail"),
                        command.valueOptions(), command.flagOptions()),
                new PrintStream(runOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(0, runCode);
        assertTrue(Files.isRegularFile(junitFile));
        assertTrue(Files.isRegularFile(htmlFile));
        assertTrue(Files.readString(junitFile).contains("name=\"Login Step\""));

        Path csvFile = tempDir.resolve("users.csv");
        Files.writeString(csvFile, "user,expected\nalice,200\nbob,404\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream dataOut = new ByteArrayOutputStream();
        int failCode = command.run(
                Arguments.parse(List.of("run", projectFile.toString(), "sc-auth",
                        "-e", "Mock", "--dataset", csvFile.toString(), "--json", "--fail"),
                        command.valueOptions(), command.flagOptions()),
                new PrintStream(dataOut, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(3, failCode);
        String dataJson = dataOut.toString(StandardCharsets.UTF_8);
        assertTrue(dataJson.contains("\"state\": \"FAILED\""));
        assertTrue(dataJson.contains("\"iterations\""));
    }
}
