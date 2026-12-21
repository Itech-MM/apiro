package io.github.itech_mm.apiro.ui.page.mocks;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.manifest.ManifestMockGenerator;
import io.github.itech_mm.apiro.service.mock.MockHttpServer;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.BusyOverlay;
import io.github.itech_mm.apiro.ui.component.MockRuleEditorView;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.LogFilter;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.LogSummary;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;

@FxController
public class MocksController implements Routable {

    @FXML
    private StackPane root;

    @FXML
    private StackPane workspaceHost;

    @FXML
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private ComboBox<OpenProject> projectCombo;

    @FXML
    private Button profileButton;

    @FXML
    private Button testMatchButton;

    @FXML
    private Button revertButton;

    @FXML
    private Button saveButton;

    @FXML
    private HBox envBanner;

    @FXML
    private Label envBannerLabel;

    @FXML
    private Button envActionButton;

    @FXML
    private HBox serverBar;
    @FXML
    private TextField serverPortField;
    @FXML
    private CheckBox serverCorsCheck;
    @FXML
    private Button serverToggleButton;
    @FXML
    private Hyperlink serverUrlLink;
    @FXML
    private Label serverProjectLabel;
    @FXML
    private Button serverHitsButton;
    @FXML
    private StackPane editorHost;

    @Use
    private ProjectSession session;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @Use
    private MocksDraft pending;
    @Use
    private MockServerService serverService;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<MockRuleEditorView> editors;

    private final Subscriptions subscriptions = new Subscriptions();
    private final Subscriptions targetSubscriptions = new Subscriptions();
    private final BusyOverlay busy = new BusyOverlay();
    private final PauseTransition loadTimer = new PauseTransition(Duration.millis(25));

