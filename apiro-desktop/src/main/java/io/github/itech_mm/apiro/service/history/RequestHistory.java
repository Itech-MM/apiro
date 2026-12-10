package io.github.itech_mm.apiro.service.history;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.PreDestroy;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.session.OpenProject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;

@Service
public class RequestHistory {

    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "apiro-history");
        thread.setDaemon(true);
        return thread;
    });

    @Use
    private AppSettings appSettings;

    private final ReadOnlyIntegerWrapper version = new ReadOnlyIntegerWrapper();

    public ReadOnlyIntegerProperty versionProperty() {
        return version.getReadOnlyProperty();
    }

    public List<RequestHistoryEntry> entries(OpenProject project) {
        return RequestHistoryStore.load(project.file(), project.id());
    }

    public Map<String, HistoryPayload> payloads(OpenProject project) {
        if (project == null) {
            return Map.of();
        }
        return RequestHistoryPayloadStore.load(project.file(), project.id());
    }

    public List<HistoryItem> items(OpenProject project) {
        if (project == null) {
            return List.of();
        }
        return items(project.file(), project.id(), project.project());
    }

    public List<HistoryItem> items(Path file, String projectId, Project project) {
        if (file == null || projectId == null || project == null) {
            return List.of();
        }
        List<HistoryItem> requests = RequestHistoryStore.load(file, projectId).stream()
                .map(HistoryItems::ofRequest).toList();
        List<HistoryItem> runs = new ArrayList<>();
        for (String scenarioId : RunRecords.scenarioIds(project)) {
            for (RunRecord run : RunHistoryStore.load(file, projectId, scenarioId)) {
                runs.add(HistoryItems.ofRun(scenarioId, run));
            }
        }
        return HistoryItems.merge(requests, runs);
    }

    public void touch() {
        Platform.runLater(this::changed);
    }

    public void record(OpenProject project, RequestItem sent, String environmentName, long sentAtMillis,
                       long elapsedMillis, SendOutcome outcome) {
        record(project, sent, null, environmentName, sentAtMillis, elapsedMillis, outcome);
    }

    public void record(OpenProject project, RequestItem sent, PreparedRequest prepared, String environmentName,
                       long sentAtMillis, long elapsedMillis, SendOutcome outcome) {
        String envId = project.environmentIdProperty().get();
        boolean mockedEnv = project.project().findEnvironment(envId).map(Environment::mock).orElse(false);
        RequestHistories.of(sent, environmentName, sentAtMillis, elapsedMillis, outcome, mockedEnv)
                .ifPresent(entry -> {
                    HistoryPayload payload = RequestHistories.payloadOf(entry, sent, prepared, outcome).orElse(null);
                    append(project.file(), project.id(), entry, payload);
                });
    }

    public void clear(OpenProject project) {
        Path file = project.file();
        String projectId = project.id();
        writer.execute(() -> {
            try {
                RequestHistoryStore.delete(file, projectId);
                RequestHistoryPayloadStore.delete(file, projectId);
            } catch (IOException error) {
                clearRuns(file, projectId);
                return;
            }
            clearRuns(file, projectId);
        });
    }

    private void clearRuns(Path file, String projectId) {
        try {
            RunHistoryStore.deleteAll(file, projectId);
        } catch (IOException error) {
            touch();
            return;
        }
        touch();
    }

    @PreDestroy
    public void shutdown() {
        writer.shutdown();
        try {
            writer.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void append(Path file, String projectId, RequestHistoryEntry entry, HistoryPayload payload) {
        int limit = appSettings == null ? RequestHistories.LIMIT : Math.max(1, appSettings.historyLimit());
        writer.execute(() -> {
            List<RequestHistoryEntry> next = RequestHistories.add(RequestHistoryStore.load(file, projectId), entry,
                    limit);
            try {
                RequestHistoryStore.save(file, projectId, next);
                if (payload != null) {
                    Set<String> keep = new LinkedHashSet<>();
                    for (RequestHistoryEntry kept : next) {
                        keep.add(kept.id());
                    }
                    RequestHistoryPayloadStore.upsertAndPrune(file, projectId, payload, keep);
                }
            } catch (IOException error) {
                return;
            }
            Platform.runLater(this::changed);
        });
    }

    private void changed() {
        version.set(version.get() + 1);
    }
}
