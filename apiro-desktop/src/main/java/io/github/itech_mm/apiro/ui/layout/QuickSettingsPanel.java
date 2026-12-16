package io.github.itech_mm.apiro.ui.layout;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Prerequisite;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.capture.CapturedValues;
import io.github.itech_mm.apiro.service.prerequisite.Prerequisites;
import io.github.itech_mm.apiro.service.project.Inheritance.InheritedRow;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.CurrentRequestRows;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.CapturesView;
import io.github.itech_mm.apiro.ui.component.ComputedVariablesView;
import io.github.itech_mm.apiro.ui.component.InheritedRowsView;
import io.github.itech_mm.apiro.ui.component.PrerequisitesView;
import java.time.Instant;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Collapsible side panel for the settings that change often while requesting: the active environment, its
 * variables, the project variables and the values generated before a request is sent. Project-level edits are
 * applied to the open project shortly after typing stops, so no dialog or Save button is needed.
 */
public final class QuickSettingsPanel {

    public static final double MIN_WIDTH = 320;

    public static final double MAX_WIDTH = 640;

    public static final double DEFAULT_WIDTH = 360;

    private static final double APPLY_DELAY_MILLIS = 400;

    private final ProjectSession session;

    private final CurrentRequestRows currentRows;

    private final ToggleButton variablesTab = new ToggleButton("Variables");

    private final ToggleButton beforeSendTab = new ToggleButton("Before send");

    private final ToggleButton afterResponseTab = new ToggleButton("After response");

    private final CapturesView captures = new CapturesView();

    private final Label capturesTitle = new Label();

    private final Label capturesHint = new Label();

    private final VBox capturedRows = new VBox(6);

    private final Label capturedHint = new Label(
            "Nothing captured for this environment yet. Add rows in After response, then send a request.");

    private final Button clearCaptured = new Button("Clear captured values");

    private final ChangeListener<Number> capturedListener = (obs, was, now) -> showCaptured();

    private OpenProject watched;

    private final PrerequisitesView projectFirst = new PrerequisitesView();

    private final PrerequisitesView requestFirst = new PrerequisitesView();

    private final Label inheritedFirst = new Label();

    private boolean firstDirty;

    private final ToggleButton projectScope = new ToggleButton("Project");

    private final ToggleButton requestScope = new ToggleButton("Request");

    private final ComputedVariablesView computed = new ComputedVariablesView();

    private final ComputedVariablesView projectRows = new ComputedVariablesView();

    private final Label projectRowsHint =
            new Label("Open a project to set values generated before its requests are sent.");

    private boolean requestOpen;

    private final Label requestTitle = new Label();

    private final Label requestHint = new Label("Open a request to set values generated before it is sent.");

    private final InheritedRowsView inheritedRows = new InheritedRowsView();

    private final Label inheritedTitle = new Label();

    private final Label inheritedHint = new Label(
            "Set in the project or a folder. Change them there. A row with the same name here replaces them.");

    private final VBox inheritedPane = new VBox(8);

    private Object shownKey;

    private final Subscriptions subscriptions = new Subscriptions();

    private final VBox root = new VBox();

    private final VBox content = new VBox();

    private final Label emptyLabel = new Label("Open a project to edit its variables here.");

    private final ComboBox<Environment> envCombo = new ComboBox<>();

    private final Label envVariablesTitle = new Label();

    private final Label envHint = new Label("Create an environment in the Environments page to edit its variables.");

    private final QuickVariableList envVariables = new QuickVariableList(true);

    private final QuickVariableList projectVariables = new QuickVariableList(false);

    private final PauseTransition applyTimer = new PauseTransition(Duration.millis(APPLY_DELAY_MILLIS));

    private boolean syncing;

    private OpenProject pendingTarget;

    private String pendingEnvironmentId = "";

    private boolean envDirty;

    private boolean projectDirty;

    private boolean rowsDirty;

    private enum Edit {
        ENVIRONMENT, PROJECT_VARIABLES, PROJECT_ROWS, PROJECT_FIRST
    }

    public QuickSettingsPanel(ProjectSession session, CurrentRequestRows currentRows, Runnable onClose) {
        this.session = session;
        this.currentRows = currentRows;
        build(onClose);
        wire();
        refresh();
        showRequest(currentRows.targetProperty().get());
    }

    public void showBeforeSend() {
        beforeSendTab.setSelected(true);
        if (requestOpen) {
            requestScope.setSelected(true);
        }
    }

    public void showAfterResponse() {
        afterResponseTab.setSelected(true);
    }

    public Node getRoot() {
        return root;
    }

