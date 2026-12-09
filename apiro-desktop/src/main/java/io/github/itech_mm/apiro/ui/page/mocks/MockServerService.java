package io.github.itech_mm.apiro.ui.page.mocks;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.core.annotations.methods.PreDestroy;
import io.github.itech_framework.core.utils.DataStorageUtil;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.mock.MockHttpServer;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import java.io.IOException;
import java.util.List;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

@Service
public class MockServerService {
    private static final String PORT_KEY = "apiro.mockServer.port";
    private static final String CORS_KEY = "apiro.mockServer.cors";
    private static final int MAX_VISIBLE_LOGS = 200;

    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyStringWrapper baseUrl = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper projectName = new ReadOnlyStringWrapper("");
    private final ReadOnlyLongWrapper hitCount = new ReadOnlyLongWrapper(0L);
    private final ObservableList<MockServerLog> recentLogs = FXCollections.observableArrayList();

    private int preferredPort = MockHttpServer.DEFAULT_PORT;
    private boolean preferredCors;
    private String runningProjectId = "";
    private MockHttpServer server;

    @OnInit
    private void init() {
        preferredPort = loadPort();
        preferredCors = loadCors();
    }

    public int preferredPort() {
        return preferredPort;
    }

    public boolean preferredCors() {
        return preferredCors;
    }

    public ReadOnlyBooleanProperty runningProperty() {
        return running.getReadOnlyProperty();
    }

    public boolean isRunning() {
        return running.get();
    }

    public ReadOnlyStringProperty baseUrlProperty() {
        return baseUrl.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty projectNameProperty() {
        return projectName.getReadOnlyProperty();
    }

    public ReadOnlyLongProperty hitCountProperty() {
        return hitCount.getReadOnlyProperty();
    }

    public ObservableList<MockServerLog> recentLogs() {
        return FXCollections.unmodifiableObservableList(recentLogs);
    }

    public String runningProjectId() {
        return runningProjectId;
    }

    public int start(Project project, String environmentId, List<MockRule> rules, int port, boolean cors)
            throws IOException {
        stop();
        preferredPort = port;
        preferredCors = cors;
        savePreference(PORT_KEY, String.valueOf(port));
        savePreference(CORS_KEY, String.valueOf(cors));

        Project effective = (project == null || rules == null) ? project : project.withMocks(rules);
        MockHttpServer created = new MockHttpServer(MockHttpServer.DEFAULT_HOST, port, cors);
        created.update(effective, environmentId == null ? "" : environmentId);
        created.addListener(entry -> runOnUi(() -> recordHit(entry)));
        int bound = created.start();

        synchronized (this) {
            this.server = created;
            this.runningProjectId = effective == null ? "" : effective.id();
        }
        String url = created.baseUrl();
        String name = effective == null ? "" : effective.name();
        runOnUi(() -> {
            recentLogs.clear();
            hitCount.set(0L);
            projectName.set(name);
            baseUrl.set(url);
            running.set(true);
        });
        return bound;
    }

    public void updateIfRunning(Project project, String environmentId) {
        MockHttpServer current;
        String activeId;
        synchronized (this) {
            current = this.server;
            activeId = this.runningProjectId;
        }
        if (current == null || !current.isRunning() || project == null || !project.id().equals(activeId)) {
            return;
        }
        current.update(project, environmentId == null ? "" : environmentId);
        String nextName = project.name();
        runOnUi(() -> projectName.set(nextName));
    }

    public void clearLogs() {
        MockHttpServer current;
        synchronized (this) {
            current = this.server;
        }
        if (current != null) {
            current.clearLogs();
        }
        runOnUi(() -> {
            recentLogs.clear();
            hitCount.set(0L);
        });
    }

    public void stop() {
        MockHttpServer existing;
        synchronized (this) {
            existing = this.server;
            this.server = null;
            this.runningProjectId = "";
        }
        if (existing != null) {
            existing.stop();
        }
        runOnUi(() -> {
            running.set(false);
            baseUrl.set("");
            projectName.set("");
        });
    }

    @PreDestroy
    public void shutdown() {
        stop();
    }

    private void recordHit(MockServerLog entry) {
        hitCount.set(hitCount.get() + 1L);
        recentLogs.add(0, entry);
        while (recentLogs.size() > MAX_VISIBLE_LOGS) {
            recentLogs.remove(recentLogs.size() - 1);
        }
    }

    private static void runOnUi(Runnable task) {
        try {
            if (Platform.isFxApplicationThread()) {
                task.run();
            } else {
                Platform.runLater(task);
            }
        } catch (IllegalStateException error) {
            task.run();
        }
    }

    private static int loadPort() {
        try {
            Object raw = DataStorageUtil.load(PORT_KEY);
            if (raw == null) {
                return MockHttpServer.DEFAULT_PORT;
            }
            int parsed = Integer.parseInt(String.valueOf(raw).replace("\"", "").trim());
            return parsed >= 1 && parsed <= 65535 ? parsed : MockHttpServer.DEFAULT_PORT;
        } catch (RuntimeException error) {
            return MockHttpServer.DEFAULT_PORT;
        }
    }

    private static boolean loadCors() {
        try {
            Object raw = DataStorageUtil.load(CORS_KEY);
            if (raw == null) {
                return false;
            }
            return Boolean.parseBoolean(String.valueOf(raw).replace("\"", "").trim());
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static void savePreference(String key, String value) {
        try {
            DataStorageUtil.save(key, value);
        } catch (RuntimeException ignored) {
        }
    }
}
