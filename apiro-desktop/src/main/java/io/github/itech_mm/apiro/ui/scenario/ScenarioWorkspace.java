package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.scenario.RunStore;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.session.ProjectSession;

@Service
public class ScenarioWorkspace {

    @Use
    private ProjectSession session;

    @Use
    private RequestExecutor executor;

    private ScenarioPane pane;

    private ScenarioPane.Host delegate;

    private final ScenarioPane.Host host = new ScenarioPane.Host() {
        @Override
        public Project project() {
            return delegate == null ? session.project() : delegate.project();
        }

        @Override
        public String environmentId() {
            return delegate == null ? "" : delegate.environmentId();
        }

        @Override
        public StepSender sender() {
            return delegate == null ? executor::send : delegate.sender();
        }

        @Override
        public void save(ScenarioItem scenario) {
            if (delegate != null) {
                delegate.save(scenario);
            }
        }

        @Override
        public RunStore runStore() {
            return delegate == null ? RunStore.NONE : delegate.runStore();
        }
    };

    public ScenarioPane pane() {
        if (pane == null) {
            pane = new ScenarioPane(host);
        }
        return pane;
    }

    public void attach(ScenarioPane.Host next) {
        delegate = next;
    }

    public void detach(ScenarioPane.Host current) {
        if (delegate == current) {
            delegate = null;
        }
    }
}