    /** Applies any edit that is still waiting for the typing pause to end. */
    public void flush() {
        applyTimer.stop();
        if (pendingTarget == null) {
            return;
        }
        OpenProject target = pendingTarget;
        String environmentId = pendingEnvironmentId;
        boolean applyEnvironment = envDirty;
        boolean applyProject = projectDirty;
        boolean applyRows = rowsDirty;
        boolean applyFirst = firstDirty;
        pendingTarget = null;
        envDirty = false;
        projectDirty = false;
        rowsDirty = false;
        firstDirty = false;
        List<Prerequisite> firstItems = projectFirst.getItems();
        List<Variable> environmentItems = envVariables.getItems();
        List<Variable> projectItems = projectVariables.getItems();
        List<ComputedVariable> rowItems = projectRows.getItems();
        target.updateProject(current -> withEdits(current, environmentId,
                applyEnvironment ? environmentItems : null, applyProject ? projectItems : null,
                applyRows ? rowItems : null, applyFirst ? firstItems : null));
    }

    public void dispose() {
        flush();
        watch(null);
        subscriptions.close();
    }

    private void build(Runnable onClose) {
        root.getStyleClass().add("quick-panel");
        root.setMinWidth(MIN_WIDTH);
        root.setMaxWidth(MAX_WIDTH);

        Label title = new Label("Quick settings");
        title.getStyleClass().add("quick-panel-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setTooltip(new Tooltip("Close (Ctrl+J)"));
        close.setOnAction(event -> onClose.run());
        HBox header = new HBox(8, title, spacer, close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("quick-panel-header");

        envCombo.setMaxWidth(Double.MAX_VALUE);
        envCombo.setPromptText("No environment");
        envCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(Environment environment) {
                return environment == null ? "" : environment.name();
            }

            @Override
            public Environment fromString(String text) {
                return null;
            }
        });
        envCombo.getSelectionModel().selectedItemProperty().addListener((obs, was, now) -> {
            if (syncing) {
                return;
            }
            flush();
            session.selectEnvironment(now == null ? "" : now.id());
        });

        envHint.setWrapText(true);
        envHint.getStyleClass().add("quick-hint");
        envVariablesTitle.getStyleClass().add("quick-section-title");
        envVariables.setOnChange(() -> schedule(Edit.ENVIRONMENT));
        projectVariables.setOnChange(() -> schedule(Edit.PROJECT_VARIABLES));

        capturedHint.setWrapText(true);
        capturedHint.getStyleClass().add("quick-hint");
        clearCaptured.getStyleClass().add("link-button");
        clearCaptured.setOnAction(event -> clearCapturedValues());

        content.getChildren().addAll(
                section(sectionTitle("ENVIRONMENT"), envCombo),
                section(envVariablesTitle, envHint, envVariables),
                section(sectionTitle("PROJECT VARIABLES"), projectVariables),
                section(sectionTitle("CAPTURED VALUES"), capturedHint, capturedRows, clearCaptured));

        emptyLabel.setWrapText(true);
        emptyLabel.getStyleClass().add("quick-empty");

        ToggleGroup tabs = new ToggleGroup();
        variablesTab.setToggleGroup(tabs);
        beforeSendTab.setToggleGroup(tabs);
        afterResponseTab.setToggleGroup(tabs);
        variablesTab.setSelected(true);
        tabs.selectedToggleProperty().addListener((obs, was, now) -> {
            if (now == null) {
                tabs.selectToggle(was);
            }
        });
        configureHeaderTab(variablesTab);
        configureHeaderTab(beforeSendTab);
        configureHeaderTab(afterResponseTab);
        HBox tabBar = new HBox(4, variablesTab, beforeSendTab, afterResponseTab);
        tabBar.setAlignment(Pos.CENTER_LEFT);
        tabBar.getStyleClass().add("quick-tabs");

        requestTitle.getStyleClass().add("quick-section-title");
        requestHint.setWrapText(true);
        requestHint.getStyleClass().add("quick-hint");
        computed.setOnChanged(this::applyRows);
        computed.setOnPreview(this::previewRows);
        projectRows.setOnChanged(() -> schedule(Edit.PROJECT_ROWS));
        projectRows.setOnPreview(this::previewProjectRows);
        projectRowsHint.setWrapText(true);
        projectRowsHint.getStyleClass().add("quick-hint");

        ToggleGroup scopes = new ToggleGroup();
        projectScope.setToggleGroup(scopes);
        requestScope.setToggleGroup(scopes);
        projectScope.setSelected(true);
        scopes.selectedToggleProperty().addListener((obs, was, now) -> {
            if (now == null) {
                scopes.selectToggle(was);
            }
        });
        projectScope.getStyleClass().add("quick-tab");
        projectScope.setTextOverrun(OverrunStyle.ELLIPSIS);
        projectScope.setMinWidth(0);
        requestScope.getStyleClass().add("quick-tab");
        requestScope.setTextOverrun(OverrunStyle.ELLIPSIS);
        requestScope.setMinWidth(0);
        requestScope.setDisable(true);
        HBox scopeBar = new HBox(4, projectScope, requestScope);

        Label projectTitle = new Label("All requests in this project");
        projectTitle.getStyleClass().add("quick-section-title");
        projectFirst.setOnChanged(() -> schedule(Edit.PROJECT_FIRST));
        requestFirst.setOnChanged(this::applyFirst);
        inheritedFirst.setWrapText(true);
        inheritedFirst.getStyleClass().add("quick-hint");
        VBox projectRowsPane = new VBox(8, projectTitle, projectRowsHint, projectFirst.getRoot(),
                projectRows.getRoot());
        inheritedTitle.getStyleClass().add("quick-section-title");
        inheritedHint.setWrapText(true);
        inheritedHint.getStyleClass().add("quick-hint");
        inheritedPane.getChildren().addAll(inheritedTitle, inheritedHint, inheritedRows.getRoot());
        inheritedPane.setVisible(false);
        inheritedPane.setManaged(false);
        VBox requestRowsPane = new VBox(8, requestTitle, requestHint, inheritedFirst, requestFirst.getRoot(),
                computed.getRoot(), inheritedPane);
        projectRowsPane.visibleProperty().bind(projectScope.selectedProperty());
        projectRowsPane.managedProperty().bind(projectScope.selectedProperty());
        requestRowsPane.visibleProperty().bind(requestScope.selectedProperty());
        requestRowsPane.managedProperty().bind(requestScope.selectedProperty());

        VBox variablesPane = new VBox(emptyLabel, content);
        VBox beforeSendPane = section(scopeBar, projectRowsPane, requestRowsPane);
        variablesPane.visibleProperty().bind(variablesTab.selectedProperty());
        variablesPane.managedProperty().bind(variablesTab.selectedProperty());
        beforeSendPane.visibleProperty().bind(beforeSendTab.selectedProperty());
        beforeSendPane.managedProperty().bind(beforeSendTab.selectedProperty());

        capturesTitle.getStyleClass().add("quick-section-title");
        capturesHint.setWrapText(true);
        capturesHint.getStyleClass().add("quick-hint");
        captures.setOnChanged(this::applyCaptures);
        VBox afterResponsePane = section(capturesTitle, capturesHint, captures.getRoot());
        afterResponsePane.visibleProperty().bind(afterResponseTab.selectedProperty());
        afterResponsePane.managedProperty().bind(afterResponseTab.selectedProperty());

        VBox body = new VBox(variablesPane, beforeSendPane, afterResponsePane);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("quick-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        root.getChildren().addAll(header, tabBar, scroll);
    }

    private static void configureHeaderTab(ToggleButton tab) {
        tab.getStyleClass().add("quick-tab");
        tab.setTextOverrun(OverrunStyle.ELLIPSIS);
        tab.setMinWidth(0);
        tab.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(tab, Priority.SOMETIMES);
        Tooltip tip = new Tooltip();
        tip.textProperty().bind(tab.textProperty());
        tab.setTooltip(tip);
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("quick-section-title");
        return label;
    }

    private static VBox section(Node... children) {
        VBox box = new VBox(8, children);
        box.getStyleClass().add("quick-section");
        return box;
    }

    private void wire() {
        subscriptions.on(session.projectProperty(), (obs, was, now) -> {
            flush();
            refresh();
        });
        subscriptions.on(session.activeProperty(), (obs, was, now) -> {
            flush();
            refresh();
        });
        subscriptions.on(session.environmentIdProperty(), (obs, was, now) -> {
            flush();
            refresh();
        });
        subscriptions.on(currentRows.targetProperty(), (obs, was, now) -> showRequest(now));
        applyTimer.setOnFinished(event -> flush());
    }

    private void showRequest(CurrentRequestRows.Target target) {
        boolean open = target != null;
        boolean opened = open && !requestOpen;
        requestOpen = open;
        requestScope.setDisable(!open);
        if (opened) {
            requestScope.setSelected(true);
        } else if (!open) {
            projectScope.setSelected(true);
        }
        requestHint.setVisible(!open);
        requestHint.setManaged(!open);
        requestTitle.setVisible(open);
        requestTitle.setManaged(open);
        computed.getRoot().setVisible(open);
        computed.getRoot().setManaged(open);
        requestFirst.getRoot().setVisible(open);
        requestFirst.getRoot().setManaged(open);
        inheritedFirst.setVisible(open && !target.inheritedPrerequisites().isEmpty());
        inheritedFirst.setManaged(open && !target.inheritedPrerequisites().isEmpty());
        capturesTitle.setVisible(open);
        capturesTitle.setManaged(open);
        captures.getRoot().setVisible(open);
        captures.getRoot().setManaged(open);
        capturesHint.setText(open
                ? "Values read from each response and saved as variables for later requests."
                : "Open a request to choose values to save from its response.");
        if (!open) {
            shownKey = null;
            captures.setItems(List.of());
            requestFirst.setItems(List.of());
            countRows();
            showInherited();
            return;
        }
        requestTitle.setText(target.requestName());
        capturesTitle.setText(target.requestName());
        boolean switched = shownKey != target.key();
        shownKey = target.key();
        if (switched || !computed.getItems().equals(target.rows())) {
            computed.setItems(target.rows());
        }
        if (switched || !captures.getItems().equals(target.captures())) {
            captures.setItems(target.captures());
        }
        captures.showResults(target.captureResults().get());
        requestFirst.setChoices(target.choices());
        if (switched || !requestFirst.getItems().equals(target.prerequisites())) {
            requestFirst.setItems(target.prerequisites());
        }
        inheritedFirst.setText("Runs first from the project or a folder: "
                + String.join(", ", target.inheritedPrerequisites())
                + ". Add the same request here to change it, or untick it to skip it.");
        countRows();
        showInherited();
    }

    private void showInherited() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        List<InheritedRow> found = target == null ? List.of() : target.inherited().apply(computed.getItems());
        inheritedRows.setRows(found);
        inheritedTitle.setText("INHERITED (" + found.size() + ")");
        inheritedPane.setVisible(!found.isEmpty());
        inheritedPane.setManaged(!found.isEmpty());
    }

