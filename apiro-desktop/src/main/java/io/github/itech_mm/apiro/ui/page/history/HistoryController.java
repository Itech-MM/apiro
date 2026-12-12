package io.github.itech_mm.apiro.ui.page.history;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.service.scenario.StepSummary;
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
import io.github.itech_mm.apiro.ui.component.ResponseDiffDialog;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.KindFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.StatusFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.Summary;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.EventTarget;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;

@FxController
public class HistoryController implements Routable {

    private static final String ALL_METHODS = "All methods";
    private static final double INSPECTOR_DEFAULT_WIDTH = 400;
    private static final double INSPECTOR_MIN_WIDTH = 280;
    private static final DateTimeFormatter INSPECTOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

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
    private Button compareButton;

    @FXML
    private Button clearSelectionButton;

    @FXML
    private Button createScenarioButton;

    @FXML
    private Button inspectorButton;

    @FXML
    private Button clearButton;

    @FXML
    private HBox kindFilterBox;

    @FXML
    private HBox statusFilterBox;

    @FXML
    private ComboBox<String> methodCombo;

    @FXML
    private Label summaryLabel;

    @FXML
    private Button resetFiltersButton;

    @FXML
    private StackPane listHost;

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

    private final ToggleGroup kindGroup = new ToggleGroup();

    private final ToggleGroup statusGroup = new ToggleGroup();

    private OpenProject target;

    private List<HistoryItem> all = List.of();

    private Map<String, HistoryPayload> cachedPayloads = Map.of();

    private String payloadsProjectId = "";

    private boolean syncingProjects;

    private boolean navigated;

    private boolean disposed;

    private long loadToken;

    private boolean inspectorOpen;

    private SplitPane inspectorSplit;

    private VBox inspectorPanel;

    private Label inspMethodLabel;

    private Label inspTitleLabel;

    private Label inspMetaLabel;

    private Label inspUrlLabel;

    private Button inspOpenButton;

    private Button inspCurlButton;

    private Button inspCopyUrlButton;

    private Button inspCopyBodyButton;

    private ToggleButton inspResponseTab;

    private ToggleButton inspRequestTab;

    private TextArea inspHeadersArea;

    private TextArea inspBodyArea;

    private VBox inspPayloadBox;

    private Label inspEmptyLabel;

    private HistoryItem inspectedItem;

    private double inspectorWidth = INSPECTOR_DEFAULT_WIDTH;

    private boolean placingInspectorDivider;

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
        list.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            if (inspectorOpen) {
                inspectItem(newItem);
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
        setupFilterBar();
        buildInspectorPanel();
        reloadTimer.setOnFinished(event -> reload(false));
        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(filterField.textProperty(), (obs, oldValue, newValue) -> applyFilter());
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(history.versionProperty(), (obs, oldValue, newValue) -> reloadTimer.playFromStart());
        clearButton.setDisable(true);
        updateSelectionUi();
        updateInspectorButton();
        prepareTarget(fallback());
        if (target != null) {
            busy.show("Loading history...");
        }
    }

    private void setupFilterBar() {
        for (KindFilter kind : KindFilter.values()) {
            ToggleButton chip = new ToggleButton(kind.label());
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(kindGroup);
            chip.setUserData(kind);
            chip.setFocusTraversable(false);
            chip.setOnAction(event -> {
                chip.setSelected(true);
                applyFilter();
            });
            kindFilterBox.getChildren().add(chip);
        }
        if (!kindGroup.getToggles().isEmpty()) {
            kindGroup.selectToggle(kindGroup.getToggles().get(0));
        }

        for (StatusFilter statusFilter : StatusFilter.values()) {
            ToggleButton chip = new ToggleButton(statusFilter.label());
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(statusGroup);
            chip.setUserData(statusFilter);
            chip.setFocusTraversable(false);
            chip.setOnAction(event -> {
                chip.setSelected(true);
                applyFilter();
            });
            statusFilterBox.getChildren().add(chip);
        }
        if (!statusGroup.getToggles().isEmpty()) {
            statusGroup.selectToggle(statusGroup.getToggles().get(0));
        }

        List<String> methods = new ArrayList<>();
        methods.add(ALL_METHODS);
        for (HttpMethod method : HttpMethod.values()) {
            methods.add(method.name());
        }
        methodCombo.setItems(FXCollections.observableArrayList(methods));
        methodCombo.setValue(ALL_METHODS);
        subscriptions.on(methodCombo.valueProperty(), (obs, oldVal, newVal) -> applyFilter());
    }

