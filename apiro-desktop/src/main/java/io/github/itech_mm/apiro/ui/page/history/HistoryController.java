package io.github.itech_mm.apiro.ui.page.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_framework.java_fx.utils.concurrent.BackgroundTaskService;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.history.HistoryItems;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.BusyOverlay;
import io.github.itech_mm.apiro.ui.component.CurlCopyHelper;
import io.github.itech_mm.apiro.ui.component.HistoryRowView;
import javafx.animation.PauseTransition;
import javafx.event.EventTarget;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;

@FxController
public class HistoryController implements Routable {

    @FXML
    private StackPane root;

    @FXML
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private ComboBox<OpenProject> projectCombo;

    @FXML
    private TextField filterField;

    @FXML
    private Button clearSelectionButton;

    @FXML
    private Button createScenarioButton;

    @FXML
    private Button clearButton;

    @FXML
    private ListView<HistoryItem> list;

    @Use
    private ProjectSession session;

    @Use
    private RequestHistory history;

    @Use
    private Navigation navigation;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<HistoryRowView> rows;

    private final Subscriptions subscriptions = new Subscriptions();

    private final Label placeholder = new Label();

    private final PauseTransition reloadTimer = new PauseTransition(Duration.millis(250));

    private final BusyOverlay busy = new BusyOverlay();

    private final Set<String> selectedEntryIds = new LinkedHashSet<>();

    private OpenProject target;

    private List<HistoryItem> all = List.of();

    private boolean syncingProjects;

    private boolean navigated;

    private boolean disposed;

    private long loadToken;