    private OpenProject target;
    private MockRuleEditorView editor;
    private List<MockRule> baseline = List.of();
    private String loadedProjectId = "";
    private String deferredRuleId = "";
    private boolean syncingProjects;
    private boolean navigated;
    private boolean disposed;
    private SplitPane logSplit;
    private VBox serverLogPanel;
    private Label serverLogCountLabel;
    private Label serverLogStatusLabel;
    private Button serverClearLogsButton;
    private ListView<MockServerLog> serverLogList;
    private final ObservableList<MockServerLog> filteredServerLogs = FXCollections.observableArrayList();
    private final ToggleGroup logFilterGroup = new ToggleGroup();
    private ToggleButton unmatchedLogChip;
    private TextField serverLogSearchField;
    private boolean logsVisible;
    private double logPanelWidth = MockServerService.DEFAULT_LOG_PANEL_WIDTH;
    private boolean placingLogDivider;
    private static final DateTimeFormatter HIT_TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    @OnInit
    private void init() {
        root.getChildren().add(busy);
        root.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());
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
        loadTimer.setOnFinished(event -> finishLoad());
        saveButton.setDisable(true);
        revertButton.setDisable(true);
        testMatchButton.setDisable(true);
        profileButton.setDisable(true);
        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(pending.targetVersionProperty(), (obs, oldValue, newValue) -> applyRequestedTarget());
        setupServerBar();
        prepareTarget(fallback());
        if (target != null) {
            busy.show("Loading mocks...");
        }
    }

    @Override
    public void onNavigate(Object arguments) {
        if (disposed || navigated) {
            return;
        }
        navigated = true;
        consumeRequestedTarget();
        attachTargetSubscriptions(target);
        if (target != null) {
            scheduleLoad();
        } else {
            busy.hide();
        }
    }

    private void consumeRequestedTarget() {
        pending.takeTarget().ifPresent(requested -> {
            for (OpenProject open : session.projects()) {
                if (open.id().equals(requested.projectId())) {
                    prepareTarget(open);
                    deferredRuleId = requested.ruleId();
                    return;
                }
            }
        });
    }

    private void applyRequestedTarget() {
        if (!navigated) {
            return;
        }
        pending.takeTarget().ifPresent(requested -> {
            for (OpenProject open : session.projects()) {
                if (open.id().equals(requested.projectId())) {
                    if (open == target && editor != null && loadedProjectId.equals(open.project().id())) {
                        if (!requested.ruleId().isBlank()) {
                            editor.selectRule(requested.ruleId());
                        }
                    } else {
                        deferredRuleId = requested.ruleId();
                        select(open);
                    }
                    return;
                }
            }
        });
    }

    @Override
    public void dispose() {
        disposed = true;
        loadTimer.stop();
        if (logSplit != null) {
            serverService.setLogPanelWidth(logPanelWidth);
            logSplit.getItems().clear();
            logSplit = null;
        }
        subscriptions.close();
        targetSubscriptions.close();
        keepPending();
        if (editor != null) {
            editor.dispose();
            editors.release(editor);
            editor = null;
        }
    }

    @FXML
    private void onSave() {
        if (editor == null || target == null) {
            return;
        }
        List<MockRule> next = editor.getRules();
        Optional<String> secretWarning = findSecretWarning(next);
        Optional<String> bodyWarning = findBodySyntaxWarning(next);
        Runnable commit = () -> commitSave(next);
        if (secretWarning.isPresent() || bodyWarning.isPresent()) {
            String title = secretWarning.isPresent() && bodyWarning.isPresent()
                    ? "Warnings in mock body"
                    : secretWarning.isPresent() ? "Possible secret in mock body" : "Invalid mock response body";
            StringBuilder message = new StringBuilder();
            secretWarning.ifPresent(message::append);
            bodyWarning.ifPresent(warning -> {
                if (!message.isEmpty()) {
                    message.append("\n\n");
                }
                message.append(warning);
            });
            AlertDialog.builder().level(AlertDialog.Level.WARNING).title(title)
                    .message(message.toString()).addOwner(owner()).addButton("Save anyway", commit)
                    .addButton("Cancel", null).build().showAsync();
        } else {
            commit.run();
        }
    }

    private void commitSave(List<MockRule> next) {
        if (target == null) {
            return;
        }
        baseline = List.copyOf(next);
        pending.clear(loadedProjectId);
        target.updateProject(project -> project.withMocks(next));
        baseline = target.project().mocks();
        try {
            target.save();
            status.show("Mock rules saved");
        } catch (IOException error) {
            String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            status.show("Mock rules applied, file not saved: " + detail);
        }
        serverService.updateIfRunning(target.project(), target.environmentIdProperty().get());
        refreshActions();
    }

    @FXML
    private void onRevert() {
        pending.clear(loadedProjectId);
        load();
    }

    @FXML
    private void onMockProfile() {
        if (target == null) {
            return;
        }
        Optional<MockProfileDialog.Result> updated = MockProfileDialog.show(owner(), target.project().mockProfile());
        if (updated.isEmpty()) {
            return;
        }
        MockProfileDialog.Result choice = updated.get();
        boolean editorWasClean = editor == null || MockRules.sameRules(editor.getRules(), baseline);
        target.updateProject(project -> {
            Project next = project.withMockProfile(choice.profile());
            if (choice.applyToUnedited()) {
                List<MockRule> updatedRules = ManifestMockGenerator.applyProfileToRules(project.mocks(),
                        choice.profile());
                next = next.withMocks(updatedRules);
            }
            return next;
        });
        if (choice.applyToUnedited() && editor != null) {
            List<MockRule> currentEditorRules = editor.getRules();
            List<MockRule> updatedEditorRules = ManifestMockGenerator.applyProfileToRules(currentEditorRules,
                    choice.profile());
            if (!MockRules.sameRules(currentEditorRules, updatedEditorRules)) {
                editor.setRules(updatedEditorRules);
            }
            if (editorWasClean) {
                baseline = target.project().mocks();
            }
        }
        try {
            target.save();
            status.show(choice.applyToUnedited()
                    ? "Mock profile saved and applied to unedited generated rules"
                    : "Mock profile saved");
        } catch (IOException error) {
            String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            status.show("Mock profile updated, file not saved: " + detail);
        }
        serverService.updateIfRunning(target.project(), target.environmentIdProperty().get());
        refreshActions();
    }

    @FXML
    private void onTestMatch() {
        if (editor == null || target == null) {
            return;
        }
        List<MockRule> rules = editor.getRules();
        String selectedId = editor.selectedId();
        MockRule seed = rules.stream().filter(rule -> rule.id().equals(selectedId)).findFirst().orElse(null);
        VariableResolver resolver = VariableResolver.forItem(
                target.project(), target.environmentIdProperty().get(), null);
        MockMatchTesterDialog.show(owner(), rules, seed, resolver, matchedId -> {
            editor.clearFilter();
            editor.selectRule(matchedId);
        });
    }

    @FXML
    private void onEnvAction() {
        if (target == null) {
            return;
        }
        Project project = target.project();
        Optional<Environment> existing = project.environments().stream().filter(Environment::mock).findFirst();
        if (existing.isPresent()) {
            target.selectEnvironment(existing.get().id());
            status.show("Switched to mock environment: " + existing.get().name());
            return;
        }
        List<Variable> variables = copyMockVariables(project, target.environmentIdProperty().get());
        Environment created = Environment.mock("Mock", variables);
        target.updateProject(current -> {
            List<Environment> next = new ArrayList<>(current.environments());
            next.add(created);
            return current.withEnvironments(next);
        });
        target.selectEnvironment(created.id());
        try {
            target.save();
            status.show("Created and activated Mock environment (" + variables.size() + " variables copied)");
        } catch (IOException error) {
            status.show("Created and activated Mock environment (save failed)");
        }
        refreshEnvBanner();
        refreshServerBar();
    }

    private static List<Variable> copyMockVariables(Project project, String activeId) {
        Environment source = project.findEnvironment(activeId)
                .filter(env -> !env.mock())
                .orElseGet(() -> project.environments().stream()
                        .filter(env -> !env.mock())
                        .findFirst()
                        .orElse(null));
        List<Variable> copied = new ArrayList<>();
        if (source != null) {
            for (Variable variable : source.variables()) {
                if (variable.key().isBlank()) {
                    continue;
                }
                if (variable.secret()) {
                    copied.add(new Variable(variable.key(), "mock-" + variable.key(), variable.enabled(), false));
                } else {
                    copied.add(new Variable(variable.key(), variable.value(), variable.enabled(), false));
                }
            }
        }
        boolean hasBaseUrl = copied.stream().anyMatch(v -> v.enabled() && "baseUrl".equals(v.key()))
                || project.variables().stream().anyMatch(v -> v.enabled() && "baseUrl".equals(v.key()));
        if (!hasBaseUrl) {
            copied.add(0, Variable.of("baseUrl", "http://mock.local"));
        }
        return copied;
    }

    @FXML
    private void onOpenProject() {
        commands.run(Command.OPEN_PROJECT);
    }

    private void onProjectPicked(OpenProject picked) {
        if (!syncingProjects && picked != null && picked != target) {
            select(picked);
        }
    }

    private void onProjectsChanged() {
        if (target != null && !session.projects().contains(target)) {
            pending.clear(loadedProjectId);
            loadedProjectId = "";
            if (navigated) {
                select(fallback());
            } else {
                prepareTarget(fallback());
            }
        } else if (target == null) {
            if (navigated) {
                select(fallback());
            } else {
                prepareTarget(fallback());
            }
        } else {
            syncCombo();
        }
    }

    private OpenProject fallback() {
        OpenProject active = session.activeProperty().get();
        if (active != null && session.projects().contains(active)) {
            return active;
        }
        return session.projects().isEmpty() ? null : session.projects().get(0);
    }

    private void prepareTarget(OpenProject next) {
        target = next;
        boolean open = target != null;
        content.setVisible(open);
        content.setManaged(open);
        emptyState.setVisible(!open);
        emptyState.setManaged(!open);
        if (profileButton != null) {
            profileButton.setDisable(!open);
        }
        syncCombo();
        refreshEnvBanner();
        refreshServerBar();
    }

    private void attachTargetSubscriptions(OpenProject next) {
        targetSubscriptions.close();
        if (next != null) {
            targetSubscriptions.on(next.projectProperty(), (obs, oldProject, newProject) -> onProjectUpdated(newProject));
            targetSubscriptions.on(next.environmentIdProperty(), (obs, oldId, newId) -> {
                refreshEnvBanner();
                serverService.updateIfRunning(next.project(), newId);
            });
        }
    }

    private void select(OpenProject next) {
        keepPending();
        prepareTarget(next);
        attachTargetSubscriptions(next);
        if (next == null) {
            loadTimer.stop();
            load();
            busy.hide();
        } else if (navigated) {
            scheduleLoad();
        }
    }

    private void scheduleLoad() {
        busy.show("Loading mocks...");
        loadTimer.playFromStart();
    }

    private void finishLoad() {
        if (disposed) {
            return;
        }
        load();
        if (!deferredRuleId.isBlank() && editor != null) {
            editor.selectRule(deferredRuleId);
            deferredRuleId = "";
        }
        busy.hide();
    }

    private void onProjectUpdated(Project newProject) {
        if (editor != null && newProject != null && newProject.id().equals(loadedProjectId)) {
            List<MockRule> latest = newProject.mocks();
            if (!MockRules.sameRules(latest, baseline)) {
                List<MockRule> current = editor.getRules();
                boolean dirty = !MockRules.sameRules(current, baseline);
                List<MockRule> next = dirty ? MocksDraft.merge(baseline, current, latest) : latest;
                baseline = latest;
                editor.setRules(next);
            }
        }
        serverService.updateIfRunning(newProject, target == null ? "" : target.environmentIdProperty().get());
        refreshActions();
        refreshEnvBanner();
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

    private static String displayName(OpenProject project) {
        String name = project.project().name();
        return name.isBlank() ? project.file().getFileName().toString() : name;
    }

    private void load() {
        Project project = target == null ? null : target.project();
        boolean open = project != null;
        workspaceHost.setVisible(open);
        workspaceHost.setManaged(open);
        emptyState.setVisible(!open);
        emptyState.setManaged(!open);
        loadedProjectId = open ? project.id() : "";
        if (!open) {
            baseline = List.of();
            return;
        }
        if (editor == null) {
            editor = editors.create();
            editorHost.getChildren().setAll(editor.getRoot());
            editor.setOnChange(this::refreshActions);
        }
        List<MockRule> projectRules = project.mocks();
        Optional<List<MockRule>> restored = pending.take(loadedProjectId, projectRules);
        baseline = projectRules;
        editor.setRules(restored.orElse(projectRules));
        refreshActions();
        refreshEnvBanner();
    }

    private void refreshActions() {
        if (profileButton != null) {
            profileButton.setDisable(target == null);
        }
        if (editor == null || target == null) {
            if (testMatchButton != null) {
                testMatchButton.setDisable(true);
            }
            return;
        }
        List<MockRule> current = editor.getRules();
        boolean dirty = !MockRules.sameRules(current, baseline);
        saveButton.setDisable(!dirty);
        revertButton.setDisable(!dirty);
        testMatchButton.setDisable(current.isEmpty());
    }

    private void refreshEnvBanner() {
        if (target == null) {
            return;
        }
        Project project = target.project();
        String activeId = target.environmentIdProperty().get();
        Environment active = project.findEnvironment(activeId).orElse(null);
        envBanner.getStyleClass().remove("mock-banner-warning");
        if (active != null && active.mock()) {
            envBannerLabel.setText("Mock mode active (" + active.name()
                    + "): requests and scenarios use enabled mock rules by priority, never the real network.");
            envActionButton.setVisible(false);
            envActionButton.setManaged(false);
            return;
        }
        envBanner.getStyleClass().add("mock-banner-warning");
        Optional<Environment> existing = project.environments().stream().filter(Environment::mock).findFirst();
        if (existing.isPresent()) {
            envBannerLabel.setText("Active environment is not a mock environment. Switch to \""
                    + existing.get().name() + "\" to run requests against these rules.");
            envActionButton.setText("Use " + existing.get().name());
        } else {
            envBannerLabel.setText("No mock environment exists in this project yet.");
            envActionButton.setText("Create Mock env");
        }
        envActionButton.setVisible(true);
        envActionButton.setManaged(true);
    }

    private void keepPending() {
        if (editor == null || loadedProjectId.isEmpty()) {
            return;
        }
        List<MockRule> current = editor.getRules();
        if (MockRules.sameRules(current, baseline)) {
            pending.clear(loadedProjectId);
        } else {
            pending.keep(loadedProjectId, baseline, current);
        }
    }

    private static Optional<String> findSecretWarning(List<MockRule> rules) {
        for (MockRule rule : rules) {
            for (MockResponse response : rule.responses()) {
                Optional<String> warning = MockRules.looksLikeSecret(response.body());
                if (warning.isPresent()) {
                    String label = rule.name().isBlank() ? rule.match().path() : rule.name();
                    return Optional.of("Rule \"" + label + "\": " + warning.get());
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> findBodySyntaxWarning(List<MockRule> rules) {
        for (MockRule rule : rules) {
            for (MockResponse response : rule.responses()) {
                if (response.failure() != null) {
                    continue;
                }
                String lang = MockRuleEditorView.detectLanguage(response);
                if (!"json".equals(lang) && !"xml".equals(lang)) {
                    continue;
                }
                List<BodyValidator.Issue> issues = BodyValidator.validate(lang, response.body());
                if (!issues.isEmpty()) {
                    String label = rule.name().isBlank() ? rule.match().path() : rule.name();
                    return Optional.of("Rule \"" + label + "\": "
                            + BodyValidator.formatIssue(lang, response.body(), issues.get(0)));
                }
            }
        }
        return Optional.empty();
    }

    private void setupServerBar() {
        serverPortField.setText(String.valueOf(serverService.preferredPort()));
        serverCorsCheck.setSelected(serverService.preferredCors());
        serverUrlLink.setTooltip(new Tooltip("Click to copy local mock server URL"));
        buildLogPanel();
        logPanelWidth = serverService.logPanelWidth();
        logsVisible = serverService.isLogPanelOpen();
        subscriptions.on(serverLogPanel.layoutBoundsProperty(), (obs, oldVal, newVal) -> {
            if (logSplit != null && !placingLogDivider && newVal.getWidth() > 0) {
                logPanelWidth = newVal.getWidth();
            }
        });
        subscriptions.on(serverService.runningProperty(), (obs, oldVal, newVal) -> refreshServerBar());
        subscriptions.on(serverService.baseUrlProperty(), (obs, oldVal, newVal) -> refreshServerBar());
        subscriptions.on(serverService.hitCountProperty(), (obs, oldVal, newVal) -> refreshServerHits());
        subscriptions.on(serverService.projectNameProperty(), (obs, oldVal, newVal) -> refreshServerBar());
        subscriptions.on(serverService.recentLogs(), (ListChangeListener<MockServerLog>) change -> refreshFilteredLogs());
        syncLogPanel();
        refreshServerBar();
        refreshServerHits();
        refreshFilteredLogs();
    }

    private void buildLogPanel() {
        serverLogPanel = new VBox();
        serverLogPanel.getStyleClass().addAll("quick-panel", "mock-server-log-panel");
        serverLogPanel.setMinWidth(MockServerService.MIN_LOG_PANEL_WIDTH);
        serverLogPanel.setMaxWidth(MockServerService.MAX_LOG_PANEL_WIDTH);

        Label title = new Label("Server logs");
        title.getStyleClass().add("quick-panel-title");

        serverLogCountLabel = new Label("0 hits");
        serverLogCountLabel.getStyleClass().add("mock-rule-meta");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        serverClearLogsButton = new Button("Clear");
        serverClearLogsButton.getStyleClass().add("link-button");
        serverClearLogsButton.setMinWidth(Region.USE_PREF_SIZE);
        serverClearLogsButton.setOnAction(event -> onClearServerLogs());

        Button closeButton = new Button();
        closeButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        closeButton.setGraphic(closeIcon);
        closeButton.setTooltip(new Tooltip("Hide logs"));
        closeButton.setFocusTraversable(false);
        closeButton.setOnAction(event -> onToggleServerLogs());

        HBox header = new HBox(8, title, serverLogCountLabel, spacer, serverClearLogsButton, closeButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("quick-panel-header");

        serverLogStatusLabel = new Label("Server stopped");
        serverLogStatusLabel.getStyleClass().add("mock-rule-meta");
        serverLogStatusLabel.setMinWidth(0);
        serverLogStatusLabel.setMaxWidth(Double.MAX_VALUE);
        HBox statusRow = new HBox(serverLogStatusLabel);
        statusRow.setAlignment(Pos.CENTER_LEFT);
        statusRow.getStyleClass().add("mock-server-log-status");
        HBox.setHgrow(serverLogStatusLabel, Priority.ALWAYS);

        HBox chipRow = new HBox(4);
        chipRow.setAlignment(Pos.CENTER_LEFT);
        for (LogFilter filter : LogFilter.values()) {
            ToggleButton chip = new ToggleButton(filter.label());
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(logFilterGroup);
            chip.setUserData(filter);
            chip.setFocusTraversable(false);
            chip.setOnAction(event -> {
                chip.setSelected(true);
                refreshFilteredLogs();
            });
            if (filter == LogFilter.UNMATCHED) {
                unmatchedLogChip = chip;
            }
            chipRow.getChildren().add(chip);
        }
        if (!logFilterGroup.getToggles().isEmpty()) {
            logFilterGroup.selectToggle(logFilterGroup.getToggles().get(0));
        }

        serverLogSearchField = new TextField();
        serverLogSearchField.setPromptText("Filter path, method, rule...");
        serverLogSearchField.getStyleClass().add("kv-field");
        serverLogSearchField.textProperty().addListener((obs, oldVal, newVal) -> refreshFilteredLogs());

        VBox filterWrap = new VBox(6, chipRow, serverLogSearchField);
        filterWrap.getStyleClass().add("mock-log-filter-bar");

        serverLogList = new ListView<>();
        serverLogList.getStyleClass().addAll("mock-endpoint-list", "mock-server-log");
        VBox.setVgrow(serverLogList, Priority.ALWAYS);
        serverLogList.setItems(filteredServerLogs);
        Label placeholder = new Label("No HTTP requests received yet.");
        placeholder.getStyleClass().add("settings-page-hint");
        placeholder.setWrapText(true);
        serverLogList.setPlaceholder(placeholder);
        serverLogList.setCellFactory(view -> new MockLogCell());
        serverLogList.setOnMouseClicked(event -> {
            MockServerLog selected = serverLogList.getSelectionModel().getSelectedItem();
            if (selected != null && selected.matched() && !selected.ruleName().isBlank()) {
                jumpToRuleByName(selected.ruleName());
            }
        });

        serverLogPanel.getChildren().addAll(header, statusRow, filterWrap, serverLogList);
    }

    private void syncLogPanel() {
        if (logsVisible) {
            if (logSplit == null) {
                workspaceHost.getChildren().clear();
                placingLogDivider = true;
                logSplit = new SplitPane(content, serverLogPanel);
                logSplit.getStyleClass().add("main-split");
                SplitPane.setResizableWithParent(serverLogPanel, Boolean.FALSE);
                workspaceHost.getChildren().setAll(logSplit);
                Platform.runLater(this::placeLogDivider);
            }
            return;
        }
        if (logSplit != null) {
            serverService.setLogPanelWidth(logPanelWidth);
            logSplit.getItems().clear();
            logSplit = null;
            workspaceHost.getChildren().setAll(content);
        }
    }

    private void placeLogDivider() {
        SplitPane split = logSplit;
        if (split == null) {
            return;
        }
        double width = split.getWidth();
        if (width <= 0) {
            ChangeListener<Number> listener = new ChangeListener<>() {
                @Override
                public void changed(ObservableValue<? extends Number> observable, Number oldValue, Number newValue) {
                    if (newValue.doubleValue() > 0) {
                        observable.removeListener(this);
                        placeLogDivider();
                    }
                }
            };
            split.widthProperty().addListener(listener);
            return;
        }
        placingLogDivider = true;
        try {
            double panel = Math.max(MockServerService.MIN_LOG_PANEL_WIDTH, Math.min(logPanelWidth, width / 2));
            split.setDividerPositions(1 - panel / width);
        } finally {
            placingLogDivider = false;
        }
    }

    @FXML
    private void onServerToggle() {
        if (serverService.isRunning()) {
            serverService.stop();
            status.show("Mock server stopped");
            return;
        }
        if (target == null) {
            return;
        }
        int port;
        try {
            port = Integer.parseInt(serverPortField.getText() == null ? "" : serverPortField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException error) {
            AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Invalid port")
                    .message("Enter a TCP port between 1 and 65535 (default " + MockHttpServer.DEFAULT_PORT + ").")
                    .addOwner(owner()).addButton("OK", null).build().showAsync();
            return;
        }
        List<MockRule> rules = editor == null ? target.project().mocks() : editor.getRules();
        try {
            serverService.start(target.project(), target.environmentIdProperty().get(), rules,
                    port, serverCorsCheck.isSelected());
            status.show("Mock server listening on " + serverService.baseUrlProperty().get());
        } catch (IOException error) {
            String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Could not start mock server")
                    .message("Failed to bind " + MockHttpServer.DEFAULT_HOST + ":" + port + ": " + detail)
                    .addOwner(owner()).addButton("OK", null).build().showAsync();
        }
    }

    @FXML
    private void onCopyServerUrl() {
        String url = serverService.baseUrlProperty().get();
        if (url == null || url.isBlank()) {
            return;
        }
        ClipboardContent clip = new ClipboardContent();
        clip.putString(url);
        Clipboard.getSystemClipboard().setContent(clip);
        status.show("Copied " + url + " to clipboard");
    }

    @FXML
    private void onToggleServerLogs() {
        logsVisible = !logsVisible;
        serverService.setLogPanelOpen(logsVisible);
        syncLogPanel();
        refreshServerHits();
    }

    private void onClearServerLogs() {
        serverService.clearLogs();
        refreshFilteredLogs();
    }

    private LogFilter selectedLogFilter() {
        Toggle selected = logFilterGroup.getSelectedToggle();
        return selected != null && selected.getUserData() instanceof LogFilter filter ? filter : LogFilter.ALL;
    }

    private void refreshFilteredLogs() {
        List<MockServerLog> allLogs = List.copyOf(serverService.recentLogs());
        LogSummary summary = MockFilter.summarizeLogs(allLogs);
        if (unmatchedLogChip != null) {
            unmatchedLogChip.setText(summary.unmatchedLogs() > 0
                    ? "Miss (" + summary.unmatchedLogs() + ")"
                    : "Miss");
            unmatchedLogChip.getStyleClass().remove("filter-chip-warning");
            if (summary.unmatchedLogs() > 0) {
                unmatchedLogChip.getStyleClass().add("filter-chip-warning");
            }
        }
        String query = serverLogSearchField == null ? "" : serverLogSearchField.getText();
        filteredServerLogs.setAll(MockFilter.filterLogs(allLogs, selectedLogFilter(), query));
    }

    private void createRuleFromHit(MockServerLog log) {
        if (log == null || editor == null || target == null) {
            return;
        }
        editor.addRuleFromHit(log.method(), log.path());
        status.show("Created draft mock rule for " + MockFilter.defaultRuleNameForHit(log.method(), log.path())
                + " — click Save to persist");
    }

    private void copyHitPath(MockServerLog log) {
        if (log == null || log.path().isBlank()) {
            return;
        }
        ClipboardContent clip = new ClipboardContent();
        clip.putString(log.path());
        Clipboard.getSystemClipboard().setContent(clip);
        status.show("Copied " + log.path());
    }

    private void jumpToRuleByName(String ruleName) {
        if (editor == null) {
            return;
        }
        for (MockRule rule : editor.getRules()) {
            String label = rule.name().isBlank() ? rule.match().path() : rule.name();
            if (ruleName.equals(label)) {
                editor.clearFilter();
                editor.selectRule(rule.id());
                return;
            }
        }
    }

    private void refreshServerBar() {
        if (serverToggleButton == null) {
            return;
        }
        boolean active = serverService.isRunning();
        boolean hasProject = target != null;
        serverToggleButton.setText(active ? "Stop Server" : "Start Server");
        serverToggleButton.setDisable(!active && !hasProject);
        serverPortField.setDisable(active);
        serverCorsCheck.setDisable(active);
        serverBar.getStyleClass().remove("mock-server-bar-active");
        if (active) {
            serverBar.getStyleClass().add("mock-server-bar-active");
        }
        String url = serverService.baseUrlProperty().get();
        boolean showUrl = active && url != null && !url.isBlank();
        serverUrlLink.setText(showUrl ? url : "");
        serverUrlLink.setVisible(showUrl);
        serverUrlLink.setManaged(showUrl);
        boolean otherProject = active && target != null && !target.project().id().equals(serverService.runningProjectId());
        String servingName = serverService.projectNameProperty().get();
        serverProjectLabel.setText(otherProject && servingName != null && !servingName.isBlank()
                ? "(serving " + servingName + ")"
                : "");
        serverProjectLabel.setVisible(otherProject);
        serverProjectLabel.setManaged(otherProject);
        if (serverLogStatusLabel != null) {
            serverLogStatusLabel.setText(showUrl ? "Live · " + url : "Server stopped");
        }
    }

    private void refreshServerHits() {
        if (serverHitsButton == null) {
            return;
        }
        long hits = serverService.hitCountProperty().get();
        String countText = hits + (hits == 1L ? " hit" : " hits");
        serverHitsButton.setText(logsVisible ? "Hide logs · " + countText : "Logs · " + countText);
        if (serverLogCountLabel != null) {
            serverLogCountLabel.setText(countText);
        }
        if (serverClearLogsButton != null) {
            serverClearLogsButton.setDisable(hits == 0L);
        }
    }

    private Stage owner() {
        return content.getScene() != null && content.getScene().getWindow() instanceof Stage stage ? stage : null;
    }

    private final class MockLogCell extends ListCell<MockServerLog> {
        private final Label methodLabel = new Label();
        private final Label pathLabel = new Label();
        private final Label statusPill = new Label();
        private final Label timeLabel = new Label();
        private final Label detailLabel = new Label();
        private final Button createRuleButton = new Button("+ Rule");
        private final VBox box = new VBox(3);
        private final ContextMenu cellMenu = new ContextMenu();
        private final MenuItem jumpItem = new MenuItem("Jump to matched rule");
        private final MenuItem createItem = new MenuItem("Create mock rule from hit");
        private final MenuItem copyPathItem = new MenuItem("Copy path");

        private MockLogCell() {
            methodLabel.getStyleClass().add("method-tag");
            methodLabel.setMinWidth(Region.USE_PREF_SIZE);
            pathLabel.getStyleClass().add("mock-rule-name");
            pathLabel.setMinWidth(0);
            pathLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(pathLabel, Priority.ALWAYS);
            statusPill.getStyleClass().add("mock-status-pill");
            statusPill.setMinWidth(Region.USE_PREF_SIZE);
            timeLabel.getStyleClass().add("mock-rule-meta");
            timeLabel.setMinWidth(Region.USE_PREF_SIZE);
            HBox top = new HBox(6, methodLabel, pathLabel, statusPill, timeLabel);
            top.setAlignment(Pos.CENTER_LEFT);

            detailLabel.getStyleClass().add("mock-rule-meta");
            detailLabel.setMinWidth(0);
            detailLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(detailLabel, Priority.ALWAYS);

            createRuleButton.getStyleClass().add("link-button");
            createRuleButton.setMinWidth(Region.USE_PREF_SIZE);
            createRuleButton.setFocusTraversable(false);
            createRuleButton.setTooltip(new Tooltip("Create a new mock rule for this endpoint"));
            createRuleButton.setOnAction(event -> {
                event.consume();
                createRuleFromHit(getItem());
            });

            HBox bottom = new HBox(6, detailLabel, createRuleButton);
            bottom.setAlignment(Pos.CENTER_LEFT);

            box.getStyleClass().add("mock-server-log-row");
            box.setMinWidth(0);
            box.setPrefWidth(0);
            box.getChildren().addAll(top, bottom);

            jumpItem.setOnAction(event -> {
                MockServerLog log = getItem();
                if (log != null && log.matched() && !log.ruleName().isBlank()) {
                    jumpToRuleByName(log.ruleName());
                }
            });
            createItem.setOnAction(event -> createRuleFromHit(getItem()));
            copyPathItem.setOnAction(event -> copyHitPath(getItem()));
            cellMenu.getItems().addAll(jumpItem, createItem, copyPathItem);
        }

        @Override
        protected void updateItem(MockServerLog item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setContextMenu(null);
                return;
            }
            String method = item.method().isBlank() ? "ANY" : item.method().toUpperCase(Locale.ROOT);
            methodLabel.getStyleClass().removeIf(cls -> cls.startsWith("method-") && !cls.equals("method-tag"));
            methodLabel.getStyleClass().remove("mock-method-any");
            String methodClass = switch (method) {
                case "GET" -> "method-get";
                case "POST" -> "method-post";
                case "PUT" -> "method-put";
                case "DELETE" -> "method-delete";
                case "PATCH" -> "method-patch";
                case "HEAD" -> "method-head";
                case "OPTIONS" -> "method-options";
                default -> "mock-method-any";
            };
            methodLabel.getStyleClass().add(methodClass);
            methodLabel.setText(method);
            pathLabel.setText(item.path());
            timeLabel.setText(HIT_TIME.format(Instant.ofEpochMilli(item.timestampMillis())));

            statusPill.getStyleClass().removeAll("mock-log-status-ok", "mock-log-status-miss", "mock-log-status-err");
            if (!item.failure().isBlank()) {
                statusPill.setText("ERR");
                statusPill.getStyleClass().add("mock-log-status-err");
                detailLabel.setText("failed (" + item.failure() + ")");
            } else if (item.matched()) {
                statusPill.setText(String.valueOf(item.status()));
                statusPill.getStyleClass().add(item.status() >= 400 ? "mock-log-status-err" : "mock-log-status-ok");
                detailLabel.setText("matched: " + item.ruleName() + " · " + item.millis() + " ms");
            } else {
                statusPill.setText("MISS");
                statusPill.getStyleClass().add("mock-log-status-miss");
                String reason = item.ruleName().isBlank() ? "no rule matched" : item.ruleName();
                detailLabel.setText(item.status() + " · " + reason + " · " + item.millis() + " ms");
            }

            boolean showCreate = !item.matched() && item.failure().isBlank() && editor != null;
            createRuleButton.setVisible(showCreate);
            createRuleButton.setManaged(showCreate);

            jumpItem.setVisible(item.matched() && !item.ruleName().isBlank());
            createItem.setVisible(editor != null);
            setContextMenu(cellMenu);
            setGraphic(box);
        }
    }
}
