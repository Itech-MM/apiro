package io.github.itech_mm.apiro.ui.scenario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.service.scenario.DatasetListener;
import io.github.itech_mm.apiro.service.scenario.DatasetResult;
import io.github.itech_mm.apiro.service.scenario.RunLog;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.scenario.RunStore;
import io.github.itech_mm.apiro.service.scenario.ScenarioEdit;
import io.github.itech_mm.apiro.service.scenario.ScenarioGraph;
import io.github.itech_mm.apiro.service.scenario.ScenarioHistory;
import io.github.itech_mm.apiro.service.scenario.ScenarioListener;
import io.github.itech_mm.apiro.service.scenario.ScenarioResult;
import io.github.itech_mm.apiro.service.scenario.ScenarioRunner;
import io.github.itech_mm.apiro.service.scenario.ScenarioScope;
import io.github.itech_mm.apiro.service.scenario.StepResult;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.scenario.StepSummary;
import io.github.itech_mm.apiro.service.scenario.VariableUsage;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.variables.VariableScope;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.ScenarioLogLanguage;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

public final class ScenarioPane extends BorderPane {

    public interface Host {

        Project project();

        String environmentId();

        StepSender sender(Project project, String environmentId);

        default RequestSettings defaultSettings() {
            return RequestSettings.defaults().withDefaults();
        }

        void save(ScenarioItem scenario);

        RunStore runStore();

        default AuthEditorView authEditor() {
            return null;
        }

        default AppSettings appSettings() {
            return null;
        }
    }

    private static final double LIST_SPLIT = 0.5;
    private static final double LOG_SPLIT = 0.74;
    private static final String STOP = "Stop";
    private static final String CONTINUE = "Continue";

    private static final class IterationView {

        final int rowNumber;
        final Map<String, String> rowData;
        final Map<String, StepResult> results = new HashMap<>();
        final Map<String, List<StepResult>> passes = new HashMap<>();
        final Map<String, StepResult.State> states = new HashMap<>();
        final Map<String, Integer> edgeCounts = new HashMap<>();
        ScenarioResult.State state;
        long millis;

        IterationView(int rowNumber, Map<String, String> rowData) {
            this.rowNumber = rowNumber;
            this.rowData = rowData == null ? Map.of() : Map.copyOf(rowData);
        }
    }

    private static final class RunView {

        final Map<String, StepResult> results = new HashMap<>();
        final Map<String, List<StepResult>> passes = new HashMap<>();
        final Map<String, StepResult.State> states = new HashMap<>();
        final Map<String, Integer> edgeCounts = new HashMap<>();
        final Map<String, RunStep> recorded = new HashMap<>();
        final StringBuilder log = new StringBuilder();
        final List<IterationView> iterations = new ArrayList<>();
        boolean datasetMode;
        int totalRows;
        int selectedIteration = -1;
        boolean pinnedIteration;
        CancelToken token;
        boolean running;
        String summary = "";
    }

