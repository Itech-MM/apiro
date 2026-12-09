package io.github.itech_mm.apiro.ui.page.mocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

class MockServerServiceTest {
    @Test
    void startsHotUpdatesLogsHitsAndStopsCleanly() throws Exception {
        MockRule initial = MockRule.of("Status Rule", MockMatch.of(HttpMethod.GET, "/status"),
                MockResponse.of(200, "{\"state\":\"v1\"}"));
        Environment env = Environment.mock("Mock", List.of(Variable.of("baseUrl", "http://localhost:9000/api")));
        Project project = Project.create("DesktopDemo")
                .withEnvironments(List.of(env))
                .withMocks(List.of(initial));

        MockServerService service = new MockServerService();
        try {
            int port = service.start(project, env.id(), project.mocks(), 0, true);
            assertTrue(port > 0);
            assertTrue(service.isRunning());
            assertEquals("http://127.0.0.1:" + port, service.baseUrlProperty().get());

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> r1 = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/status")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, r1.statusCode());
            assertEquals("{\"state\":\"v1\"}", r1.body());
            assertEquals(1L, service.hitCountProperty().get());
            assertEquals(1, service.recentLogs().size());

            MockRule updatedRule = initial.withResponses(List.of(MockResponse.of(200, "{\"state\":\"v2\"}")));
            service.updateIfRunning(project.withMocks(List.of(updatedRule)), env.id());

            HttpResponse<String> r2 = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/status")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals("{\"state\":\"v2\"}", r2.body());
            assertEquals(2L, service.hitCountProperty().get());

            service.clearLogs();
            assertEquals(0L, service.hitCountProperty().get());
            assertTrue(service.recentLogs().isEmpty());
        } finally {
            service.shutdown();
        }
        assertFalse(service.isRunning());
    }
}
