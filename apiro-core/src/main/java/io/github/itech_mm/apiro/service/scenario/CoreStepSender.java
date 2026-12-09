package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.mock.MockTransport;

public final class CoreStepSender {
    private CoreStepSender() {
    }

    public static StepSender forProject(Project project, String environmentId, RequestTransport transport) {
        return forProject(project, environmentId, transport, true, true);
    }

    public static StepSender forProject(Project project, String environmentId, RequestTransport transport,
                                        boolean sslVerification, boolean cookiesEnabled) {
        return MockTransport.steps(project, environmentId, transport, sslVerification, cookiesEnabled);
    }
}