    private void applyRows() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        if (target != null && target.key() == shownKey) {
            target.onChange().accept(computed.getItems());
            countRows();
            showInherited();
        }
    }

    private void applyFirst() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        if (target != null && target.key() == shownKey) {
            target.onPrerequisitesChange().accept(requestFirst.getItems());
            countRows();
        }
    }

    private void applyCaptures() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        if (target != null && target.key() == shownKey) {
            target.onCapturesChange().accept(captures.getItems());
            countRows();
        }
    }

    private void previewRows() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        if (target == null || target.key() != shownKey) {
            return;
        }
        flush();
        try {
            computed.showValues(target.preview().get());
        } catch (RuntimeException e) {
            computed.showError(e.getMessage() == null ? "The values cannot be generated" : e.getMessage());
        }
    }

    private void previewProjectRows() {
        CurrentRequestRows.Target target = currentRows.targetProperty().get();
        if (target == null) {
            projectRows.showError("Open a request to preview these values.");
            return;
        }
        flush();
        try {
            projectRows.showValues(target.preview().get());
        } catch (RuntimeException e) {
            projectRows.showError(e.getMessage() == null ? "The values cannot be generated" : e.getMessage());
        }
    }

    private void countRows() {
        int request = requestOpen ? computed.getItems().size() + requestFirst.getItems().size() : 0;
        int project = projectRows.getItems().size() + projectFirst.getItems().size();
        projectScope.setText(label("Project", project));
        requestScope.setText(label("Request", request));
        beforeSendTab.setText(label("Before send", request + project));
        afterResponseTab.setText(label("After response", requestOpen ? captures.getItems().size() : 0));
    }

    private static String label(String text, int count) {
        return count == 0 ? text : text + " (" + count + ")";
    }

    private void schedule(Edit edit) {
        OpenProject target = session.activeProperty().get();
        if (target == null) {
            return;
        }
        if (pendingTarget != null && pendingTarget != target) {
            flush();
        }
        pendingTarget = target;
        switch (edit) {
            case ENVIRONMENT -> {
                pendingEnvironmentId = session.environmentIdProperty().get();
                envDirty = true;
            }
            case PROJECT_VARIABLES -> projectDirty = true;
            case PROJECT_FIRST -> {
                firstDirty = true;
                countRows();
            }
            case PROJECT_ROWS -> {
                rowsDirty = true;
                countRows();
            }
        }
        applyTimer.playFromStart();
    }

    private void refresh() {
        Project project = session.project();
        boolean open = project != null;
        watch(session.activeProperty().get());
        showCaptured();
        emptyLabel.setVisible(!open);
        emptyLabel.setManaged(!open);
        content.setVisible(open);
        content.setManaged(open);
        projectRowsHint.setVisible(!open);
        projectRowsHint.setManaged(!open);
        projectRows.getRoot().setVisible(open);
        projectRows.getRoot().setManaged(open);
        projectFirst.getRoot().setVisible(open);
        projectFirst.getRoot().setManaged(open);
        if (!open) {
            projectRows.setItems(List.of());
            projectFirst.setItems(List.of());
            countRows();
            showInherited();
            return;
        }
        syncing = true;
        try {
            envCombo.setItems(FXCollections.observableArrayList(project.environments()));
            String active = session.environmentIdProperty().get();
            envCombo.getItems().stream().filter(environment -> environment.id().equals(active)).findFirst()
                    .ifPresentOrElse(envCombo.getSelectionModel()::select,
                            envCombo.getSelectionModel()::clearSelection);
        } finally {
            syncing = false;
        }
        Environment environment = envCombo.getSelectionModel().getSelectedItem();
        boolean hasEnvironment = environment != null;
        envVariablesTitle.setText(hasEnvironment
                ? "VARIABLES - " + environment.name().toUpperCase()
                : "ENVIRONMENT VARIABLES");
        envHint.setVisible(!hasEnvironment);
        envHint.setManaged(!hasEnvironment);
        envVariables.setVisible(hasEnvironment);
        envVariables.setManaged(hasEnvironment);
        // Only rebuild the rows when the project differs from what is typed, or typing would lose focus.
        show(envVariables, hasEnvironment ? environment.variables() : List.of());
        show(projectVariables, project.variables());
        if (!projectRows.getItems().equals(project.computed())) {
            projectRows.setItems(project.computed());
        }
        projectFirst.setChoices(Prerequisites.choices(project));
        if (!projectFirst.getItems().equals(project.prerequisites())) {
            projectFirst.setItems(project.prerequisites());
        }
        countRows();
        showInherited();
    }

    private void watch(OpenProject next) {
        if (watched == next) {
            return;
        }
        if (watched != null) {
            watched.capturesProperty().removeListener(capturedListener);
        }
        watched = next;
        if (watched != null) {
            watched.capturesProperty().addListener(capturedListener);
        }
    }

    private void showCaptured() {
        List<CapturedValues.Entry> entries = watched == null
                ? List.of()
                : watched.capturedEntries(session.environmentIdProperty().get());
        capturedRows.getChildren().setAll(entries.stream().map(QuickSettingsPanel::capturedRow).toList());
        capturedHint.setVisible(entries.isEmpty());
        capturedHint.setManaged(entries.isEmpty());
        clearCaptured.setVisible(!entries.isEmpty());
        clearCaptured.setManaged(!entries.isEmpty());
    }

    private static Node capturedRow(CapturedValues.Entry entry) {
        Label name = new Label(entry.name());
        name.getStyleClass().add("computed-title");
        String kept = entry.store() == Capture.Store.SESSION ? "session" : "environment";
        Label store = new Label(entry.expired(Instant.now()) ? kept + ", expired" : kept);
        store.getStyleClass().add("computed-badge");
        store.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, name, spacer, store);
        header.setAlignment(Pos.CENTER_LEFT);
        Label value = new Label(entry.value());
        value.setWrapText(true);
        value.getStyleClass().add("muted");
        VBox row = new VBox(4, header, value);
        row.getStyleClass().add("computed-row");
        return row;
    }

    private void clearCapturedValues() {
        if (watched != null) {
            watched.clearCaptured(session.environmentIdProperty().get());
            currentRows.capturedCleared();
        }
    }

    private static void show(QuickVariableList list, List<Variable> expected) {
        List<Variable> named = expected.stream().filter(variable -> !variable.key().isBlank()).toList();
        if (!list.getItems().equals(named)) {
            list.setItems(expected);
        }
    }

    private static Project withEdits(Project current, String environmentId, List<Variable> environmentItems,
            List<Variable> projectItems, List<ComputedVariable> rowItems, List<Prerequisite> firstItems) {
        List<Environment> environments = current.environments().stream()
                .map(environment -> environmentItems != null && environment.id().equals(environmentId)
                        ? environment.withVariables(environmentItems)
                        : environment)
                .toList();
        return current.withVariables(projectItems != null ? projectItems : current.variables())
                .withEnvironments(environments)
                .withComputed(rowItems != null ? rowItems : current.computed())
                .withPrerequisites(firstItems != null ? firstItems : current.prerequisites());
    }
}
