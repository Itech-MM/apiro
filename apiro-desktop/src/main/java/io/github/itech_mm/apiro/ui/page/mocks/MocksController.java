package io.github.itech_mm.apiro.ui.page.mocks;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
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
import io.github.itech_mm.apiro.service.manifest.ManifestMockGenerator;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.BusyOverlay;
import io.github.itech_mm.apiro.ui.component.MockRuleEditorView;
import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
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
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private ComboBox<OpenProject> projectCombo;

    @FXML
    private TextField filterField;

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
    private StackPane editorHost;

    @Use
    private ProjectSession session;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @Use
    private MocksDraft pending;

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

    @OnInit
    private void init() {
        root.getChildren().add(busy);
        content.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());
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
        subscriptions.on(filterField.textProperty(), (obs, oldValue, newValue) -> {
            if (editor != null) {
                editor.setFilter(newValue);
            }
        });
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(pending.targetVersionProperty(), (obs, oldValue, newValue) -> applyRequestedTarget());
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
        Runnable commit = () -> commitSave(next);
        if (secretWarning.isPresent()) {
            AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Possible secret in mock body")
                    .message(secretWarning.get()).addOwner(owner()).addButton("Save anyway", commit)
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
            if (filterField.getText() != null && !filterField.getText().isBlank()) {
                filterField.setText("");
            }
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
    }

    private void attachTargetSubscriptions(OpenProject next) {
        targetSubscriptions.close();
        if (next != null) {
            targetSubscriptions.on(next.projectProperty(), (obs, oldProject, newProject) -> onProjectUpdated(newProject));
            targetSubscriptions.on(next.environmentIdProperty(), (obs, oldId, newId) -> refreshEnvBanner());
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
        content.setVisible(open);
        content.setManaged(open);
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
        editor.setFilter(filterField.getText());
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

    private Stage owner() {
        return content.getScene() != null && content.getScene().getWindow() instanceof Stage stage ? stage : null;
    }
}
