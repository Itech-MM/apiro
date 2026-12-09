package io.github.itech_mm.apiro.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MockCommandServeTest {
    @TempDir
    Path tempDir;

    @Test
    void startsLocalMockHttpServerFromCliAndLogsHits() throws Exception {
        MockRule rule = MockRule.of("Hello Rule", MockMatch.of(HttpMethod.GET, "/hello"),
                MockResponse.of(200, "{\"msg\":\"${greeting}\"}"));
        Environment env = Environment.mock("Mock",
                List.of(Variable.of("baseUrl", "http://localhost:9000/v1"), Variable.of("greeting", "world")));
        Project project = Project.create("Demo")
                .withEnvironments(List.of(env))
                .withMocks(List.of(rule));
        Path projectFile = tempDir.resolve("demo.apiro.json");
        ProjectStore.save(project, LocalState.empty(), projectFile);

        MockCommand command = new MockCommand();
        Arguments args = Arguments.parse(
                List.of("serve", projectFile.toString(), "--port", "0", "-e", "Mock", "--cors"),
                command.valueOptions(), command.flagOptions());

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);

        try (MockCommand.ActiveServer active = MockCommand.startServer(projectFile.toString(), args, out, err)) {
            int port = active.server().port();
            assertTrue(port > 0);
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v1/hello")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertEquals("{\"msg\":\"world\"}", response.body());
            assertEquals("*", response.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        }

        String printed = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(printed.contains("Apiro mock server listening on http://127.0.0.1:"));
        assertTrue(printed.contains("GET /v1/hello -> 200 (matched: Hello Rule"));
    }
}
