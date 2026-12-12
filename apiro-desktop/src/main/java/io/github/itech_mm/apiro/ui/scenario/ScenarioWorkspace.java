package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.scenario.RunStore;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.session.ProjectSession;
import java.util.List;

@Service
public class ScenarioWorkspace {

    @Use
    private ProjectSession session;

    @Use
    private RequestExecutor executor;

    @Use
    private RequestHistory history;

    @Use
    private AppSettings appSettings;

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
        public StepSender sender(Project project, String environmentId) {
            if (delegate != null) {
                return delegate.sender(project, environmentId);
            }
            return MockTransport.steps(project, environmentId, executor,
                    appSettings == null || appSettings.isSslVerification(),
                    appSettings == null || appSettings.isCookiesEnabled());
        }

        @Override
        public RequestSettings defaultSettings() {
            if (delegate != null) {
                return delegate.defaultSettings();
            }
            return appSettings == null ? RequestSettings.defaults().withDefaults()
                    : appSettings.defaultRequestSettings();
        }

        @Override
        public void save(ScenarioItem scenario) {
            if (delegate != null) {
                delegate.save(scenario);
            }
        }

        @Override
        public AuthEditorView authEditor() {
            return delegate == null ? null : delegate.authEditor();
        }

        @Override
        public AppSettings appSettings() {
            return appSettings;
        }

        @Override
        public RunStore runStore() {
            RunStore store = delegate == null ? RunStore.NONE : delegate.runStore();
            return store == RunStore.NONE ? store : observed(store);
        }
    };

    private RunStore observed(RunStore store) {
        return new RunStore() {
            @Override
            public List<RunRecord> load(String scenarioId) {
                return store.load(scenarioId);
            }

            @Override
            public List<RunRecord> add(String scenarioId, RunRecord record) {
                List<RunRecord> next = store.add(scenarioId, record);
                history.touch();
                return next;
            }

            @Override
            public void clear(String scenarioId) {
                store.clear(scenarioId);
                history.touch();
            }
        };
    }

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