    private void buildInspectorPanel() {
        inspectorPanel = new VBox(8);
        inspectorPanel.getStyleClass().addAll("quick-panel", "history-inspector-panel");
        inspectorPanel.setMinWidth(INSPECTOR_MIN_WIDTH);
        inspectorPanel.setMaxWidth(640);

        inspMethodLabel = new Label();
        inspMethodLabel.getStyleClass().add("method-tag");
        inspMethodLabel.setMinWidth(Region.USE_PREF_SIZE);

        inspTitleLabel = new Label("Run details");
        inspTitleLabel.getStyleClass().add("quick-panel-title");
        inspTitleLabel.setMinWidth(0);
        inspTitleLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(inspTitleLabel, Priority.ALWAYS);

        inspOpenButton = new Button("Open");
        inspOpenButton.getStyleClass().add("link-button");
        inspOpenButton.setMinWidth(Region.USE_PREF_SIZE);
        inspOpenButton.setOnAction(event -> open(inspectedItem));

        inspCurlButton = new Button("cURL");
        inspCurlButton.getStyleClass().add("link-button");
        inspCurlButton.setMinWidth(Region.USE_PREF_SIZE);
        inspCurlButton.setOnAction(event -> copyAsCurl(inspectedItem));

        Button closeBtn = new Button();
        closeBtn.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        closeBtn.setGraphic(closeIcon);
        closeBtn.setTooltip(new Tooltip("Close inspector"));
        closeBtn.setFocusTraversable(false);
        closeBtn.setOnAction(event -> setInspectorOpen(false));

        HBox header = new HBox(6, inspMethodLabel, inspTitleLabel, inspOpenButton, inspCurlButton, closeBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("quick-panel-header");

        inspMetaLabel = new Label();
        inspMetaLabel.getStyleClass().add("mock-rule-meta");
        inspMetaLabel.setWrapText(true);

        inspUrlLabel = new Label();
        inspUrlLabel.getStyleClass().add("history-inspector-url");
        inspUrlLabel.setMinWidth(0);
        inspUrlLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(inspUrlLabel, Priority.ALWAYS);

        inspCopyUrlButton = new Button("Copy URL");
        inspCopyUrlButton.getStyleClass().add("link-button");
        inspCopyUrlButton.setMinWidth(Region.USE_PREF_SIZE);
        inspCopyUrlButton.setOnAction(event -> copyText(inspUrlLabel.getText(), "Copied URL"));

        HBox urlRow = new HBox(6, inspUrlLabel, inspCopyUrlButton);
        urlRow.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup tabGroup = new ToggleGroup();
        inspResponseTab = new ToggleButton("Response");
        inspResponseTab.getStyleClass().add("filter-chip");
        inspResponseTab.setToggleGroup(tabGroup);
        inspResponseTab.setSelected(true);
        inspResponseTab.setFocusTraversable(false);
        inspResponseTab.setOnAction(event -> {
            inspResponseTab.setSelected(true);
            refreshInspectorPayloadView();
        });

        inspRequestTab = new ToggleButton("Request");
        inspRequestTab.getStyleClass().add("filter-chip");
        inspRequestTab.setToggleGroup(tabGroup);
        inspRequestTab.setFocusTraversable(false);
        inspRequestTab.setOnAction(event -> {
            inspRequestTab.setSelected(true);
            refreshInspectorPayloadView();
        });

        Region tabSpacer = new Region();
        HBox.setHgrow(tabSpacer, Priority.ALWAYS);

        inspCopyBodyButton = new Button("Copy body");
        inspCopyBodyButton.getStyleClass().add("link-button");
        inspCopyBodyButton.setMinWidth(Region.USE_PREF_SIZE);
        inspCopyBodyButton.setOnAction(event -> copyText(inspBodyArea.getText(), "Copied body"));

        HBox tabRow = new HBox(6, inspResponseTab, inspRequestTab, tabSpacer, inspCopyBodyButton);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        Label headersHeading = new Label("Headers");
        headersHeading.getStyleClass().add("settings-field-label");
        inspHeadersArea = new TextArea();
        inspHeadersArea.setEditable(false);
        inspHeadersArea.setWrapText(true);
        inspHeadersArea.setPrefRowCount(4);
        inspHeadersArea.getStyleClass().add("curl-command-area");

        Label bodyHeading = new Label("Body");
        bodyHeading.getStyleClass().add("settings-field-label");
        inspBodyArea = new TextArea();
        inspBodyArea.setEditable(false);
        inspBodyArea.setWrapText(false);
        inspBodyArea.getStyleClass().add("curl-command-area");
        VBox.setVgrow(inspBodyArea, Priority.ALWAYS);

        inspPayloadBox = new VBox(6, urlRow, tabRow, headersHeading, inspHeadersArea, bodyHeading, inspBodyArea);
        inspPayloadBox.getStyleClass().add("history-inspector-body");
        VBox.setVgrow(inspPayloadBox, Priority.ALWAYS);

        inspEmptyLabel = new Label("Select a history entry to inspect its details and payload.");
        inspEmptyLabel.getStyleClass().add("settings-page-hint");
        inspEmptyLabel.setWrapText(true);
        VBox emptyWrap = new VBox(inspEmptyLabel);
        emptyWrap.getStyleClass().add("history-inspector-body");

        VBox metaWrap = new VBox(4, inspMetaLabel);
        metaWrap.getStyleClass().add("mock-server-log-status");

        inspectorPanel.getChildren().addAll(header, metaWrap, inspPayloadBox, emptyWrap);
        subscriptions.on(inspectorPanel.layoutBoundsProperty(), (obs, oldVal, newVal) -> {
            if (inspectorSplit != null && !placingInspectorDivider && newVal.getWidth() > 0) {
                inspectorWidth = newVal.getWidth();
            }
        });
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
    private void onResetFilters() {
        filterField.clear();
        if (!kindGroup.getToggles().isEmpty()) {
            kindGroup.selectToggle(kindGroup.getToggles().get(0));
        }
        if (!statusGroup.getToggles().isEmpty()) {
            statusGroup.selectToggle(statusGroup.getToggles().get(0));
        }
        methodCombo.setValue(ALL_METHODS);
        applyFilter();
    }

    @FXML
    private void onToggleInspector() {
        setInspectorOpen(!inspectorOpen);
    }

    private void setInspectorOpen(boolean open) {
        if (inspectorOpen == open) {
            return;
        }
        inspectorOpen = open;
        syncInspectorPanel();
        updateInspectorButton();
        if (inspectorOpen) {
            inspectItem(list.getSelectionModel().getSelectedItem());
        }
    }

    private void updateInspectorButton() {
        if (inspectorButton != null) {
            inspectorButton.setText(inspectorOpen ? "Hide Inspector" : "Inspector");
        }
    }

    private void syncInspectorPanel() {
        if (inspectorOpen) {
            if (inspectorSplit == null) {
                listHost.getChildren().clear();
                placingInspectorDivider = true;
                inspectorSplit = new SplitPane(list, inspectorPanel);
                inspectorSplit.getStyleClass().add("main-split");
                SplitPane.setResizableWithParent(inspectorPanel, Boolean.FALSE);
                listHost.getChildren().setAll(inspectorSplit);
                Platform.runLater(this::placeInspectorDivider);
            }
            return;
        }
        if (inspectorSplit != null) {
            inspectorSplit.getItems().clear();
            inspectorSplit = null;
            listHost.getChildren().setAll(list);
        }
    }

    private void placeInspectorDivider() {
        SplitPane split = inspectorSplit;
        if (split == null) {
            return;
        }
        double width = split.getWidth();
        if (width <= 0) {
            Platform.runLater(this::placeInspectorDivider);
            return;
        }
        placingInspectorDivider = true;
        try {
            double panel = Math.max(INSPECTOR_MIN_WIDTH, Math.min(inspectorWidth, width * 0.55));
            split.setDividerPositions(1.0 - panel / width);
        } finally {
            placingInspectorDivider = false;
        }
    }

    @FXML
    private void onCompareSelected() {
        if (target == null || selectedEntryIds.size() != 2) {
            return;
        }
        List<HistoryItem> selected = new ArrayList<>();
        for (HistoryItem item : all) {
            if (!item.scenario() && selectedEntryIds.contains(item.entryId())) {
                selected.add(item);
            }
        }
        if (selected.size() != 2) {
            status.show("Select 2 request entries to compare");
            return;
        }
        selected.sort(Comparator.comparingLong(HistoryItem::sentAtMillis));
        HistoryItem older = selected.get(0);
        HistoryItem newer = selected.get(1);
        Map<String, HistoryPayload> payloads = loadPayloadsIfNeeded();
        HistoryPayload basePayload = payloads.get(older.entryId());
        HistoryPayload currPayload = payloads.get(newer.entryId());
        if (basePayload == null && currPayload == null) {
            status.show("No saved response payloads available for the selected runs");
            return;
        }
        ResponseData baseline = HistoryFilter.toResponseData(older, basePayload);
        ResponseData current = HistoryFilter.toResponseData(newer, currPayload);
        ResponseDiffDialog.show(owner(), baseline, current);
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
        Map<String, HistoryPayload> payloads = loadPayloadsIfNeeded();
        CreateScenarioFromHistoryDialog.open(owner(), target.project(), selected, payloads).ifPresent(result -> {
            ScenarioItem created = result.scenario();
            target.addItem("", created);
            onClearSelection();
            if (result.openAfterSave()) {
                session.selectRequest(target.id(), created.id());
                navigation.go(Pages.WORKSPACE);
            } else {
                status.show("Created scenario " + created.name() + "");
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

    private void onProjectsChanged() {
        OpenProject next = target != null && session.projects().contains(target) ? target : fallback();
        prepareTarget(next);
        if (navigated) {
            reload(true);
        }
    }

    private void onProjectPicked(OpenProject picked) {
        if (syncingProjects || picked == target) {
            return;
        }
        selectedEntryIds.clear();
        cachedPayloads = Map.of();
        payloadsProjectId = "";
        updateSelectionUi();
        prepareTarget(picked);
        if (navigated) {
            reload(true);
        }
    }

    private void prepareTarget(OpenProject next) {
        target = next;
        syncingProjects = true;
        projectCombo.getItems().setAll(session.projects());
        projectCombo.getSelectionModel().select(target);
        syncingProjects = false;

        boolean has = target != null;
        content.setVisible(has);
        content.setManaged(has);
        emptyState.setVisible(!has);
        emptyState.setManaged(!has);
    }

    private OpenProject fallback() {
        OpenProject active = session.activeProperty().get();
        if (active != null) {
            return active;
        }
        return session.projects().isEmpty() ? null : session.projects().get(0);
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
            cachedPayloads = Map.of();
            payloadsProjectId = "";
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
                    cachedPayloads = Map.of();
                    payloadsProjectId = "";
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
                    if (inspectorOpen) {
                        inspectItem(list.getSelectionModel().getSelectedItem());
                    }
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

    private KindFilter selectedKind() {
        Toggle t = kindGroup.getSelectedToggle();
        return t != null && t.getUserData() instanceof KindFilter k ? k : KindFilter.ALL;
    }

    private StatusFilter selectedStatus() {
        Toggle t = statusGroup.getSelectedToggle();
        return t != null && t.getUserData() instanceof StatusFilter s ? s : StatusFilter.ALL;
    }

    private void applyFilter() {
        String query = filterField.getText();
        KindFilter kind = selectedKind();
        StatusFilter statusFilter = selectedStatus();
        String method = methodCombo.getValue();
        List<HistoryItem> shown = HistoryFilter.filter(all, query, kind, statusFilter, method);
        list.getItems().setAll(shown);
        placeholder.setText(all.isEmpty() ? "No requests or scenario runs yet." : "No matching entries.");

        boolean filtered = (query != null && !query.isBlank())
                || kind != KindFilter.ALL
                || statusFilter != StatusFilter.ALL
                || (method != null && !ALL_METHODS.equals(method));
        resetFiltersButton.setVisible(filtered);
        resetFiltersButton.setManaged(filtered);

        Summary summary = HistoryFilter.summarize(all, shown);
        if (summary.totalCount() == 0) {
            summaryLabel.setText("0 runs");
        } else {
            String countPart = filtered
                    ? summary.shownCount() + " of " + summary.totalCount() + " runs"
                    : summary.totalCount() + (summary.totalCount() == 1 ? " run" : " runs");
            String errorPart = summary.errorCount() > 0
                    ? " · " + summary.errorCount() + (summary.errorCount() == 1 ? " error" : " errors")
                    : "";
            String avgPart = summary.shownCount() > 0
                    ? " · avg " + StepSummary.duration(summary.averageMillis())
                    : "";
            summaryLabel.setText(countPart + errorPart + avgPart);
        }
    }

    private void inspectItem(HistoryItem item) {
        inspectedItem = item;
        if (item == null) {
            inspMethodLabel.setVisible(false);
            inspMethodLabel.setManaged(false);
            inspTitleLabel.setText("Run details");
            inspMetaLabel.setText("No run selected");
            inspOpenButton.setDisable(true);
            inspCurlButton.setVisible(false);
            inspCurlButton.setManaged(false);
            inspPayloadBox.setVisible(false);
            inspPayloadBox.setManaged(false);
            inspEmptyLabel.setText("Select a history entry to inspect its details and payload.");
            inspEmptyLabel.setVisible(true);
            inspEmptyLabel.setManaged(true);
            return;
        }
        inspMethodLabel.setVisible(true);
        inspMethodLabel.setManaged(true);
        inspMethodLabel.getStyleClass().removeIf(s -> s.startsWith("method-") && !s.equals("method-tag"));
        inspMethodLabel.getStyleClass().remove("scenario-text");
        if (item.scenario()) {
            inspMethodLabel.getStyleClass().add("scenario-text");
        } else {
            inspMethodLabel.getStyleClass().add("method-" + item.method().toLowerCase(Locale.ROOT));
        }
        inspMethodLabel.setText(item.method());
        inspTitleLabel.setText(item.name().isBlank()
                ? (item.scenario() ? "Untitled scenario" : "Untitled request")
                : item.name());
        inspOpenButton.setDisable(false);
        inspCurlButton.setVisible(!item.scenario());
        inspCurlButton.setManaged(!item.scenario());

        StringBuilder meta = new StringBuilder();
        if (item.scenario()) {
            meta.append(item.state().isBlank() ? "Scenario run" : item.state());
        } else if (!item.failure().isBlank()) {
            meta.append("Failed (").append(item.failure()).append(")");
        } else if (item.status() > 0) {
            meta.append("HTTP ").append(item.status());
        }
        meta.append(" · ").append(StepSummary.duration(item.durationMillis()));
        if (!item.environmentName().isBlank()) {
            meta.append(" · ").append(item.environmentName());
        }
        if (item.mocked()) {
            meta.append(item.mockRuleName().isBlank() ? " · Mocked" : " · Mock: " + item.mockRuleName());
        }
        meta.append(" · ").append(INSPECTOR_TIME.format(Instant.ofEpochMilli(item.sentAtMillis())));
        inspMetaLabel.setText(meta.toString());

        if (item.scenario()) {
            inspPayloadBox.setVisible(false);
            inspPayloadBox.setManaged(false);
            inspEmptyLabel.setText(item.detail() + "\n\nClick Open or double-click the entry to view the scenario in Workspace.");
            inspEmptyLabel.setVisible(true);
            inspEmptyLabel.setManaged(true);
            return;
        }

        inspEmptyLabel.setVisible(false);
        inspEmptyLabel.setManaged(false);
        inspPayloadBox.setVisible(true);
        inspPayloadBox.setManaged(true);
        inspUrlLabel.setText(item.detail());
        refreshInspectorPayloadView();
    }

    private void refreshInspectorPayloadView() {
        if (inspectedItem == null || inspectedItem.scenario()) {
            return;
        }
        Map<String, HistoryPayload> payloads = loadPayloadsIfNeeded();
        HistoryPayload payload = payloads.get(inspectedItem.entryId());
        if (payload == null) {
            inspUrlLabel.setText(inspectedItem.detail());
            inspHeadersArea.setText("No saved headers for this entry.");
            inspBodyArea.setText("No saved payload snapshot for this entry.");
            inspCopyBodyButton.setDisable(true);
            return;
        }
        String url = !payload.resolvedUrl().isBlank() ? payload.resolvedUrl() : payload.urlTemplate();
        inspUrlLabel.setText(url.isBlank() ? inspectedItem.detail() : url);
        boolean showResponse = inspResponseTab.isSelected();
        List<KeyValue> headers = showResponse ? payload.responseHeaders() : payload.requestHeaders();
        inspHeadersArea.setText(formatHeaders(headers));
        String body = showResponse ? payload.responseBodySnippet() : formatRequestBody(payload);
        inspBodyArea.setText(body.isEmpty() ? "(empty body)" : body);
        inspCopyBodyButton.setDisable(body.isEmpty());
    }

    private Map<String, HistoryPayload> loadPayloadsIfNeeded() {
        if (target == null) {
            return Map.of();
        }
        if (target.id().equals(payloadsProjectId)) {
            return cachedPayloads;
        }
        cachedPayloads = history.payloads(target);
        payloadsProjectId = target.id();
        return cachedPayloads;
    }

    private static String formatHeaders(List<KeyValue> headers) {
        if (headers == null || headers.isEmpty()) {
            return "(none)";
        }
        StringBuilder sb = new StringBuilder();
        for (KeyValue kv : headers) {
            if (!kv.enabled()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(kv.key()).append(": ").append(kv.value());
        }
        return sb.length() == 0 ? "(none)" : sb.toString();
    }

    private static String formatRequestBody(HistoryPayload payload) {
        if (payload == null || payload.requestBody() == null) {
            return "";
        }
        if (!payload.requestBody().text().isBlank()) {
            return payload.requestBody().text();
        }
        if (!payload.requestBody().form().isEmpty()) {
            return formatHeaders(payload.requestBody().form());
        }
        return "";
    }

    private void copyText(String text, String confirmation) {
        if (text == null || text.isBlank()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        status.show(confirmation);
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
        if (compareButton != null) {
            boolean canCompare = count == 2 && target != null;
            compareButton.setVisible(canCompare);
            compareButton.setManaged(canCompare);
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
        private final MenuItem openItem = new MenuItem("Open in Workspace");
        private final MenuItem inspectItem = new MenuItem("Inspect details");
        private final MenuItem copyCurlItem = new MenuItem("Copy as cURL");
        private final MenuItem copyUrlItem = new MenuItem("Copy URL");

        private HistoryCell() {
            openItem.setOnAction(event -> open(getItem()));
            inspectItem.setOnAction(event -> {
                HistoryItem item = getItem();
                if (item != null) {
                    list.getSelectionModel().select(item);
                    setInspectorOpen(true);
                    inspectItem(item);
                }
            });
            copyCurlItem.setOnAction(event -> copyAsCurl(getItem()));
            copyUrlItem.setOnAction(event -> {
                HistoryItem item = getItem();
                if (item != null) {
                    copyText(item.detail(), "Copied URL");
                }
            });
            cellMenu.getItems().addAll(openItem, inspectItem, copyCurlItem, copyUrlItem);
            setOnMouseClicked(event -> {
                if (isEmpty() || event.getButton() != MouseButton.PRIMARY
                        || isInside(event.getTarget(), row.selectionControl())) {
                    return;
                }
                HistoryItem clicked = getItem();
                if (event.getClickCount() >= 2) {
                    open(clicked);
                } else if (!inspectorOpen) {
                    setInspectorOpen(true);
                    inspectItem(clicked);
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
            boolean isReq = !item.scenario();
            copyCurlItem.setVisible(isReq);
            copyUrlItem.setVisible(isReq);
            setContextMenu(cellMenu);
        }
    }
}