    @OnInit
    private void init() {
        root.getChildren().add(busy);
        content.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());
        placeholder.getStyleClass().add("settings-page-hint");
        list.setPlaceholder(placeholder);
        list.setCellFactory(view -> new HistoryCell());
        list.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                open(list.getSelectionModel().getSelectedItem());
            }
        });
        projectCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(OpenProject project) {
                return project == null ? "" : displayName(project);
            }

            @Override
            public OpenProject fromString(String text) {
                return null;
            }
        });
        reloadTimer.setOnFinished(event -> reload(false));
        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(filterField.textProperty(), (obs, oldValue, newValue) -> applyFilter());
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(history.versionProperty(), (obs, oldValue, newValue) -> reloadTimer.playFromStart());
        clearButton.setDisable(true);
        updateSelectionUi();
        prepareTarget(fallback());
        if (target != null) {
            busy.show("Loading history...");
        }
    }

    @Override
    public void onNavigate(Object arguments) {
        if (disposed || navigated) {
            return;
        }
        navigated = true;
        if (target != null) {
            reload(true);
        } else {
            busy.hide();
        }
    }

    @Override
    public void dispose() {
        disposed = true;
        loadToken++;
        subscriptions.close();
        reloadTimer.stop();
        rows.releaseAll();
    }

    @FXML
    private void onOpenProject() {
        commands.run(Command.OPEN_PROJECT);
    }

    @FXML
    private void onClearSelection() {
        selectedEntryIds.clear();
        updateSelectionUi();
        list.refresh();
    }

    @FXML
    private void onCreateScenario() {
        if (target == null || selectedEntryIds.isEmpty()) {
            return;
        }
        List<RequestHistoryEntry> entries = history.entries(target);
        Map<String, RequestHistoryEntry> byId = new LinkedHashMap<>();
        for (RequestHistoryEntry entry : entries) {
            byId.put(entry.id(), entry);
        }
        List<RequestHistoryEntry> selected = new ArrayList<>();
        for (String id : selectedEntryIds) {
            RequestHistoryEntry entry = byId.get(id);
            if (entry != null) {
                selected.add(entry);
            }
        }
        if (selected.isEmpty()) {
            status.show("Selected history entries are no longer available");
            onClearSelection();
            return;
        }
        selected.sort(Comparator.comparingLong(RequestHistoryEntry::sentAtMillis));
        Map<String, HistoryPayload> payloads = history.payloads(target);
        CreateScenarioFromHistoryDialog.open(owner(), target.project(), selected, payloads).ifPresent(result -> {
            ScenarioItem created = result.scenario();
            target.addItem("", created);
            onClearSelection();
            if (result.openAfterSave()) {
                session.selectRequest(target.id(), created.id());
                navigation.go(Pages.WORKSPACE);
            } else {
                status.show("Created scenario \"" + created.name() + "\"");
            }
        });
    }

    @FXML
    private void onClear() {
        OpenProject cleared = target;
        if (cleared == null || all.isEmpty()) {
            return;
        }
        AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Clear history")
                .message("Remove all " + all.size() + " entries (requests and scenario runs) from the history of this project?")
                .addOwner(owner()).addButton("Clear", () -> history.clear(cleared)).addButton("Cancel", null)
                .build().showAsync();
    }

    private void onProjectPicked(OpenProject picked) {
        if (!syncingProjects && picked != null && picked != target) {
            select(picked);
        }
    }

    private void onProjectsChanged() {
        if (target == null || !session.projects().contains(target)) {
            select(fallback());
        } else {
            syncCombo();
        }
    }

    private void syncCombo() {
        syncingProjects = true;
        try {
            if (!projectCombo.getItems().equals(session.projects())) {
                projectCombo.getItems().setAll(session.projects());
            }
            if (projectCombo.getValue() != target) {
                projectCombo.setValue(target);
            }
        } finally {
            syncingProjects = false;
        }
    }

    private OpenProject fallback() {
        OpenProject active = session.activeProperty().get();
        if (active != null && session.projects().contains(active)) {
            return active;
        }
        return session.projects().isEmpty() ? null : session.projects().get(0);
    }

    private void select(OpenProject next) {
        if (next == target && next != null) {
            return;
        }
        selectedEntryIds.clear();
        updateSelectionUi();
        prepareTarget(next);
        if (navigated) {
            reload(true);
        }
    }

    private void prepareTarget(OpenProject next) {
        target = next;
        boolean open = next != null;
        content.setVisible(open);
        content.setManaged(open);
        emptyState.setVisible(!open);
        emptyState.setManaged(!open);
        syncCombo();
    }

    private static String displayName(OpenProject project) {
        String name = project.project().name();
        return name.isBlank() ? project.file().getFileName().toString() : name;
    }

    private void reload(boolean showOverlay) {
        long token = ++loadToken;
        OpenProject currentTarget = target;
        if (currentTarget == null) {
            all = List.of();
            selectedEntryIds.clear();
            clearButton.setDisable(true);
            updateSelectionUi();
            applyFilter();
            busy.hide();
            return;
        }
        if (showOverlay) {
            clearButton.setDisable(true);
            list.getItems().clear();
            busy.show("Loading history...");
        }
        Path file = currentTarget.file();
        String projectId = currentTarget.id();
        Project projectSnapshot = currentTarget.project();
        BackgroundTaskService.getInstance().executeTask(
                () -> history.items(file, projectId, projectSnapshot),
                items -> {
                    if (disposed || token != loadToken || target != currentTarget) {
                        return;
                    }
                    all = items;
                    Set<String> validIds = new LinkedHashSet<>();
                    for (HistoryItem item : items) {
                        if (!item.scenario() && !item.entryId().isBlank()) {
                            validIds.add(item.entryId());
                        }
                    }
                    selectedEntryIds.retainAll(validIds);
                    clearButton.setDisable(all.isEmpty());
                    updateSelectionUi();
                    applyFilter();
                    busy.hide();
                },
                error -> {
                    if (disposed || token != loadToken || target != currentTarget) {
                        return;
                    }
                    all = List.of();
                    selectedEntryIds.clear();
                    clearButton.setDisable(true);
                    updateSelectionUi();
                    applyFilter();
                    busy.hide();
                });
    }

    private void applyFilter() {
        List<HistoryItem> shown = HistoryItems.matching(all, filterField.getText());
        list.getItems().setAll(shown);
        placeholder.setText(all.isEmpty() ? "No requests or scenario runs yet." : "No matching entries.");
    }

    private void toggleSelection(HistoryItem item, boolean selected) {
        if (item == null || item.scenario() || item.entryId().isBlank()) {
            return;
        }
        if (selected) {
            selectedEntryIds.add(item.entryId());
        } else {
            selectedEntryIds.remove(item.entryId());
        }
        updateSelectionUi();
    }

    private void updateSelectionUi() {
        int count = selectedEntryIds.size();
        if (createScenarioButton != null) {
            createScenarioButton.setDisable(count == 0 || target == null);
            createScenarioButton.setText(count > 0 ? "Create Scenario (" + count + ")" : "Create Scenario");
        }
        if (clearSelectionButton != null) {
            boolean any = count > 0;
            clearSelectionButton.setVisible(any);
            clearSelectionButton.setManaged(any);
        }
    }

    private void open(HistoryItem item) {
        if (item == null || target == null) {
            return;
        }
        Optional<ProjectItem> found = target.project().findItem(item.targetId());
        boolean exists = item.scenario() ? found.filter(ScenarioItem.class::isInstance).isPresent()
                : found.filter(RequestItem.class::isInstance).isPresent();
        if (!exists) {
            status.show(item.scenario() ? "That scenario no longer exists" : "That request no longer exists");
            return;
        }
        session.selectRequest(target.id(), item.targetId());
        navigation.go(Pages.WORKSPACE);
    }

    private Stage owner() {
        return content.getScene() != null && content.getScene().getWindow() instanceof Stage stage ? stage : null;
    }

    private void copyAsCurl(HistoryItem item) {
        if (item == null || item.scenario() || target == null) {
            return;
        }
        Project project = target.project();
        String envId = target.environmentIdProperty().get();
        if (item.environmentName() != null && !item.environmentName().isBlank()) {
            envId = project.environments().stream()
                    .filter(env -> item.environmentName().equals(env.name()))
                    .map(Environment::id)
                    .findFirst()
                    .orElse(envId);
        }
        Optional<RequestItem> live = project.findItem(item.targetId())
                .filter(RequestItem.class::isInstance)
                .map(RequestItem.class::cast);
        try {
            if (live.isPresent()) {
                CurlCopyHelper.copyToClipboard(project, envId, target.capturedLayer(envId), live.get().id(), null);
            } else {
                HttpMethod method;
                try {
                    method = HttpMethod.valueOf(item.method().toUpperCase());
                } catch (RuntimeException ignored) {
                    method = HttpMethod.GET;
                }
                CurlCopyHelper.copyRawToClipboard(RequestItem.of(item.name(), method, item.detail()));
            }
            status.show("Copied cURL (secrets masked)");
        } catch (RuntimeException error) {
            status.show("Could not build cURL: " + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private static boolean isInside(EventTarget eventTarget, Node ancestor) {
        if (!(eventTarget instanceof Node node) || ancestor == null) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    private final class HistoryCell extends ListCell<HistoryItem> {

        private final HistoryRowView row = rows.create();
        private final ContextMenu cellMenu = new ContextMenu();
        private final MenuItem copyCurlItem = new MenuItem("Copy as cURL");

        private HistoryCell() {
            copyCurlItem.setOnAction(event -> copyAsCurl(getItem()));
            cellMenu.getItems().add(copyCurlItem);
            setOnMouseClicked(event -> {
                if (!isEmpty() && event.getButton() == MouseButton.PRIMARY
                        && !isInside(event.getTarget(), row.selectionControl())) {
                    open(getItem());
                }
            });
        }

        @Override
        protected void updateItem(HistoryItem item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setContextMenu(null);
                return;
            }
            row.setItem(item);
            row.setSelection(item, selectedEntryIds.contains(item.entryId()),
                    checked -> toggleSelection(item, checked));
            setGraphic(row.getRoot());
            setContextMenu(item.scenario() ? null : cellMenu);
        }
    }
}
