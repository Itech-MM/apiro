package io.github.itech_mm.apiro.service.mock;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.variables.VariableResolver;

public final class MockTransport implements RequestTransport {

    private final MockEngine engine;

    public MockTransport(Project project, String environmentId, MockState state) {
        VariableResolver resolver = VariableResolver.forItem(project, environmentId, "");
        String baseUrl = resolver.value("baseUrl").map(resolver::resolve).orElse("");
        this.engine = new MockEngine(project.mocks(), baseUrl, resolver::resolve, state);
    }

    public static boolean isMock(Project project, String environmentId) {
        return project != null && environmentId != null
                && project.findEnvironment(environmentId).map(Environment::mock).orElse(false);
    }

    public static RequestTransport select(Project project, String environmentId, RequestTransport real,
                                          MockState state) {
        return isMock(project, environmentId) ? new MockTransport(project, environmentId, state) : real;
    }

    public static StepSender steps(Project project, String environmentId, RequestTransport real,
                                   boolean sslVerification, boolean cookiesEnabled) {
        MockState state = new MockState();
        RequestTransport transport = select(project, environmentId, real, state);
        return new StepSender() {
            @Override
            public SendOutcome send(PreparedRequest request, CancelToken token) {
                return transport.send(request, token, sslVerification, cookiesEnabled);
            }

            @Override
            public void reset() {
                state.reset();
            }
        };
    }

    @Override
    public SendOutcome send(PreparedRequest request, CancelToken token, boolean sslVerification,
                            boolean cookiesEnabled) {
        return engine.respond(request, token);
    }
}