    private final Host host;
    private final Map<String, RunView> runs = new HashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "scenario-run");
        thread.setDaemon(true);
        return thread;
    });
    private final Label title = new Label();
    private final Tooltip titleTip = new Tooltip();
    private final Label summary = new Label();
    private final ComboBox<String> policy = new ComboBox<>(FXCollections.observableArrayList(STOP, CONTINUE));
    private final MenuButton addStep = new MenuButton("Add step");
    private final TextField addStepSearch = new TextField();
    private final Button addStepClear = new Button();
    private final ObservableList<ScenarioEdit.RequestRef> addStepItems = FXCollections.observableArrayList();
    private final ListView<ScenarioEdit.RequestRef> addStepList = new ListView<>(addStepItems);
    private final Label addStepCount = new Label();
    private List<ScenarioEdit.RequestRef> allRequests = List.of();
    private final HBox iterationBar = new HBox(8);
    private final Label iterationStatus = new Label();
    private final Button prevIterationButton = new Button("◀");
    private final ComboBox<Integer> iterationSelector = new ComboBox<>();
    private final Button nextIterationButton = new Button("▶");
    private DatasetConfig cachedDatasetConfig;
    private List<String> cachedDatasetColumns = List.of();
    private boolean syncingIteration;
    private final Map<String, List<RunRecord>> saved = new HashMap<>();
    private final HistoryPane historyPane = new HistoryPane(this::openRun);
    private final Button clearHistoryButton = new Button("Clear history");
    private final Tab dataTab = tab("Data");
    private final Label dataTabLabel = (Label) dataTab.getGraphic();
    private final ScenarioDataPane dataPane;
    private TabPane views;
    private final Tab logTab = tab("Log");
    private final Tab historyTab = tab("History");
    private TabPane logTabs;
    private StackPane logPanel;
    private final Button run = new Button("Run");
    private final Button stop = new Button("Stop");
    private final ObservableList<Step> items = FXCollections.observableArrayList();
    private final ListView<Step> list = new ListView<>(items);
    private final StepInspector inspector;
    private final StepFloat stepFloat;
    private boolean floatOpen;
    private double floatWidth = StepFloat.WIDTH;
    private boolean adjustingFloatSplit;
    private long floatSplitGen;
    private final DiagramView diagram;
    private final StackPane diagramHost;
    private SplitPane diagramSplit;
    private final CodeEditor log = new CodeEditor();
    private String lastLogText = "";
    private ScenarioItem current;
    private ScenarioItem shownScenario;
    private String selectedEdgeId;
    private boolean loading;
    private boolean syncing;
    private boolean diagramShown = true;
    private boolean dataShown;
    private boolean splitPending = true;
    private boolean logShown = true;
    private final VBox viewsContainer;
    private final StackPane horizontalHost;
    private SplitPane horizontal;
    private final StackPane verticalHost;
    private SplitPane vertical;
    private final Map<String, ScenarioHistory> histories = new HashMap<>();
    private final Button undoButton = new Button();
    private final Button redoButton = new Button();

    public ScenarioPane(Host host) {
        this.host = host;
        getStyleClass().add("scenario-pane");
        dataPane = new ScenarioDataPane(this::onVariablesEdited, this::onDatasetEdited);
        inspector = new StepInspector(new StepInspector.Callbacks() {
            @Override
            public void onStepChanged(Step step) {
                onStepEdited(step);
            }

            @Override
            public void onAddBranch(String fromStepId, String toStepId) {
                addBranch(fromStepId, toStepId);
            }

            @Override
            public void onUpdateEdge(Edge edge) {
                onEdgeEdited(edge);
            }

            @Override
            public void onRemoveEdge(String edgeId) {
                removeEdge(edgeId);
            }

            @Override
            public void onMoveEdge(String fromStepId, String edgeId, int targetRelativeIndex) {
                moveEdge(fromStepId, edgeId, targetRelativeIndex);
            }

            @Override
            public void onSelectEdge(String edgeId) {
                selectEdge(edgeId);
            }

            @Override
            public void onSelectStep(String stepId) {
                selectStep(stepId);
            }
        }, host::authEditor);
        stepFloat = new StepFloat(inspector, this::closeFloat);
        diagram = new DiagramView(support(), this::selectStep, new DiagramView.Actions() {
            @Override
            public Optional<RequestItem> dropped(Dragboard board) {
                return droppedRequest(board);
            }

            @Override
            public void add(String requestId, int index) {
                insertAt(requestId, index, null, null);
            }

            @Override
            public void addAt(String requestId, int index, double x, double y) {
                insertAt(requestId, index, x, y);
            }

            @Override
            public void undo() {
                ScenarioPane.this.undo();
            }

            @Override
            public void redo() {
                ScenarioPane.this.redo();
            }

            @Override
            public void run() {
                startRun();
            }

            @Override
            public void stop() {
                cancelRun();
            }

            @Override
            public void log(boolean shown) {
                showLog(shown);
            }

            @Override
            public void focusInspector() {
                openFloat();
            }

            @Override
            public void selectEdge(String edgeId) {
                ScenarioPane.this.selectEdge(edgeId);
            }

            @Override
            public void addEndOnFailureBranch(String fromStepId) {
                ScenarioPane.this.addEndBranch(fromStepId, Step.EndOutcome.FAIL);
            }

            @Override
            public void addEndBranch(String fromStepId, Step.EndOutcome outcome) {
                ScenarioPane.this.addEndBranch(fromStepId, outcome);
            }

            @Override
            public void removeGroundOf(String fromStepId) {
                ScenarioPane.this.removeGroundOf(fromStepId);
            }

            @Override
            public void setEndOutcome(String stepId, Step.EndOutcome outcome) {
                ScenarioPane.this.setEndOutcome(stepId, outcome);
            }

            @Override
            public void setEndMessage(String stepId, String message) {
                ScenarioPane.this.setEndMessage(stepId, message);
            }

            @Override
            public void addElseBranch(String fromStepId, String toStepId) {
                ScenarioPane.this.addElseBranch(fromStepId, toStepId);
            }
        });
        diagram.bindGridSettings(host.appSettings());

        title.getStyleClass().add("scenario-title");
        title.setMinWidth(60);
        title.setTooltip(titleTip);
        HBox.setHgrow(title, Priority.SOMETIMES);
        summary.getStyleClass().add("scenario-step-count");
        summary.setMinWidth(Region.USE_PREF_SIZE);
        policy.setTooltip(new Tooltip("What happens after a step fails"));
        policy.getStyleClass().add("bar-combo");
        policy.setMinWidth(Region.USE_PREF_SIZE);
        policy.setPrefWidth(104);
        addStep.getStyleClass().add("scenario-add");
        addStep.setGraphic(barIcon("icon-plus", "icon-sm"));
        addStep.setGraphicTextGap(6);
        addStep.setMinWidth(Region.USE_PREF_SIZE);
        Label policyLabel = new Label("On failure");
        policyLabel.getStyleClass().add("muted");
        policyLabel.setMinWidth(Region.USE_PREF_SIZE);
        run.getStyleClass().add("scenario-run");
        run.setGraphic(barIcon("icon-play", "icon-sm"));
        run.setGraphicTextGap(6);
        run.setMinWidth(Region.USE_PREF_SIZE);
        stop.getStyleClass().add("scenario-stop");
        stop.setGraphic(barIcon("icon-stop", "icon-sm"));
        stop.setGraphicTextGap(6);
        stop.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Region undoIcon = barIcon("icon-undo");
        Region redoIcon = barIcon("icon-redo");
        undoButton.setGraphic(undoIcon);
        redoButton.setGraphic(redoIcon);
        undoButton.getStyleClass().addAll("icon-button", "scenario-icon-btn");
        redoButton.getStyleClass().addAll("icon-button", "scenario-icon-btn");
        undoButton.setMinWidth(Region.USE_PREF_SIZE);
        redoButton.setMinWidth(Region.USE_PREF_SIZE);
        undoButton.setTooltip(new Tooltip("Undo (Ctrl+Z)"));
        redoButton.setTooltip(new Tooltip("Redo (Ctrl+Y)"));
        undoButton.setOnAction(event -> undo());
        redoButton.setOnAction(event -> redo());
        HBox historyGroup = new HBox(4, undoButton, redoButton);
        historyGroup.setAlignment(Pos.CENTER_LEFT);
        historyGroup.setMinWidth(Region.USE_PREF_SIZE);
        HBox policyGroup = new HBox(6, policyLabel, policy);
        policyGroup.setAlignment(Pos.CENTER_LEFT);
        policyGroup.setMinWidth(Region.USE_PREF_SIZE);
        HBox actionGroup = new HBox(6, addStep, run, stop);
        actionGroup.setAlignment(Pos.CENTER_LEFT);
        actionGroup.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new HBox(10, title, summary, spacer, policyGroup, barSeparator(), historyGroup, barSeparator(),
                actionGroup);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8, 12, 8, 12));
        bar.getStyleClass().add("scenario-bar");

        list.setPlaceholder(new Label("Drag requests here or use Add step"));
        list.setCellFactory(view -> new StepCell(support()));
        list.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
            if (!syncing) {
                selectedEdgeId = null;
                inspectSelected();
            }
        });
        list.setOnDragOver(event -> {
            if (droppedRequest(event.getDragboard()).isPresent()) {
                event.acceptTransferModes(TransferMode.MOVE);
            }
        });
        list.setOnDragDropped(event -> {
            Optional<RequestItem> request = droppedRequest(event.getDragboard());
            if (request.isPresent()) {
                append(request.get().id());
                event.setDropCompleted(true);
            }
            event.consume();
        });

        ScenarioLogLanguage.ensureRegistered();
        EditorStyle.apply(log);
        log.setLanguage(ScenarioLogLanguage.ID);
        log.setEditable(false);
        log.setShowLineNumbers(false);
        log.setMinHeight(90);
        log.getStyleClass().add("scenario-log");

        list.getStyleClass().add("scenario-list");
        list.setOnKeyPressed(event -> {
            if (event.isShortcutDown() && event.getCode() == KeyCode.Z && !event.isShiftDown()) {
                undo();
                event.consume();
            } else if (event.isShortcutDown() && (event.getCode() == KeyCode.Y
                    || event.getCode() == KeyCode.Z && event.isShiftDown())) {
                redo();
                event.consume();
            }
        });
        Tab diagramTab = tab("Diagram");
        diagram.setMinSize(0, 0);
        diagram.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        diagramHost = new StackPane(diagram);
        diagramHost.setMinSize(0, 0);
        SplitPane.setResizableWithParent(stepFloat, Boolean.FALSE);
        stepFloat.widthProperty().addListener((obs, oldW, newW) -> {
            double width = newW.doubleValue();
            if (!adjustingFloatSplit && floatOpen && diagramShown && diagramSplit != null
                    && diagramSplit.getItems().contains(stepFloat) && width >= StepFloat.MIN_WIDTH) {
                floatWidth = width;
            }
        });
        diagramTab.setContent(diagramHost);
        Tab listTab = tab("List");
        listTab.setContent(list);
        iterationStatus.getStyleClass().add("dataset-bar-status");
        prevIterationButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        nextIterationButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        iterationSelector.getStyleClass().add("bar-combo");
        iterationSelector.setMaxWidth(360);
        iterationSelector.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer idx) {
                return formatIterationLabel(idx);
            }

            @Override
            public Integer fromString(String string) {
                return null;
            }
        });
        prevIterationButton.setOnAction(event -> selectIterationDelta(-1));
        nextIterationButton.setOnAction(event -> selectIterationDelta(1));
        iterationSelector.valueProperty().addListener((obs, oldV, newV) -> {
            if (!syncingIteration && newV != null) {
                selectIterationIndex(newV, true);
            }
        });
        Region iterSpacer = new Region();
        HBox.setHgrow(iterSpacer, Priority.ALWAYS);
        iterationBar.getChildren().addAll(iterationStatus, iterSpacer, prevIterationButton, iterationSelector,
                nextIterationButton);
        iterationBar.setAlignment(Pos.CENTER_LEFT);
        iterationBar.setPadding(new Insets(6, 12, 6, 12));
        iterationBar.getStyleClass().add("dataset-bar");
        iterationBar.setVisible(false);
        iterationBar.setManaged(false);

        dataTab.setContent(dataPane);
        views = tabs(diagramTab, listTab, dataTab);
        views.setMinWidth(0);
        viewsContainer = new VBox(iterationBar, views);
        viewsContainer.setMinSize(0, 0);
        viewsContainer.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        VBox.setVgrow(views, Priority.ALWAYS);
        horizontalHost = new StackPane(viewsContainer);
        horizontalHost.setMinSize(0, 0);
        views.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
            if (oldValue == dataTab && newValue != dataTab) {
                dataPane.flush();
            }
            diagramShown = newValue == diagramTab;
            dataShown = newValue == dataTab;
            dock();
            applySplit();
            if (diagramShown) {
                diagram.refit();
                Platform.runLater(diagram::requestFocus);
            } else if (dataShown && current != null) {
                dataPane.show(current, isRunning());
            }
        });
        buildLogPanel();
        verticalHost = new StackPane();
        verticalHost.setMinSize(0, 0);
        syncVertical();
        horizontalHost.widthProperty().addListener((obs, oldValue, newValue) -> {
            if (splitPending && newValue.doubleValue() > 200) {
                splitPending = false;
                applySplit();
            }
        });
        applySplit();
        setTop(bar);
        setCenter(verticalHost);

        policy.valueProperty().addListener((obs, oldValue, newValue) -> {
            if (!loading && current != null && newValue != null) {
                commit(ScenarioEdit.withOnFailure(current, CONTINUE.equals(newValue) ? OnFailure.CONTINUE
                        : OnFailure.STOP), false);
            }
        });
        setupAddStepMenu();
        addStep.setOnShowing(event -> fillAddMenu());
        addStep.setOnShown(event -> Platform.runLater(addStepSearch::requestFocus));
        run.setOnAction(event -> startRun());
        stop.setOnAction(event -> cancelRun());
        list.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) {
                selectedEdgeId = null;
                inspectSelected();
                Platform.runLater(inspector::focusName);
            }
        });
        refreshRunState();
        diagram.syncLog(logShown);
    }

    private void cancelRun() {
        RunView view = viewOf(current);
        if (view != null && view.token != null) {
            view.token.cancel();
        }
    }

    private void showLog(boolean shown) {
        diagram.syncLog(shown);
        if (logShown == shown) {
            return;
        }
        logShown = shown;
        syncVertical();
        if (shown) {
            applySplit();
        }
    }

    private void syncVertical() {
        if (logShown) {
            if (vertical == null) {
                verticalHost.getChildren().clear();
                vertical = new SplitPane(horizontalHost, logPanel);
                vertical.setOrientation(Orientation.VERTICAL);
                vertical.getStyleClass().add("editor-split");
                vertical.setMinSize(0, 0);
                verticalHost.getChildren().setAll(vertical);
            }
        } else {
            if (vertical != null) {
                vertical.getItems().clear();
                vertical = null;
            }
            if (verticalHost.getChildren().size() != 1 || verticalHost.getChildren().get(0) != horizontalHost) {
                verticalHost.getChildren().setAll(horizontalHost);
            }
            horizontalHost.requestLayout();
            verticalHost.requestLayout();
        }
    }

    private void removeInspectorFromHorizontal() {
        if (horizontal != null) {
            horizontal.getItems().clear();
            horizontal = null;
        }
        if (horizontalHost.getChildren().size() != 1 || horizontalHost.getChildren().get(0) != viewsContainer) {
            horizontalHost.getChildren().setAll(viewsContainer);
        }
        viewsContainer.requestLayout();
        horizontalHost.requestLayout();
    }

    private void dock() {
        if (diagramShown) {
            removeInspectorFromHorizontal();
            syncFloat(floatOpen);
        } else if (dataShown) {
            syncFloat(false);
            stepFloat.detach();
            removeInspectorFromHorizontal();
        } else {
            syncFloat(false);
            stepFloat.detach();
            if (horizontal == null) {
                horizontalHost.getChildren().clear();
                inspector.setManaged(true);
                inspector.setVisible(true);
                horizontal = new SplitPane(viewsContainer, inspector);
                horizontal.getStyleClass().add("main-split");
                horizontal.setMinSize(0, 0);
                horizontalHost.getChildren().setAll(horizontal);
            }
        }
    }

    private void syncFloat(boolean open) {
        boolean shown = open && diagramShown;
        if (shown) {
            removeInspectorFromHorizontal();
            stepFloat.attach();
            stepFloat.setOpen(true);
            if (diagramSplit == null) {
                diagramHost.getChildren().clear();
                diagramSplit = new SplitPane(diagram, stepFloat);
                diagramSplit.setMinSize(0, 0);
                diagramSplit.getStyleClass().add("main-split");
                diagramHost.getChildren().setAll(diagramSplit);
            } else if (!diagramSplit.getItems().contains(stepFloat)) {
                diagramSplit.getItems().setAll(diagram, stepFloat);
            }
            applyFloatSplit();
        } else {
            ++floatSplitGen;
            adjustingFloatSplit = false;
            if (diagramSplit != null) {
                diagramSplit.getItems().clear();
                diagramSplit = null;
            }
            stepFloat.setOpen(false);
            stepFloat.detach();
            if (diagramHost.getChildren().size() != 1 || diagramHost.getChildren().get(0) != diagram) {
                diagramHost.getChildren().setAll(diagram);
            }
            diagram.requestLayout();
            diagramHost.requestLayout();
            Platform.runLater(() -> {
                if ((!floatOpen || !diagramShown) && diagramSplit == null) {
                    diagram.requestLayout();
                    diagramHost.requestLayout();
                    if (diagramHost.getScene() != null && diagramHost.getWidth() > 0
                            && Math.abs(diagram.getWidth() - diagramHost.getWidth()) > 1.0) {
                        diagramHost.applyCss();
                        diagramHost.layout();
                    }
                }
            });
        }
        diagram.setRightInset(0);
    }

    private void applyFloatSplit() {
        if (diagramSplit == null) {
            return;
        }
        long gen = ++floatSplitGen;
        double initialWidth = diagramSplit.getWidth() > 0 ? diagramSplit.getWidth() : diagramHost.getWidth();
        double pos = StepFloat.dividerPosition(initialWidth, floatWidth);
        adjustingFloatSplit = true;
        diagramSplit.setDividerPositions(pos);
        Platform.runLater(() -> finishFloatSplit(gen, 0));
    }

    private void finishFloatSplit(long gen, int attempt) {
        if (gen != floatSplitGen) {
            return;
        }
        if (!floatOpen || !diagramShown || diagramSplit == null || !diagramSplit.getItems().contains(stepFloat)) {
            adjustingFloatSplit = false;
            return;
        }
        double hostWidth = diagramSplit.getWidth() > 0 ? diagramSplit.getWidth() : diagramHost.getWidth();
        if (hostWidth <= 0 && attempt < 4) {
            Platform.runLater(() -> finishFloatSplit(gen, attempt + 1));
            return;
        }
        if (hostWidth > 0) {
            diagramSplit.setDividerPositions(StepFloat.dividerPosition(hostWidth, floatWidth));
        }
        adjustingFloatSplit = false;
    }

    private void openFloat() {
        if (!diagramShown) {
            return;
        }
        if (selectedEdgeId == null && inspector.step() == null && list.getSelectionModel().getSelectedItem() != null) {
            inspectSelected();
        }
        floatOpen = true;
        syncFloat(true);
        if (selectedEdgeId == null) {
            Platform.runLater(() -> {
                if (floatOpen && diagramShown && selectedEdgeId == null) {
                    inspector.focusName();
                }
            });
        }
    }

    private void closeFloat() {
        floatOpen = false;
        syncFloat(false);
        diagram.requestFocus();
    }

    private void applySplit() {
        Platform.runLater(() -> {
            if (!diagramShown && horizontal != null) {
                horizontal.setDividerPositions(LIST_SPLIT);
            }
            if (logShown && vertical != null) {
                vertical.setDividerPositions(LOG_SPLIT);
            }
        });
    }

    private ScenarioHistory history() {
        return histories.computeIfAbsent(current.id(), key -> new ScenarioHistory());
    }

    private void undo() {
        if (current != null) {
            history().undo(current).ifPresent(this::restore);
        }
    }

    private void redo() {
        if (current != null) {
            history().redo(current).ifPresent(this::restore);
        }
    }

    private void restore(ScenarioItem snapshot) {
        cachedDatasetConfig = null;
        cachedDatasetColumns = List.of();
        commit(ScenarioEdit.withContent(current, snapshot), true, false);
        if (current != null) {
            dataPane.show(current, isRunning());
            dataPane.updateDatasetColumns(datasetColumns(current));
        }
        refreshScope();
        refreshDataButton();
    }

    private VariableUsage.Result usage() {
        try {
            return VariableUsage.analyze(host.project(), host.environmentId(), current, datasetColumns(current));
        } catch (RuntimeException e) {
            return VariableUsage.Result.EMPTY;
        }
    }

    private List<String> datasetColumns(ScenarioItem scenario) {
        if (scenario == null || scenario.dataset() == null || !scenario.dataset().isConfigured()) {
            return List.of();
        }
        DatasetConfig cfg = scenario.dataset();
        if (Objects.equals(cachedDatasetConfig, cfg)) {
            return cachedDatasetColumns;
        }
        List<String> cols = List.of();
        try {
            Path path = Path.of(cfg.filePath());
            if (Files.isRegularFile(path)) {
                cols = CsvData.read(path, new DatasetConfig(cfg.filePath(), cfg.delimiter(),
                        cfg.hasHeader(), 0, 0, cfg.stopOnFailure())).columns();
            }
        } catch (IOException | RuntimeException ignored) {
            cols = List.of();
        }
        cachedDatasetConfig = cfg;
        cachedDatasetColumns = cols;
        return cols;
    }

    private static Region barIcon(String... classes) {
        Region icon = new Region();
        icon.getStyleClass().add("icon");
        icon.getStyleClass().addAll(classes);
        return icon;
    }

    private static Region barSeparator() {
        Region separator = new Region();
        separator.getStyleClass().add("scenario-bar-sep");
        separator.setMinWidth(1);
        separator.setPrefWidth(1);
        separator.setMaxWidth(1);
        separator.setMinHeight(18);
        separator.setPrefHeight(18);
        separator.setMaxHeight(18);
        return separator;
    }

    private void onVariablesEdited(List<Variable> nextVars) {
        if (current == null || isRunning()) {
            return;
        }
        commit(ScenarioEdit.withVariables(current, nextVars), false);
        diagram.setUsage(usage());
        refreshScope();
        refreshDataButton();
        list.refresh();
    }

    private void onDatasetEdited(DatasetConfig nextConfig) {
        if (current == null || isRunning()) {
            return;
        }
        cachedDatasetConfig = null;
        cachedDatasetColumns = List.of();
        commit(ScenarioEdit.withDataset(current, nextConfig), false);
        List<String> cols = datasetColumns(current);
        dataPane.updateDatasetColumns(cols);
        diagram.setUsage(usage());
        refreshScope();
        refreshDataButton();
        list.refresh();
    }

    private boolean isRunning() {
        RunView view = viewOf(current);
        return view != null && view.running;
    }

    private void refreshDataButton() {
        int varCount = 0;
        if (current != null && current.variables() != null) {
            for (Variable variable : current.variables()) {
                if (variable.enabled() && variable.key() != null && !variable.key().isBlank()) {
                    varCount++;
                }
            }
        }
        DatasetConfig cfg = current == null ? null : current.dataset();
        boolean hasDataset = cfg != null && cfg.isConfigured();
        List<String> badges = new ArrayList<>();
        if (varCount > 0) {
            badges.add(varCount + (varCount == 1 ? " var" : " vars"));
        }
        if (hasDataset) {
            String fileName;
            try {
                Path path = Path.of(cfg.filePath());
                fileName = path.getFileName() == null ? cfg.filePath() : path.getFileName().toString();
            } catch (InvalidPathException ignored) {
                fileName = cfg.filePath();
            }
            badges.add(fileName);
        }
        String labelText = badges.isEmpty() ? "Data" : "Data (" + String.join(" · ", badges) + ")";
        dataTabLabel.setText(labelText);
        if (badges.isEmpty()) {
            dataTab.setTooltip(new Tooltip("Scenario variables and CSV / TSV dataset settings"));
            return;
        }
        List<String> tipLines = new ArrayList<>();
        if (varCount > 0) {
            tipLines.add("Scenario variables: " + varCount + " enabled");
        }
        if (hasDataset) {
            List<String> cols = datasetColumns(current);
            String colText = cols.isEmpty() ? "File not found or empty" : "Columns: " + String.join(", ", cols);
            tipLines.add("Dataset: " + cfg.filePath());
            tipLines.add(colText);
        }
        dataTab.setTooltip(new Tooltip(String.join("\n", tipLines)));
    }

    public void show(ScenarioItem scenario) {
        boolean same = current != null && current.id().equals(scenario.id());
        if (same && current.equals(scenario)) {
            list.refresh();
            diagram.setUsage(usage());
            return;
        }
        String keep = same ? selectedId() : null;
        if (!same) {
            dataPane.flush();
            selectedEdgeId = null;
            shownScenario = null;
            cachedDatasetConfig = null;
            cachedDatasetColumns = List.of();
        }
        current = scenario;
        restoreLastRun();
        if (!same) {
            applySplit();
        }
        loading = true;
        title.setText(scenario.name());
        titleTip.setText(scenario.name());
        policy.setValue(scenario.onFailure() == OnFailure.CONTINUE ? CONTINUE : STOP);
        loading = false;
        syncing = true;
        items.setAll(scenario.steps());
        selectById(keep);
        syncing = false;
        inspectSelected();
        diagram.show(scenario, selectedId(), selectedEdgeId, !same, usage());
        dataPane.show(scenario, isRunning());
        dataPane.updateDatasetColumns(datasetColumns(scenario));
        refreshDataButton();
        refreshIterationBar();
        refreshRunState();
        refreshLog();
        if (!same) {
            refreshHistory();
        }
    }

    private void onStepEdited(Step step) {
        if (current == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withStep(current, step);
        if (next == current) {
            return;
        }
        history().record(current, "step:" + step.id(), System.currentTimeMillis());
        current = next;
        syncing = true;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(step.id())) {
                items.set(i, step);
                list.getSelectionModel().select(i);
                break;
            }
        }
        syncing = false;
        diagram.show(current, selectedId(), selectedEdgeId, false, usage());
        host.save(next);
        refreshDataButton();
        refreshRunState();
    }

    private void onEdgeEdited(Edge edge) {
        if (current == null || edge == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withEdge(current, edge);
        if (next == current) {
            return;
        }
        history().record(current, "edge:" + edge.id(), System.currentTimeMillis());
        current = next;
        diagram.show(current, selectedId(), selectedEdgeId, false, usage());
        host.save(next);
        refreshRunState();
    }

    private boolean canBranch(String fromStepId, String toStepId) {
        if (current == null || fromStepId == null || toStepId == null) {
            return false;
        }
        Step source = stepById(fromStepId);
        return source != null && !source.isEnd();
    }

    private boolean isLoopTarget(String fromStepId, String toStepId) {
        if (current == null || fromStepId == null || toStepId == null) {
            return false;
        }
        if (fromStepId.equals(toStepId)) {
            return true;
        }
        ScenarioItem materialized = ScenarioEdit.withMaterializedEdges(current);
        return ScenarioGraph.bestEffortAncestors(materialized, fromStepId).contains(toStepId);
    }

    private void addBranch(String fromStepId, String toStepId) {
        if (!canBranch(fromStepId, toStepId)) {
            return;
        }
        boolean loop = isLoopTarget(fromStepId, toStepId);
        ScenarioItem next = ScenarioEdit.withMaterializedEdges(current);
        List<Edge> outgoing = outgoingEdges(next, fromStepId);
        Edge created;
        if (outgoing.isEmpty()) {
            created = loop
                    ? Edge.loop(fromStepId, toStepId, EdgeCondition.ALWAYS, "", Edge.DEFAULT_LOOP_ITERATIONS, 0)
                    : Edge.of(fromStepId, toStepId, EdgeCondition.ALWAYS, "");
            next = ScenarioEdit.withEdge(next, created);
        } else if (outgoing.size() == 1 && outgoing.get(0).condition().isUnconditional()) {
            Edge existing = outgoing.get(0);
            next = ScenarioEdit.withEdge(next,
                    new Edge(existing.id(), existing.from(), existing.to(), EdgeCondition.ELSE, existing.label(),
                            existing.maxIterations(), existing.delayMillis()));
            EdgeCondition defaultCond = loop
                    ? EdgeCondition.all(BranchRule.stepFailed())
                    : EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200"));
            created = loop
                    ? Edge.loop(fromStepId, toStepId, defaultCond, "", Edge.DEFAULT_LOOP_ITERATIONS, 0)
                    : Edge.of(fromStepId, toStepId, defaultCond, "");
            next = ScenarioEdit.withEdge(next, created);
            next = ScenarioEdit.withMovedEdge(next, fromStepId, created.id(), 0);
        } else {
            int elseIndex = -1;
            for (int i = 0; i < outgoing.size(); i++) {
                if (outgoing.get(i).condition().isElse()) {
                    elseIndex = i;
                    break;
                }
            }
            if (elseIndex < 0 && !loop) {
                created = Edge.of(fromStepId, toStepId, EdgeCondition.ELSE, "");
                next = ScenarioEdit.withEdge(next, created);
            } else {
                EdgeCondition defaultCond = loop
                        ? EdgeCondition.all(BranchRule.stepFailed())
                        : EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200"));
                created = loop
                        ? Edge.loop(fromStepId, toStepId, defaultCond, "", Edge.DEFAULT_LOOP_ITERATIONS, 0)
                        : Edge.of(fromStepId, toStepId, defaultCond, "");
                next = ScenarioEdit.withEdge(next, created);
                if (elseIndex >= 0) {
                    next = ScenarioEdit.withMovedEdge(next, fromStepId, created.id(), elseIndex);
                }
            }
        }
        selectedEdgeId = created.id();
        commit(next, true);
        if (diagramShown && !floatOpen) {
            openFloat();
        }
    }

    private void removeEdge(String edgeId) {
        if (current == null || edgeId == null || edgeId.isBlank()) {
            return;
        }
        String fromId = null;
        for (Edge edge : current.edges()) {
            if (edge.id().equals(edgeId)) {
                fromId = edge.from();
                break;
            }
        }
        ScenarioItem next = ScenarioEdit.withoutEdge(current, edgeId);
        if (next == current) {
            return;
        }
        if (fromId != null) {
            List<Edge> remaining = outgoingEdges(next, fromId);
            if (remaining.size() == 1 && remaining.get(0).condition().isElse() && remaining.get(0).label().isBlank()) {
                Edge only = remaining.get(0);
                next = ScenarioEdit.withEdge(next,
                        new Edge(only.id(), only.from(), only.to(), EdgeCondition.ALWAYS, "",
                                only.maxIterations(), only.delayMillis()));
            }
        }
        if (edgeId.equals(selectedEdgeId)) {
            selectedEdgeId = null;
        }
        commit(next, true);
        if (fromId != null) {
            selectStep(fromId);
        }
    }

    private void moveEdge(String fromStepId, String edgeId, int targetRelativeIndex) {
        if (current == null || fromStepId == null || edgeId == null) {
            return;
        }
        commit(ScenarioEdit.withMovedEdge(current, fromStepId, edgeId, targetRelativeIndex), true);
    }

    private static List<Edge> outgoingEdges(ScenarioItem scenario, String fromStepId) {
        List<Edge> out = new ArrayList<>();
        if (scenario == null || fromStepId == null) {
            return out;
        }
        for (Edge edge : scenario.edges()) {
            if (edge.from().equals(fromStepId)) {
                out.add(edge);
            }
        }
        return out;
    }

    private void commit(ScenarioItem next, boolean rebuild) {
        commit(next, rebuild, true);
    }

    private void commit(ScenarioItem next, boolean rebuild, boolean record) {
        if (next == current) {
            return;
        }
        String keep = selectedId();
        if (record) {
            history().record(current, null, System.currentTimeMillis());
        }
        current = next;
        if (rebuild) {
            syncing = true;
            items.setAll(next.steps());
            selectById(keep);
            syncing = false;
            inspectSelected();
            diagram.show(next, selectedId(), selectedEdgeId, false, usage());
        }
        host.save(next);
        refreshRunState();
    }

    private void append(String requestId) {
        if (current == null) {
            return;
        }
        selectedEdgeId = null;
        ScenarioItem next = ScenarioEdit.withAppended(current, host.project(), requestId, "");
        commit(next, true);
        selectStep(next.steps().get(next.steps().size() - 1).id());
    }

    private void addEndBranch(String fromStepId, Step.EndOutcome outcome) {
        if (current == null || fromStepId == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withEndBranch(current, fromStepId, outcome);
        if (next == current) {
            return;
        }
        selectedEdgeId = null;
        commit(next, true);
        selectStep(next.steps().get(next.steps().size() - 1).id());
    }

    private void removeGroundOf(String fromStepId) {
        if (current == null || fromStepId == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withoutGroundOf(current, fromStepId);
        if (next == current) {
            return;
        }
        selectedEdgeId = null;
        commit(next, true);
    }

    private void setEndOutcome(String stepId, Step.EndOutcome outcome) {
        if (current == null || stepId == null || outcome == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withEndOutcome(current, stepId, outcome);
        if (next == current) {
            return;
        }
        commit(next, true);
        selectStep(stepId);
    }

    private void setEndMessage(String stepId, String message) {
        if (current == null || stepId == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withEndMessage(current, stepId, message);
        if (next == current) {
            return;
        }
        commit(next, true);
        selectStep(stepId);
    }

    private void addElseBranch(String fromStepId, String toStepId) {
        if (current == null || fromStepId == null || toStepId == null) {
            return;
        }
        ScenarioItem next = ScenarioEdit.withElseEdge(current, fromStepId, toStepId);
        if (next == current) {
            return;
        }
        commit(next, true);
    }

    private void insertAt(String requestId, int index, Double x, Double y) {
        if (current == null) {
            return;
        }
        selectedEdgeId = null;
        int targetIndex = Math.max(0, Math.min(index, current.steps().size()));
        ScenarioItem next = ScenarioEdit.withInserted(current, host.project(), requestId, "", targetIndex);
        String addedId = next.steps().get(targetIndex).id();
        if (x != null && y != null) {
            next = ScenarioEdit.withStepPosition(next, addedId, x, y);
        }
        commit(next, true);
        selectStep(addedId);
    }

    private Optional<RequestItem> droppedRequest(Dragboard board) {
        Project project = host.project();
        if (project == null || !board.hasString()) {
            return Optional.empty();
        }
        return project.findItem(board.getString()).filter(RequestItem.class::isInstance).map(RequestItem.class::cast);
    }

    private void setupAddStepMenu() {
        Region searchIcon = barIcon("icon-search", "icon-sm", "icon-muted");
        addStepSearch.setPromptText("Search requests...");
        addStepSearch.getStyleClass().add("tree-search-field");
        addStepSearch.setMinWidth(0);
        HBox.setHgrow(addStepSearch, Priority.ALWAYS);

        addStepClear.setGraphic(barIcon("icon-close", "icon-sm"));
        addStepClear.getStyleClass().addAll("icon-button", "icon-button-sm", "tree-search-clear");
        addStepClear.setFocusTraversable(false);
        addStepClear.setVisible(false);
        addStepClear.setManaged(false);
        addStepClear.setOnAction(event -> {
            addStepSearch.clear();
            addStepSearch.requestFocus();
        });

        HBox searchBar = new HBox(4, searchIcon, addStepSearch, addStepClear);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.getStyleClass().add("tree-search-bar");
        addStepSearch.focusedProperty().addListener((obs, oldV, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                if (!searchBar.getStyleClass().contains("tree-search-bar-focused")) {
                    searchBar.getStyleClass().add("tree-search-bar-focused");
                }
            } else {
                searchBar.getStyleClass().remove("tree-search-bar-focused");
            }
        });

        addStepCount.getStyleClass().add("add-step-count");
        addStepCount.setMinWidth(Region.USE_PREF_SIZE);
        HBox header = new HBox(6, searchBar, addStepCount);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("add-step-header");
        HBox.setHgrow(searchBar, Priority.ALWAYS);

        addStepList.getStyleClass().add("add-step-list");
        addStepList.setMinWidth(0);
        addStepList.setPrefWidth(340);
        addStepList.setMaxHeight(280);
        addStepList.setCellFactory(view -> {
            ListCell<ScenarioEdit.RequestRef> cell = new ListCell<>() {
                private final Label badge = new Label();
                private final Label label = new Label();
                private final HBox row = new HBox(8, badge, label);
                private final Tooltip tip = new Tooltip();

                {
                    badge.getStyleClass().add("method-badge");
                    badge.setMinWidth(Region.USE_PREF_SIZE);
                    label.getStyleClass().add("add-step-item-label");
                    label.setMinWidth(0);
                    label.setMaxWidth(Double.MAX_VALUE);
                    HBox.setHgrow(label, Priority.ALWAYS);
                    row.setAlignment(Pos.CENTER_LEFT);
                }

                @Override
                protected void updateItem(ScenarioEdit.RequestRef ref, boolean empty) {
                    super.updateItem(ref, empty);
                    if (empty || ref == null) {
                        setGraphic(null);
                        setText(null);
                        setTooltip(null);
                        return;
                    }
                    String method = ref.method().name();
                    badge.getStyleClass().removeIf(s -> s.startsWith("method-") && !s.equals("method-badge"));
                    badge.getStyleClass().add("method-" + method.toLowerCase(Locale.ROOT));
                    badge.setText(method);
                    label.setText(ref.label());
                    tip.setText(method + "  " + ref.label());
                    setTooltip(tip);
                    setGraphic(row);
                    setText(null);
                }
            };
            cell.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && !cell.isEmpty() && cell.getItem() != null) {
                    chooseAddStep(cell.getItem());
                    event.consume();
                }
            });
            return cell;
        });

        addStepSearch.textProperty().addListener((obs, oldV, text) -> {
            boolean hasText = text != null && !text.isEmpty();
            addStepClear.setVisible(hasText);
            addStepClear.setManaged(hasText);
            applyAddStepFilter(text);
        });

        addStepSearch.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) {
                moveAddStepSelection(1);
                event.consume();
            } else if (event.getCode() == KeyCode.UP) {
                moveAddStepSelection(-1);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                ScenarioEdit.RequestRef selected = addStepList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    chooseAddStep(selected);
                }
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                addStep.hide();
                event.consume();
            }
        });

        addStepList.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                ScenarioEdit.RequestRef selected = addStepList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    chooseAddStep(selected);
                }
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                addStep.hide();
                event.consume();
            }
        });

        VBox content = new VBox(header, addStepList);
        content.getStyleClass().add("add-step-menu");
        content.setPrefWidth(348);

        CustomMenuItem menuItem = new CustomMenuItem(content, false);
        menuItem.getStyleClass().add("add-step-menu-item");
        addStep.getItems().setAll(menuItem);
    }

    private void moveAddStepSelection(int delta) {
        int size = addStepItems.size();
        if (size == 0) {
            return;
        }
        int currentIndex = addStepList.getSelectionModel().getSelectedIndex();
        int next = currentIndex < 0 ? 0 : Math.max(0, Math.min(size - 1, currentIndex + delta));
        addStepList.getSelectionModel().select(next);
        addStepList.scrollTo(next);
    }

    private void chooseAddStep(ScenarioEdit.RequestRef ref) {
        addStep.hide();
        append(ref.id());
    }

    private void fillAddMenu() {
        Project project = host.project();
        allRequests = project == null ? List.of() : ScenarioEdit.requests(project);
        int visibleRows = allRequests.isEmpty() ? 1 : Math.min(allRequests.size(), 8);
        addStepList.setPrefHeight(allRequests.isEmpty() ? 64 : Math.min(280, visibleRows * 34 + 8));
        if (!addStepSearch.getText().isEmpty()) {
            addStepSearch.clear();
        } else {
            applyAddStepFilter("");
        }
    }

    private void applyAddStepFilter(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        List<ScenarioEdit.RequestRef> filtered = new ArrayList<>();
        for (ScenarioEdit.RequestRef ref : allRequests) {
            if (query.isEmpty()) {
                filtered.add(ref);
                continue;
            }
            String method = ref.method().name().toLowerCase(Locale.ROOT);
            String label = ref.label().toLowerCase(Locale.ROOT);
            if (label.contains(query) || method.contains(query) || (method + " " + label).contains(query)) {
                filtered.add(ref);
            }
        }
        addStepItems.setAll(filtered);
        if (allRequests.isEmpty()) {
            addStepList.setPlaceholder(new Label("No requests in this project"));
            addStepCount.setText("");
        } else if (filtered.isEmpty()) {
            addStepList.setPlaceholder(new Label("No matching requests"));
            addStepCount.setText("0/" + allRequests.size());
        } else {
            addStepCount.setText(query.isEmpty() ? String.valueOf(allRequests.size())
                    : filtered.size() + "/" + allRequests.size());
            addStepList.getSelectionModel().select(0);
            addStepList.scrollTo(0);
        }
    }

    public void refreshScope() {
        Project project = host.project();
        if (current == null || project == null) {
            VariableScope.update(null);
            return;
        }
        Edge edge = selectedEdge();
        if (edge != null) {
            Step from = stepById(edge.from());
            if (from == null) {
                VariableScope.update(null);
                return;
            }
            try {
                List<String> cols = datasetColumns(current);
                List<String> dsVars = cols.isEmpty() ? List.of() : CsvData.variableNames(cols);
                VariableScope.update(ScenarioScope.afterStep(project, host.environmentId(), current, from, cols),
                        dsVars);
            } catch (RuntimeException error) {
                VariableScope.update(null);
            }
            return;
        }
        Step selected = list.getSelectionModel().getSelectedItem();
        if (selected == null) {
            VariableScope.update(null);
            return;
        }
        try {
            List<String> cols = datasetColumns(current);
            List<String> dsVars = cols.isEmpty() ? List.of() : CsvData.variableNames(cols);
            VariableScope.update(ScenarioScope.forStep(project, host.environmentId(), current, selected, cols),
                    dsVars);
        } catch (RuntimeException error) {
            VariableScope.update(null);
        }
    }

    private void selectStep(String stepId) {
        selectedEdgeId = null;
        syncing = true;
        selectById(stepId);
        syncing = false;
        inspectSelected();
    }

    private void selectEdge(String edgeId) {
        selectedEdgeId = edgeId;
        inspectSelected();
    }

    private Edge selectedEdge() {
        if (current == null || selectedEdgeId == null) {
            return null;
        }
        for (Edge edge : current.edges()) {
            if (edge.id().equals(selectedEdgeId)) {
                return edge;
            }
        }
        return null;
    }

    private Step stepById(String stepId) {
        if (current == null || stepId == null) {
            return null;
        }
        for (Step step : current.steps()) {
            if (step.id().equals(stepId)) {
                return step;
            }
        }
        return null;
    }

    private void inspectSelected() {
        Edge edge = selectedEdge();
        if (edge == null && selectedEdgeId != null) {
            selectedEdgeId = null;
        }
        Step selected = list.getSelectionModel().getSelectedItem();
        diagram.select(selected == null ? null : selected.id(), selectedEdgeId);
        refreshScope();
        if (edge != null) {
            stepFloat.setTitle("Branch condition");
            if (!edge.equals(inspector.edge()) || current != shownScenario) {
                inspector.showEdge(edge, current, usage());
                shownScenario = current;
            }
            return;
        }
        stepFloat.setTitle("Step settings");
        if (selected != null && selected.equals(inspector.step()) && inspector.edge() == null
                && current == shownScenario) {
            return;
        }
        if (selected == null) {
            inspector.show(null, "", null, null, current, usage());
            shownScenario = current;
            return;
        }
        inspector.show(selected, requestLabel(selected), request(selected.requestId()).orElse(null),
                passesOf(selected.id()), inspectedResult(selected.id()), current, usage());
        shownScenario = current;
    }

    private String requestLabel(Step step) {
        if (step.isEnd()) {
            return RunLog.label(step);
        }
        return request(step.requestId()).map(RequestItem::name).orElse("missing request");
    }

    private Optional<RequestItem> request(String requestId) {
        Project project = host.project();
        if (project == null) {
            return Optional.empty();
        }
        return project.findItem(requestId).filter(RequestItem.class::isInstance).map(RequestItem.class::cast);
    }

    private String selectedId() {
        Step selected = list.getSelectionModel().getSelectedItem();
        return selected == null ? null : selected.id();
    }

    private void selectById(String stepId) {
        if (stepId != null) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id().equals(stepId)) {
                    list.getSelectionModel().select(i);
                    return;
                }
            }
        }
        if (!items.isEmpty()) {
            list.getSelectionModel().select(0);
        } else {
            list.getSelectionModel().clearSelection();
        }
    }

    private static List<RunRecord> persist(RunStore store, ScenarioItem scenario, String environmentName,
                                           long startedAt, ScenarioResult result, Map<String, String> labels,
                                           boolean mocked) {
        try {
            return store.add(scenario.id(), RunRecords.of(scenario, environmentName, startedAt, result,
                    step -> labels.getOrDefault(step.id(), RunLog.label(step)), mocked));
        } catch (RuntimeException error) {
            return null;
        }
    }

    private Map<String, String> stepLabels(ScenarioItem scenario) {
        Map<String, String> labels = new HashMap<>();
        for (Step step : scenario.steps()) {
            labels.put(step.id(), step.name().isBlank()
                    ? request(step.requestId()).map(RequestItem::name).orElse(RunLog.label(step))
                    : step.name());
        }
        return labels;
    }

    private List<RunRecord> savedRuns(ScenarioItem scenario) {
        List<RunRecord> known = saved.get(scenario.id());
        if (known != null) {
            return known;
        }
        RunStore store = host.runStore();
        List<RunRecord> loaded = store.load(scenario.id());
        if (store != RunStore.NONE) {
            saved.put(scenario.id(), loaded);
        }
        return loaded;
    }

    private void restoreLastRun() {
        if (current == null || runs.containsKey(current.id())) {
            return;
        }
        List<RunRecord> recorded = savedRuns(current);
        if (!recorded.isEmpty()) {
            runs.put(current.id(), viewFrom(recorded.get(0)));
        }
    }

    private RunView viewFrom(RunRecord run) {
        RunView view = new RunView();
        view.log.append("Saved run from ").append(RunRecords.when(run, ZoneId.systemDefault())).append('\n')
                .append(run.log());
        for (RunStep step : run.steps()) {
            view.states.put(step.stepId(), RunRecords.stepState(step));
            view.recorded.put(step.stepId(), step);
        }
        view.summary = RunRecords.label(run, ZoneId.systemDefault());
        return view;
    }

    private RunStep recordedOf(String stepId) {
        RunView view = viewOf(current);
        return view == null ? null : view.recorded.get(stepId);
    }

    private StepResult inspectedResult(String stepId) {
        StepResult result = resultOf(stepId);
        if (result != null) {
            return result;
        }
        RunStep recorded = recordedOf(stepId);
        if (recorded == null || current == null) {
            return null;
        }
        for (Step step : current.steps()) {
            if (step.id().equals(stepId)) {
                return new StepResult(step, RunRecords.stepState(recorded), recorded.message(), recorded.millis(),
                        null, null, null);
            }
        }
        return null;
    }

    private static Tab tab(String text) {
        Tab tab = new Tab();
        tab.setGraphic(new Label(text));
        tab.setClosable(false);
        return tab;
    }

    private static TabPane tabs(Tab... items) {
        TabPane pane = new TabPane(items);
        pane.getStyleClass().addAll("request-tabs", "scenario-subtabs");
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        return pane;
    }

    private StackPane buildLogPanel() {
        logTab.setContent(log);
        historyTab.setContent(historyPane);
        logTabs = tabs(logTab, historyTab);
        clearHistoryButton.getStyleClass().add("link-button");
        clearHistoryButton.setOnAction(event -> clearHistory());
        clearHistoryButton.setVisible(false);
        StackPane.setAlignment(clearHistoryButton, Pos.TOP_RIGHT);
        StackPane.setMargin(clearHistoryButton, new Insets(0, 8, 0, 0));
        logPanel = new StackPane(logTabs, clearHistoryButton);
        logPanel.setMinHeight(110);
        logTabs.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
            boolean history = newValue == historyTab;
            clearHistoryButton.setVisible(history);
            if (history) {
                refreshHistory();
            }
        });
        return logPanel;
    }

    private void refreshHistory() {
        historyPane.show(current == null ? List.of() : savedRuns(current));
    }

    private void openRun(RunRecord run) {
        RunView existing = viewOf(current);
        if (current == null || existing != null && existing.running) {
            return;
        }
        runs.put(current.id(), viewFrom(run));
        update(current);
    }

    private void clearHistory() {
        RunView existing = viewOf(current);
        if (current == null || existing != null && existing.running) {
            return;
        }
        host.runStore().clear(current.id());
        saved.remove(current.id());
        refreshHistory();
    }

    private RunView viewOf(ScenarioItem scenario) {
        return scenario == null ? null : runs.get(scenario.id());
    }

    private IterationView activeIteration(RunView view) {
        if (view == null || !view.datasetMode || view.selectedIteration < 0
                || view.selectedIteration >= view.iterations.size()) {
            return null;
        }
        return view.iterations.get(view.selectedIteration);
    }

    private StepResult resultOf(String stepId) {
        RunView view = viewOf(current);
        if (view == null) {
            return null;
        }
        IterationView iter = activeIteration(view);
        return iter != null ? iter.results.get(stepId) : view.results.get(stepId);
    }

    private List<StepResult> passesOf(String stepId) {
        RunView view = viewOf(current);
        if (view == null) {
            return List.of();
        }
        IterationView iter = activeIteration(view);
        List<StepResult> list = iter != null ? iter.passes.get(stepId) : view.passes.get(stepId);
        return list == null ? List.of() : List.copyOf(list);
    }

    private StepResult.State stateOf(String stepId) {
        RunView view = viewOf(current);
        if (view == null) {
            return null;
        }
        IterationView iter = activeIteration(view);
        return iter != null ? iter.states.get(stepId) : view.states.get(stepId);
    }

    private int edgeCountOf(String edgeId) {
        RunView view = viewOf(current);
        if (view == null || edgeId == null || edgeId.isBlank()) {
            return 0;
        }
        IterationView iter = activeIteration(view);
        Map<String, Integer> map = iter != null ? iter.edgeCounts : view.edgeCounts;
        return map.getOrDefault(edgeId, 0);
    }

    private StepCell.Support support() {
        return new StepCell.Support() {
            @Override
            public Optional<RequestItem> request(String requestId) {
                return ScenarioPane.this.request(requestId);
            }

            @Override
            public StepResult.State state(String stepId) {
                return stateOf(stepId);
            }

            @Override
            public int status(String stepId) {
                StepResult result = resultOf(stepId);
                if (result != null) {
                    return result.status();
                }
                RunStep recorded = recordedOf(stepId);
                return recorded == null ? 0 : recorded.status();
            }

            @Override
            public String detail(String stepId) {
                StepResult result = resultOf(stepId);
                if (result != null) {
                    return StepSummary.describe(result);
                }
                RunStep recorded = recordedOf(stepId);
                return recorded == null ? "" : recorded.detail();
            }

            @Override
            public long millis(String stepId) {
                StepResult result = resultOf(stepId);
                if (result != null) {
                    return result.millis();
                }
                RunStep recorded = recordedOf(stepId);
                return recorded == null ? 0 : recorded.millis();
            }

            @Override
            public void move(String stepId, int index) {
                if (current != null) {
                    commit(ScenarioEdit.withMovedStep(current, stepId, index), true);
                }
            }

            @Override
            public void moveTo(String stepId, double x, double y) {
                if (current != null) {
                    commit(ScenarioEdit.withStepPosition(current, stepId, x, y), true);
                }
            }

            @Override
            public void autoArrange() {
                if (current != null) {
                    commit(ScenarioEdit.withoutStepPositions(current), true);
                }
            }

            @Override
            public void remove(String stepId) {
                if (current != null) {
                    String neighbour = null;
                    List<Step> before = current.steps();
                    for (int i = 0; i < before.size(); i++) {
                        if (before.get(i).id().equals(stepId)) {
                            int next = i + 1 < before.size() ? i + 1 : i - 1;
                            neighbour = next >= 0 ? before.get(next).id() : null;
                        }
                    }
                    selectedEdgeId = null;
                    commit(ScenarioEdit.withoutStep(current, stepId), true);
                    if (neighbour != null) {
                        selectStep(neighbour);
                    }
                }
            }

            @Override
            public List<Step> steps() {
                return current == null ? List.of() : current.steps();
            }

            @Override
            public String takenEdgeId(String stepId) {
                StepResult result = resultOf(stepId);
                return result != null && result.branch() != null ? result.branch().edgeId() : "";
            }

            @Override
            public void addBranch(String fromStepId, String toStepId) {
                ScenarioPane.this.addBranch(fromStepId, toStepId);
            }

            @Override
            public void updateEdge(Edge edge) {
                ScenarioPane.this.onEdgeEdited(edge);
            }

            @Override
            public void removeEdge(String edgeId) {
                ScenarioPane.this.removeEdge(edgeId);
            }

            @Override
            public void moveEdge(String fromStepId, String edgeId, int targetRelativeIndex) {
                ScenarioPane.this.moveEdge(fromStepId, edgeId, targetRelativeIndex);
            }

            @Override
            public boolean canBranch(String fromStepId, String toStepId) {
                return ScenarioPane.this.canBranch(fromStepId, toStepId);
            }

            @Override
            public boolean isLoopTarget(String fromStepId, String toStepId) {
                return ScenarioPane.this.isLoopTarget(fromStepId, toStepId);
            }

            @Override
            public int passCount(String stepId) {
                return passesOf(stepId).size();
            }

            @Override
            public int edgeTakenCount(String edgeId) {
                return edgeCountOf(edgeId);
            }
        };
    }

    private void startRun() {
        if (current == null) {
            return;
        }
        RunView view = runs.computeIfAbsent(current.id(), key -> new RunView());
        if (view.running) {
            return;
        }
        showLog(true);
        logTabs.getSelectionModel().select(logTab);
        view.results.clear();
        view.passes.clear();
        view.states.clear();
        view.edgeCounts.clear();
        view.recorded.clear();
        view.iterations.clear();
        view.selectedIteration = -1;
        view.pinnedIteration = false;
        view.datasetMode = current.dataset() != null && current.dataset().isConfigured();
        view.totalRows = 0;
        view.log.setLength(0);
        view.summary = "";
        view.running = true;
        CancelToken token = new CancelToken();
        view.token = token;
        ScenarioItem scenario = current;
        Project project = host.project();
        String environment = host.environmentId();
        StepSender sender = host.sender(project, environment);
        RequestSettings defaultSettings = host.defaultSettings();
        RunStore store = host.runStore();
        long startedAt = System.currentTimeMillis();
        String environmentName = project == null ? ""
                : project.findEnvironment(environment).map(Environment::name).orElse("");
        boolean mocked = project != null
                && project.findEnvironment(environment).map(Environment::mock).orElse(false);
        Map<String, String> labels = stepLabels(scenario);
        refreshRunState();
        refreshIterationBar();
        refreshLog();
        list.refresh();
        diagram.refresh();
        if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
            DatasetConfig cfg = scenario.dataset();
            pool.execute(() -> {
                try {
                    CsvData.Table table = CsvData.read(Path.of(cfg.filePath()),
                            new DatasetConfig(cfg.filePath(), cfg.delimiter(), cfg.hasHeader(),
                                    0, 0, cfg.stopOnFailure()));
                    if (table.rows().isEmpty()) {
                        Platform.runLater(() -> {
                            view.running = false;
                            view.summary = "CSV dataset has no rows to run";
                            view.log.append(view.summary).append('\n');
                            update(scenario);
                        });
                        return;
                    }
                    new ScenarioRunner(sender, defaultSettings).runDataset(project, environment, scenario, table, token,
                            datasetListener(scenario, view, store, startedAt, environmentName, labels));
                } catch (IOException | RuntimeException error) {
                    Platform.runLater(() -> {
                        view.running = false;
                        view.summary = "Dataset run failed: " + error.getMessage();
                        view.log.append(view.summary).append('\n');
                        update(scenario);
                    });
                }
            });
            return;
        }
        pool.execute(() -> {
            try {
                new ScenarioRunner(sender, defaultSettings).run(project, environment, scenario, token,
                        listener(scenario, view, store, startedAt, environmentName, labels, mocked));
            } catch (RuntimeException error) {
                Platform.runLater(() -> {
                    view.running = false;
                    view.summary = "Run failed: " + error.getMessage();
                    view.log.append(view.summary).append('\n');
                    update(scenario);
                });
            }
        });
    }

    private DatasetListener datasetListener(ScenarioItem scenario, RunView view, RunStore store, long startedAt,
                                            String environmentName, Map<String, String> labels) {
        return new DatasetListener() {
            @Override
            public void onDatasetStarted(int totalRows) {
                Platform.runLater(() -> {
                    view.datasetMode = true;
                    view.totalRows = totalRows;
                    view.log.append("Running dataset (").append(totalRows).append(" rows)...\n");
                    update(scenario);
                });
            }

            @Override
            public void onIterationStarted(int rowNumber, int totalRows, Map<String, String> rowData) {
                Platform.runLater(() -> {
                    IterationView iter = new IterationView(rowNumber, rowData);
                    view.iterations.add(iter);
                    if (!view.pinnedIteration || view.selectedIteration < 0) {
                        view.selectedIteration = view.iterations.size() - 1;
                    }
                    view.log.append("\n=== Row ").append(rowNumber).append("/").append(totalRows);
                    String preview = previewRowData(rowData);
                    if (!preview.isEmpty()) {
                        view.log.append("  (").append(preview).append(")");
                    }
                    view.log.append(" ===\n");
                    update(scenario);
                });
            }

            @Override
            public ScenarioListener iterationListener(int rowNumber, int totalRows, Map<String, String> rowData) {
                return new ScenarioListener() {
                    @Override
                    public void onStarted(List<Step> steps) {
                        Platform.runLater(() -> {
                            IterationView iter = findIteration(view, rowNumber);
                            if (iter != null) {
                                steps.forEach(step -> iter.states.put(step.id(), StepResult.State.PENDING));
                                update(scenario);
                            }
                        });
                    }

                    @Override
                    public void onStepStarted(Step step) {
                        Platform.runLater(() -> {
                            IterationView iter = findIteration(view, rowNumber);
                            if (iter != null) {
                                iter.states.put(step.id(), StepResult.State.RUNNING);
                                update(scenario);
                                followRunningStep(scenario, step, iter);
                            }
                        });
                    }

                    @Override
                    public void onStepFinished(StepResult result) {
                        Platform.runLater(() -> {
                            IterationView iter = findIteration(view, rowNumber);
                            String id = result.step().id();
                            if (iter != null) {
                                recordStepResult(iter.results, iter.passes, iter.states, iter.edgeCounts, result);
                            }
                            RunLog.stepLines(result, labels.getOrDefault(id, RunLog.label(result.step())))
                                    .forEach(line -> view.log.append(line).append('\n'));
                            update(scenario);
                        });
                    }

                    @Override
                    public void onFinished(ScenarioResult result) {
                        Platform.runLater(() -> {
                            IterationView iter = findIteration(view, rowNumber);
                            if (iter != null) {
                                iter.state = result.state();
                                iter.millis = result.millis();
                            }
                            view.log.append(RunLog.summary(result)).append('\n');
                            update(scenario);
                        });
                    }
                };
            }

            @Override
            public void onDatasetFinished(DatasetResult result) {
                String logSnapshot = buildDatasetLogText(result, labels);
                List<RunRecord> persisted = persistDataset(store, scenario, environmentName, startedAt, result, labels,
                        logSnapshot);
                Platform.runLater(() -> {
                    if (persisted != null) {
                        saved.put(scenario.id(), persisted);
                        if (current != null && current.id().equals(scenario.id())) {
                            refreshHistory();
                        }
                    }
                    view.running = false;
                    view.summary = RunLog.datasetSummary(result);
                    view.log.append('\n').append(view.summary).append('\n');
                    update(scenario);
                });
            }
        };
    }

    private ScenarioListener listener(ScenarioItem scenario, RunView view, RunStore store, long startedAt,
                                      String environmentName, Map<String, String> labels, boolean mocked) {
        return new ScenarioListener() {
            @Override
            public void onStarted(List<Step> steps) {
                Platform.runLater(() -> {
                    steps.forEach(step -> view.states.put(step.id(), StepResult.State.PENDING));
                    update(scenario);
                });
            }

            @Override
            public void onStepStarted(Step step) {
                Platform.runLater(() -> {
                    view.states.put(step.id(), StepResult.State.RUNNING);
                    update(scenario);
                    followRunningStep(scenario, step, null);
                });
            }

            @Override
            public void onStepFinished(StepResult result) {
                Platform.runLater(() -> {
                    String id = result.step().id();
                    recordStepResult(view.results, view.passes, view.states, view.edgeCounts, result);
                    RunLog.stepLines(result, labels.getOrDefault(id, RunLog.label(result.step())))
                            .forEach(line -> view.log.append(line).append('\n'));
                    update(scenario);
                });
            }

            @Override
            public void onFinished(ScenarioResult result) {
                List<RunRecord> persisted = persist(store, scenario, environmentName, startedAt, result, labels, mocked);
                Platform.runLater(() -> {
                    if (persisted != null) {
                        saved.put(scenario.id(), persisted);
                        if (current != null && current.id().equals(scenario.id())) {
                            refreshHistory();
                        }
                    }
                    view.running = false;
                    view.summary = RunLog.summary(result);
                    view.log.append(view.summary).append('\n');
                    update(scenario);
                });
            }
        };
    }

    private static void recordStepResult(Map<String, StepResult> results, Map<String, List<StepResult>> passes,
                                         Map<String, StepResult.State> states, Map<String, Integer> edgeCounts,
                                         StepResult result) {
        String id = result.step().id();
        results.put(id, result);
        states.put(id, result.state());
        if (result.state() != StepResult.State.SKIPPED) {
            passes.computeIfAbsent(id, k -> new ArrayList<>()).add(result);
        }
        if (result.branch() != null && result.branch().taken() && !result.branch().edgeId().isBlank()) {
            edgeCounts.merge(result.branch().edgeId(), 1, Integer::sum);
        }
    }

    private static IterationView findIteration(RunView view, int rowNumber) {
        for (int i = view.iterations.size() - 1; i >= 0; i--) {
            if (view.iterations.get(i).rowNumber == rowNumber) {
                return view.iterations.get(i);
            }
        }
        return null;
    }

    private static List<RunRecord> persistDataset(RunStore store, ScenarioItem scenario, String environmentName,
                                                  long startedAt, DatasetResult result, Map<String, String> labels,
                                                  String fullLog) {
        try {
            List<RunStep> steps = new ArrayList<>();
            if (!result.iterations().isEmpty()) {
                ScenarioResult last = result.iterations().get(result.iterations().size() - 1).result();
                if (last != null) {
                    for (StepResult step : last.steps()) {
                        steps.add(new RunStep(step.step().id(), labels.getOrDefault(step.step().id(),
                                RunLog.label(step.step())), step.state().name(), step.status(), step.millis(),
                                step.message(), StepSummary.describe(step)));
                    }
                }
            }
            RunRecord record = new RunRecord(String.valueOf(startedAt), startedAt, scenario.name(), environmentName,
                    result.state().name(), RunLog.datasetSummary(result), result.millis(), steps, fullLog);
            return store.add(scenario.id(), record);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static String buildDatasetLogText(DatasetResult result, Map<String, String> labels) {
        StringBuilder sb = new StringBuilder();
        int total = result.iterations().size();
        for (DatasetResult.IterationResult iter : result.iterations()) {
            sb.append("=== Row ").append(iter.rowNumber()).append("/").append(total);
            String preview = previewRowData(iter.rowData());
            if (!preview.isEmpty()) {
                sb.append("  (").append(preview).append(")");
            }
            sb.append(" ===\n");
            if (iter.result() != null) {
                for (StepResult step : iter.result().steps()) {
                    RunLog.stepLines(step, labels.getOrDefault(step.step().id(), RunLog.label(step.step())))
                            .forEach(line -> sb.append(line).append('\n'));
                }
                sb.append(RunLog.summary(iter.result())).append('\n');
            }
            sb.append('\n');
        }
        sb.append(RunLog.datasetSummary(result)).append('\n');
        return sb.toString();
    }

    private static String previewRowData(Map<String, String> rowData) {
        if (rowData == null || rowData.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> entry : rowData.entrySet()) {
            if (parts.size() >= 3) {
                break;
            }
            String val = entry.getValue() == null ? "" : entry.getValue();
            if (val.length() > 24) {
                val = val.substring(0, 23) + "…";
            }
            parts.add(entry.getKey() + "=" + val);
        }
        return String.join(", ", parts);
    }

    private void selectIterationDelta(int delta) {
        RunView view = viewOf(current);
        if (view == null || view.iterations.isEmpty()) {
            return;
        }
        selectIterationIndex(view.selectedIteration + delta, true);
    }

    private void selectIterationIndex(int index, boolean pin) {
        RunView view = viewOf(current);
        if (view == null || view.iterations.isEmpty()) {
            return;
        }
        int clamped = Math.max(0, Math.min(index, view.iterations.size() - 1));
        view.selectedIteration = clamped;
        if (pin) {
            view.pinnedIteration = true;
        }
        update(current);
    }

    private void refreshIterationBar() {
        RunView view = viewOf(current);
        boolean show = view != null && view.datasetMode;
        iterationBar.setVisible(show);
        iterationBar.setManaged(show);
        if (!show) {
            return;
        }
        long passed = view.iterations.stream()
                .filter(it -> it.state == ScenarioResult.State.PASSED)
                .count();
        long finished = view.iterations.stream().filter(it -> it.state != null).count();
        String statusText;
        if (view.running) {
            statusText = "CSV Run: " + finished + "/" + Math.max(view.totalRows, view.iterations.size())
                    + " rows (" + passed + " passed)";
        } else {
            statusText = "CSV Run: " + passed + "/" + view.iterations.size() + " passed";
        }
        iterationStatus.setText(statusText);

        syncingIteration = true;
        List<Integer> indices = new ArrayList<>(view.iterations.size());
        for (int i = 0; i < view.iterations.size(); i++) {
            indices.add(i);
        }
        iterationSelector.setItems(FXCollections.observableArrayList(indices));
        if (view.selectedIteration >= 0 && view.selectedIteration < view.iterations.size()) {
            iterationSelector.setValue(view.selectedIteration);
        } else {
            iterationSelector.setValue(null);
        }
        syncingIteration = false;
        prevIterationButton.setDisable(view.selectedIteration <= 0);
        nextIterationButton.setDisable(view.selectedIteration < 0
                || view.selectedIteration >= view.iterations.size() - 1);
    }

    private String formatIterationLabel(Integer idx) {
        RunView view = viewOf(current);
        if (view == null || idx == null || idx < 0 || idx >= view.iterations.size()) {
            return "";
        }
        IterationView iter = view.iterations.get(idx);
        String preview = previewRowData(iter.rowData);
        String stateText = iter.state == null ? "running..." : iter.state.name().toLowerCase();
        String dur = iter.millis > 0 ? " (" + iter.millis + " ms)" : "";
        return "Row " + iter.rowNumber + (preview.isEmpty() ? "" : ": " + preview) + " — " + stateText + dur;
    }

    private void followRunningStep(ScenarioItem scenario, Step step, IterationView iter) {
        if (current == null || !current.id().equals(scenario.id()) || step == null || !diagram.isFollowSelected()) {
            return;
        }
        if (iter != null) {
            RunView view = viewOf(scenario);
            if (view == null || view.selectedIteration < 0 || view.selectedIteration >= view.iterations.size()
                    || view.iterations.get(view.selectedIteration) != iter) {
                return;
            }
        }
        if (diagramShown) {
            diagram.scrollToStep(step.id());
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(step.id())) {
                list.scrollTo(i);
                break;
            }
        }
    }

    private void update(ScenarioItem scenario) {
        if (current == null || !current.id().equals(scenario.id())) {
            return;
        }
        refreshIterationBar();
        list.refresh();
        diagram.refresh();
        refreshRunState();
        refreshLog();
        Step selected = list.getSelectionModel().getSelectedItem();
        if (selected != null && selectedEdgeId == null) {
            inspector.showResults(passesOf(selected.id()), inspectedResult(selected.id()));
        }
    }

    private void refreshRunState() {
        RunView view = viewOf(current);
        boolean running = view != null && view.running;
        run.setDisable(current == null || running || items.isEmpty());
        dataPane.setReadOnly(running);
        clearHistoryButton.setDisable(current == null || running);
        stop.setDisable(!running);
        ScenarioHistory history = current == null ? null : history();
        undoButton.setDisable(history == null || !history.canUndo());
        redoButton.setDisable(history == null || !history.canRedo());
        refreshSummary();
    }

    private void refreshSummary() {
        RunView view = viewOf(current);
        int count = items.size();
        String steps = count == 0 ? "No steps yet" : count + (count == 1 ? " step" : " steps");
        summary.setText(view != null && view.running ? "Running…" : steps);
    }

    private void refreshLog() {
        RunView view = viewOf(current);
        String next = view == null ? "" : view.log.toString();
        if (next.equals(lastLogText)) {
            return;
        }
        lastLogText = next;
        log.setText(next);
        log.moveCaret(log.getLength());
    }
}
