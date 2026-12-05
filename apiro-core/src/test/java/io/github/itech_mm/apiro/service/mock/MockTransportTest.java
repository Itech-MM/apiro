package io.github.itech_mm.apiro.service.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import java.util.List;
import org.junit.jupiter.api.Test;

class MockTransportTest {

    @Test
    void resettingAStepSenderRestartsResponseCycling() {
        MockRule rule = new MockRule("r", "r", true, 0, MockRule.Source.MANUAL, null, MockMatch.of(null, "/a"),
                List.of(MockResponse.of(200, "one"), MockResponse.of(200, "two")), null, false);
        Project project = Project.create("p").withMocks(List.of(rule))
                .withEnvironments(List.of(new Environment("mock", "Mock", List.of(), true)));
        StepSender sender = MockTransport.steps(project, "mock", null, true, true);
        assertEquals("one", body(sender));
        assertEquals("two", body(sender));
        sender.reset();
        assertEquals("one", body(sender));
    }

    private static String body(StepSender sender) {
        SendOutcome outcome = sender.send(new PreparedRequest(HttpMethod.GET, "/a", List.of(), RequestBody.none(),
                null, List.of()), new CancelToken());
        return ((SendOutcome.Done) outcome).result().response().body();
    }

    @Test
    void onlyAMockEnvironmentIsMocked() {
        MockRule rule = MockRule.of("r", MockMatch.of(null, "/a"), MockResponse.of(200, "${who}"));
        Project project = Project.create("p").withMocks(List.of(rule)).withEnvironments(List.of(
                new Environment("real", "Real", List.of()),
                new Environment("mock", "Mock", List.of(Variable.of("baseUrl", "http://mock/v1"),
                        Variable.of("who", "tom")), true)));
        RequestTransport real = (request, token, ssl, cookies) -> {
            throw new AssertionError("network");
        };
        assertSame(real, MockTransport.select(project, "real", real, null));
        assertSame(real, MockTransport.select(project, "", real, null));
        RequestTransport mock = MockTransport.select(project, "mock", real, null);
        assertTrue(mock instanceof MockTransport);
        SendOutcome outcome = mock.send(new PreparedRequest(HttpMethod.GET, "http://mock/v1/a", List.of(),
                RequestBody.none(), null, List.of()), new CancelToken(), true, true);
        assertEquals("tom", ((SendOutcome.Done) outcome).result().response().body());
    }
}
