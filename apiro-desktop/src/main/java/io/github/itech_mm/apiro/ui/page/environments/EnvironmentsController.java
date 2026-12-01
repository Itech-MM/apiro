package io.github.itech_mm.apiro.ui.page.environments;

import java.io.IOException;
import java.util.List;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.EnvironmentEditorView;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

@FxController
public class EnvironmentsController implements Routable {

    @FXML
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private ComboBox<OpenProject> projectCombo;

    @FXML
    private StackPane editorHost;

    @FXML
    private Button useButton;

    @FXML
    private Button revertButton;

    @FXML
    private Button saveButton;

    @Use
    private ProjectSession session;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @Use
    private EnvironmentsDraft pending;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<EnvironmentEditorView> editors;

    private final Subscriptions subscriptions = new Subscriptions();

    private final Subscriptions targetSubscriptions = new Subscriptions();

    private OpenProject target;

    private EnvironmentEditorView editor;

    private List<Environment> baseline = List.of();

    private String loadedProjectId = "";

    private boolean syncingProjects;

    @OnInit
    private void init() {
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
        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(pending.targetVersionProperty(), (obs, oldValue, newValue) -> applyRequestedTarget());
        select(fallback());
        applyRequestedTarget();
    }

    private void applyRequestedTarget() {
        pending.takeTarget().ifPresent(requested -> {
            for (OpenProject open : session.projects()) {
                if (open.id().equals(requested.projectId())) {
                    select(open);
                    if (editor != null && !requested.environmentId().isBlank()) {
                        editor.selectEnvironment(requested.environmentId());
                    }
                    return;
                }
            }
        });
    }

    @Override
    public void dispose() {
        subscriptions.close();
        targetSubscriptions.close();
        keepPending();
        if (editor != null) {
            editors.release(editor);
            editor = null;
        }
    }

    @FXML
    private void onSave() {
        if (editor == null || target == null) {
            return;
        }
        List<Environment> next = editor.getEnvironments();
        target.updateProject(project -> new Project(project.format(), project.version(), project.id(),
                project.name(), project.description(), project.settings(), project.auth(), project.headers(),
                project.variables(), next, project.items()));
        baseline = next;
        try {
            target.save();
            status.show("Environments saved");
        } catch (IOException error) {
            String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            status.show("Environments applied, file not saved: " + detail);
        }
        refreshActions();
    }

    @FXML
    private void onRevert() {
        pending.clear(loadedProjectId);
        load();
    }

    @FXML
    private void onUse() {
        if (editor != null && target != null) {
            target.selectEnvironment(editor.selectedId());
        }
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
            select(fallback());
        } else if (target == null) {
            select(fallback());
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

    private void select(OpenProject next) {
        keepPending();
        targetSubscriptions.close();
        target = next;
        load();
        if (next != null) {
            targetSubscriptions.on(next.projectProperty(), (obs, oldProject, newProject) -> refreshActions());
            targetSubscriptions.on(next.environmentIdProperty(), (obs, oldId, newId) -> refreshActions());
        }
        syncCombo();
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
            subscriptions.on(editor.selectedIdProperty(), (obs, oldId, newId) -> refreshActions());
        }
        editor.setEnvironments(project.environments());
        baseline = editor.getEnvironments();
        pending.take(loadedProjectId).ifPresent(editor::setEnvironments);
        refreshActions();
    }

    private void refreshActions() {
        if (editor == null || target == null) {
            return;
        }
        boolean dirty = !editor.getEnvironments().equals(baseline);
        saveButton.setDisable(!dirty);
        revertButton.setDisable(!dirty);
        String selected = editor.selectedId();
        String active = target.environmentIdProperty().get();
        boolean saved = target.project().environments().stream()
                .anyMatch(environment -> environment.id().equals(selected));
        useButton.setDisable(!saved || selected.equals(active));
        editor.setActiveId(active);
    }

    private void keepPending() {
        if (editor == null || loadedProjectId.isEmpty()) {
            return;
        }
        List<Environment> current = editor.getEnvironments();
        if (current.equals(baseline)) {
            pending.clear(loadedProjectId);
        } else {
            pending.keep(loadedProjectId, current);
        }
    }
}
