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
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.format.JsonPretty;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.service.scenario.StepSummary;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.BusyOverlay;
import io.github.itech_mm.apiro.ui.component.CurlCopyHelper;
import io.github.itech_mm.apiro.ui.component.HistoryRowView;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.JsonNodeItem;
import io.github.itech_mm.apiro.ui.component.ResponseDiffDialog;
import io.github.itech_mm.apiro.ui.editor.HttpHeadersLanguage;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.KindFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.StatusFilter;
import io.github.itech_mm.apiro.ui.page.history.HistoryFilter.Summary;
import java.util.Objects;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.EventTarget;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import org.fxmisc.richtext.CodeArea;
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
    private final PauseTransition filterDebounce = new PauseTransition(Duration.millis(90));
    private final PauseTransition treeFilterDebounce = new PauseTransition(Duration.millis(90));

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
    private long payloadLoadToken;
    private String loadingPayloadsProjectId = "";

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

    private ToggleButton inspHeadersWrapToggle;

    private Button inspCopyHeadersButton;

    private Region inspHeadersChevron;

    private Label inspHeadersCountLabel;

    private CodeEditor inspHeadersEditor;

    private boolean inspHeadersExpanded;

    private String lastHeadersLanguage;

    private String lastHeadersText;

    private boolean headersCopyable;

    private Label inspBodyHeading;

    private Label inspBodyFormatLabel;

    private ToggleButton inspWrapToggle;

    private ToggleButton inspTreeToggle;

    private Button inspCopyBodyButton;

    private StackPane inspBodyStack;

    private CodeEditor inspBodyEditor;

    private final VBox inspJsonTreePane = new VBox();

    private final TextField inspTreeFilterField = new TextField();

    private final Button inspClearTreeFilterButton = new Button();

    private final TreeView<JsonNodeItem> inspJsonTreeView = new TreeView<>();

    private final HBox inspJsonPathBar = new HBox(8);

    private final Label inspSelectedPathLabel = new Label();

    private JsonNodeItem parsedJsonRoot;

    private String lastTreePayload;

    private boolean jsonTreeParsed;

    private String lastFormattedRaw;

    private String lastFormattedJson;

    private String lastBodyLanguage;

    private String lastBodyText;

    private boolean bodyCopyable;

    private ToggleButton inspResponseTab;

    private ToggleButton inspRequestTab;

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
        filterDebounce.setOnFinished(event -> applyFilter());
        treeFilterDebounce.setOnFinished(event -> {
            if (inspTreeToggle != null && inspTreeToggle.isSelected()) {
                refreshJsonTree();
            }
        });
        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(filterField.textProperty(), (obs, oldValue, newValue) -> filterDebounce.playFromStart());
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

        HBox tabRow = new HBox(6, inspResponseTab, inspRequestTab);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        Label headersHeading = new Label("Headers");
        headersHeading.getStyleClass().add("settings-field-label");
        headersHeading.setMinWidth(Region.USE_PREF_SIZE);

        inspHeadersCountLabel = new Label();
        inspHeadersCountLabel.getStyleClass().add("mock-rule-meta");
        inspHeadersCountLabel.setMinWidth(Region.USE_PREF_SIZE);

        Region headersSpacer = new Region();
        HBox.setHgrow(headersSpacer, Priority.ALWAYS);

        inspHeadersWrapToggle = new ToggleButton();
        inspHeadersWrapToggle.getStyleClass().add("icon-toggle");
        Region headersWrapIcon = new Region();
        headersWrapIcon.getStyleClass().addAll("icon", "icon-wrap");
        inspHeadersWrapToggle.setGraphic(headersWrapIcon);
        inspHeadersWrapToggle.setTooltip(new Tooltip("Soft-wrap headers"));
        inspHeadersWrapToggle.setMinWidth(Region.USE_PREF_SIZE);
        inspHeadersWrapToggle.setFocusTraversable(false);
        inspHeadersWrapToggle.setSelected(true);
        inspHeadersWrapToggle.selectedProperty().addListener((obs, oldV, newV) -> applyHeadersWrap());

        inspCopyHeadersButton = new Button();
        inspCopyHeadersButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region copyHeadersIcon = new Region();
        copyHeadersIcon.getStyleClass().addAll("icon", "icon-copy");
        inspCopyHeadersButton.setGraphic(copyHeadersIcon);
        inspCopyHeadersButton.setTooltip(new Tooltip("Copy headers"));
        inspCopyHeadersButton.setMinWidth(Region.USE_PREF_SIZE);
        inspCopyHeadersButton.setFocusTraversable(false);
        inspCopyHeadersButton.setDisable(true);
        inspCopyHeadersButton.setOnAction(event -> {
            if (headersCopyable && lastHeadersText != null && !lastHeadersText.isBlank()) {
                copyText(lastHeadersText, "Copied headers");
                flashButton(inspCopyHeadersButton, "Copied");
            }
        });

        inspHeadersChevron = new Region();
        inspHeadersChevron.getStyleClass().addAll("icon", "icon-muted", "icon-chevron-right");
        StackPane headersChevronWrap = new StackPane(inspHeadersChevron);
        headersChevronWrap.getStyleClass().add("history-headers-chevron");
        headersChevronWrap.setMinWidth(Region.USE_PREF_SIZE);

        HBox headersActions = new HBox(4, inspHeadersWrapToggle, inspCopyHeadersButton);
        headersActions.setAlignment(Pos.CENTER_RIGHT);
        headersActions.setMinWidth(Region.USE_PREF_SIZE);

        HBox headersHeaderRow = new HBox(6, headersChevronWrap, headersHeading, inspHeadersCountLabel, headersSpacer, headersActions);
        headersHeaderRow.setAlignment(Pos.CENTER_LEFT);
        headersHeaderRow.getStyleClass().add("history-headers-toggle");
        Tooltip.install(headersHeaderRow, new Tooltip("Click to expand or collapse headers"));
        headersHeaderRow.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && !isInside(event.getTarget(), headersActions)) {
                setHeadersExpanded(!inspHeadersExpanded);
            }
        });

        HttpHeadersLanguage.ensureRegistered();
        inspHeadersEditor = new CodeEditor();
        EditorStyle.applyInset(inspHeadersEditor);
        inspHeadersEditor.setEditable(false);
        inspHeadersEditor.setShowLineNumbers(false);
        inspHeadersEditor.setLanguage(HttpHeadersLanguage.ID);
        inspHeadersEditor.getStyleClass().addAll("step-response-body", "history-inspector-editor", "history-headers-editor");
        inspHeadersEditor.setMinSize(0, 88);
        inspHeadersEditor.setPrefHeight(124);
        inspHeadersEditor.setMaxHeight(180);
        inspHeadersEditor.skinProperty().addListener((obs, oldSkin, newSkin) -> Platform.runLater(this::applyHeadersWrap));
        applyHeadersExpandedState(false);

        inspBodyHeading = new Label("Response body");
        inspBodyHeading.getStyleClass().add("settings-field-label");
        inspBodyHeading.setMinWidth(Region.USE_PREF_SIZE);

        inspBodyFormatLabel = new Label();
        inspBodyFormatLabel.getStyleClass().add("mock-rule-meta");
        inspBodyFormatLabel.setMinWidth(Region.USE_PREF_SIZE);

        Region bodySpacer = new Region();
        HBox.setHgrow(bodySpacer, Priority.ALWAYS);

        inspWrapToggle = new ToggleButton();
        inspWrapToggle.getStyleClass().add("icon-toggle");
        Region wrapIcon = new Region();
        wrapIcon.getStyleClass().addAll("icon", "icon-wrap");
        inspWrapToggle.setGraphic(wrapIcon);
        inspWrapToggle.setTooltip(new Tooltip("Soft-wrap long lines"));
        inspWrapToggle.setMinWidth(Region.USE_PREF_SIZE);
        inspWrapToggle.setFocusTraversable(false);
        inspWrapToggle.selectedProperty().addListener((obs, oldV, newV) -> applyBodyWrap());

        inspTreeToggle = new ToggleButton();
        inspTreeToggle.getStyleClass().add("icon-toggle");
        Region treeIcon = new Region();
        treeIcon.getStyleClass().addAll("icon", "icon-tree");
        inspTreeToggle.setGraphic(treeIcon);
        inspTreeToggle.setTooltip(new Tooltip("Inspect JSON body as an interactive path tree"));
        inspTreeToggle.setMinWidth(Region.USE_PREF_SIZE);
        inspTreeToggle.setFocusTraversable(false);
        inspTreeToggle.setDisable(true);
        inspTreeToggle.selectedProperty().addListener((obs, oldV, newV) -> renderBodyMode());

        inspCopyBodyButton = new Button();
        inspCopyBodyButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region copyBodyIcon = new Region();
        copyBodyIcon.getStyleClass().addAll("icon", "icon-copy");
        inspCopyBodyButton.setGraphic(copyBodyIcon);
        inspCopyBodyButton.setTooltip(new Tooltip("Copy body"));
        inspCopyBodyButton.setMinWidth(Region.USE_PREF_SIZE);
        inspCopyBodyButton.setFocusTraversable(false);
        inspCopyBodyButton.setDisable(true);
        inspCopyBodyButton.setOnAction(event -> {
            if (bodyCopyable && lastBodyText != null && !lastBodyText.isBlank()) {
                copyText(lastBodyText, "Copied body");
                flashButton(inspCopyBodyButton, "Copied");
            }
        });

        HBox bodyActions = new HBox(4, inspWrapToggle, inspTreeToggle, inspCopyBodyButton);
        bodyActions.setAlignment(Pos.CENTER_RIGHT);
        bodyActions.setMinWidth(Region.USE_PREF_SIZE);

        HBox bodyHeaderRow = new HBox(6, inspBodyHeading, inspBodyFormatLabel, bodySpacer, bodyActions);
        bodyHeaderRow.setAlignment(Pos.CENTER_LEFT);

        inspBodyEditor = new CodeEditor();
        EditorStyle.applyInset(inspBodyEditor);
        inspBodyEditor.setEditable(false);
        inspBodyEditor.setShowLineNumbers(false);
        inspBodyEditor.setMinSize(0, 160);
        inspBodyEditor.setPrefHeight(240);
        inspBodyEditor.setMaxHeight(Double.MAX_VALUE);
        inspBodyEditor.getStyleClass().addAll("step-response-body", "history-inspector-editor");
        inspBodyEditor.skinProperty().addListener((obs, oldSkin, newSkin) -> Platform.runLater(this::applyBodyWrap));

        initJsonTree();

        inspBodyStack = new StackPane(inspBodyEditor, inspJsonTreePane);
        inspBodyStack.setMinSize(0, 160);
        VBox.setVgrow(inspBodyStack, Priority.ALWAYS);

        inspPayloadBox = new VBox(6, urlRow, tabRow, headersHeaderRow, inspHeadersEditor, bodyHeaderRow, inspBodyStack);
        inspPayloadBox.setMinHeight(0);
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
        payloadLoadToken++;
        subscriptions.close();
        reloadTimer.stop();
        filterDebounce.stop();
        treeFilterDebounce.stop();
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
        loadingPayloadsProjectId = "";
        payloadLoadToken++;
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
            loadingPayloadsProjectId = "";
            payloadLoadToken++;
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
                    loadingPayloadsProjectId = "";
                    payloadLoadToken++;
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
        filterDebounce.stop();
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
        OpenProject currentTarget = target;
        if (currentTarget != null && !currentTarget.id().equals(payloadsProjectId)) {
            boolean showResponse = inspResponseTab.isSelected();
            inspBodyHeading.setText(showResponse ? "Response body" : "Request body");
            inspHeadersCountLabel.setText("");
            inspBodyFormatLabel.setText("");
            showHeaders(HttpHeadersLanguage.ID, "Loading headers...", false);
            updateJsonPayload(null);
            showBody("plaintext", "Loading payload...", false);
            renderBodyMode();
            loadPayloadsAsync(currentTarget);
            return;
        }
        Map<String, HistoryPayload> payloads = cachedPayloads;
        HistoryPayload payload = payloads.get(inspectedItem.entryId());
        boolean showResponse = inspResponseTab.isSelected();
        inspBodyHeading.setText(showResponse ? "Response body" : "Request body");
        if (payload == null) {
            String url = inspectedItem.detail();
            inspUrlLabel.setText(url);
            inspCopyUrlButton.setDisable(url == null || url.isBlank());
            inspHeadersCountLabel.setText("");
            inspBodyFormatLabel.setText("");
            showHeaders(HttpHeadersLanguage.ID, "No saved headers for this entry.", false);
            updateJsonPayload(null);
            showBody("plaintext", "No saved payload snapshot for this entry.", false);
            renderBodyMode();
            return;
        }
        String url = !payload.resolvedUrl().isBlank() ? payload.resolvedUrl() : payload.urlTemplate();
        String shownUrl = url.isBlank() ? inspectedItem.detail() : url;
        inspUrlLabel.setText(shownUrl);
        inspCopyUrlButton.setDisable(shownUrl == null || shownUrl.isBlank());

        List<KeyValue> headers = showResponse ? payload.responseHeaders() : payload.requestHeaders();
        int headerCount = HttpHeadersLanguage.enabledCount(headers);
        inspHeadersCountLabel.setText(headerCount > 0 ? "(" + headerCount + ")" : "(none)");
        showHeaders(HttpHeadersLanguage.ID, HttpHeadersLanguage.format(headers), headerCount > 0);

        if (showResponse) {
            String body = payload.responseBodySnippet();
            if (body.isEmpty()) {
                inspBodyFormatLabel.setText("");
                updateJsonPayload(null);
                showBody("plaintext", "(empty body)", false);
            } else {
                String lang = detectBodyLanguage(headers, null, body);
                if ("json".equals(lang)) {
                    inspBodyFormatLabel.setText("JSON");
                    updateJsonPayload(body);
                    showBody("json", formatJsonCached(body), true);
                } else {
                    inspBodyFormatLabel.setText(formatBadge(lang));
                    updateJsonPayload(null);
                    showBody(lang, body, true);
                }
            }
        } else {
            RequestBody reqBody = payload.requestBody();
            if (reqBody != null && !reqBody.text().isBlank()) {
                String body = reqBody.text();
                String lang = detectBodyLanguage(headers, reqBody.effectiveContentType(), body);
                if ("json".equals(lang)) {
                    inspBodyFormatLabel.setText("JSON");
                    updateJsonPayload(body);
                    showBody("json", formatJsonCached(body), true);
                } else {
                    inspBodyFormatLabel.setText(formatBadge(lang));
                    updateJsonPayload(null);
                    showBody(lang, body, true);
                }
            } else if (reqBody != null && !reqBody.form().isEmpty()) {
                inspBodyFormatLabel.setText("Form");
                updateJsonPayload(null);
                showBody(HttpHeadersLanguage.ID, HttpHeadersLanguage.format(reqBody.form()), true);
            } else {
                inspBodyFormatLabel.setText("");
                updateJsonPayload(null);
                showBody("plaintext", "(empty body)", false);
            }
        }
        renderBodyMode();
    }

    private void loadPayloadsAsync(OpenProject requestedTarget) {
        if (requestedTarget == null || requestedTarget.id().equals(payloadsProjectId)
                || requestedTarget.id().equals(loadingPayloadsProjectId)) {
            return;
        }
        loadingPayloadsProjectId = requestedTarget.id();
        long token = ++payloadLoadToken;
        BackgroundTaskService.getInstance().executeTask(
                () -> history.payloads(requestedTarget),
                loaded -> {
                    if (disposed || token != payloadLoadToken || target != requestedTarget) {
                        return;
                    }
                    cachedPayloads = loaded == null ? Map.of() : loaded;
                    payloadsProjectId = requestedTarget.id();
                    loadingPayloadsProjectId = "";
                    if (inspectorOpen && inspectedItem != null && !inspectedItem.scenario()) {
                        refreshInspectorPayloadView();
                    }
                },
                error -> {
                    if (disposed || token != payloadLoadToken || target != requestedTarget) {
                        return;
                    }
                    cachedPayloads = Map.of();
                    payloadsProjectId = requestedTarget.id();
                    loadingPayloadsProjectId = "";
                    if (inspectorOpen && inspectedItem != null && !inspectedItem.scenario()) {
                        refreshInspectorPayloadView();
                    }
                });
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
        loadingPayloadsProjectId = "";
        return cachedPayloads;
    }

    private String formatJsonCached(String payload) {
        if (Objects.equals(lastFormattedRaw, payload) && lastFormattedJson != null) {
            return lastFormattedJson;
        }
        lastFormattedRaw = payload;
        lastFormattedJson = JsonPretty.format(payload).orElse(payload);
        return lastFormattedJson;
    }

    private void setHeadersExpanded(boolean expanded) {
        if (inspHeadersExpanded == expanded) {
            return;
        }
        inspHeadersExpanded = expanded;
        applyHeadersExpandedState(expanded);
    }

    private void applyHeadersExpandedState(boolean reapplyEditor) {
        if (inspHeadersChevron != null) {
            inspHeadersChevron.getStyleClass().removeAll("icon-chevron-right", "icon-chevron-down");
            inspHeadersChevron.getStyleClass().add(inspHeadersExpanded ? "icon-chevron-down" : "icon-chevron-right");
        }
        if (inspHeadersWrapToggle != null) {
            inspHeadersWrapToggle.setVisible(inspHeadersExpanded);
            inspHeadersWrapToggle.setManaged(inspHeadersExpanded);
        }
        if (inspHeadersEditor != null) {
            inspHeadersEditor.setVisible(inspHeadersExpanded);
            inspHeadersEditor.setManaged(inspHeadersExpanded);
            if (reapplyEditor) {
                String currentLanguage = lastHeadersLanguage;
                String currentText = lastHeadersText;
                Platform.runLater(() -> {
                    if (!inspHeadersExpanded || inspHeadersEditor == null) {
                        return;
                    }
                    if (currentText != null) {
                        inspHeadersEditor.setLanguage(currentLanguage == null ? HttpHeadersLanguage.ID : currentLanguage);
                        inspHeadersEditor.setText("");
                        inspHeadersEditor.setText(currentText);
                    }
                    applyHeadersWrap();
                    inspHeadersEditor.requestLayout();
                });
            }
        }
    }

    private void showHeaders(String language, String text, boolean copyable) {
        String nextLanguage = language == null ? HttpHeadersLanguage.ID : language;
        String nextText = text == null ? "" : text;
        headersCopyable = copyable && !nextText.isBlank();
        inspCopyHeadersButton.setDisable(!headersCopyable);
        boolean languageChanged = !Objects.equals(lastHeadersLanguage, nextLanguage);
        boolean textChanged = !Objects.equals(lastHeadersText, nextText);
        if (!languageChanged && !textChanged) {
            return;
        }
        lastHeadersLanguage = nextLanguage;
        lastHeadersText = nextText;
        if (languageChanged) {
            inspHeadersEditor.setLanguage(nextLanguage);
        }
        if (textChanged) {
            inspHeadersEditor.setText(nextText);
        } else if (languageChanged && !nextText.isEmpty()) {
            inspHeadersEditor.setText("");
            inspHeadersEditor.setText(nextText);
        }
    }

    private void showBody(String language, String text, boolean copyable) {
        String nextLanguage = language == null ? "plaintext" : language;
        String nextText = text == null ? "" : text;
        bodyCopyable = copyable && !nextText.isBlank();
        inspCopyBodyButton.setDisable(!bodyCopyable);
        boolean languageChanged = !Objects.equals(lastBodyLanguage, nextLanguage);
        boolean textChanged = !Objects.equals(lastBodyText, nextText);
        if (!languageChanged && !textChanged) {
            return;
        }
        lastBodyLanguage = nextLanguage;
        lastBodyText = nextText;
        if (languageChanged) {
            inspBodyEditor.setLanguage(nextLanguage);
        }
        if (textChanged) {
            inspBodyEditor.setText(nextText);
        } else if (languageChanged && !nextText.isEmpty()) {
            inspBodyEditor.setText("");
            inspBodyEditor.setText(nextText);
        }
    }

    private void initJsonTree() {
        inspJsonTreePane.getStyleClass().addAll("json-tree-pane", "step-json-tree");
        inspJsonTreePane.setVisible(false);
        inspJsonTreePane.setManaged(false);
        inspJsonTreePane.setMinSize(0, 160);
        inspJsonTreePane.setPrefHeight(240);
        inspJsonTreePane.setMaxHeight(Double.MAX_VALUE);

        Region searchIcon = new Region();
        searchIcon.getStyleClass().addAll("icon", "icon-muted", "icon-search", "icon-sm");
        inspTreeFilterField.setPromptText("Filter JSON keys, values, or $.path...");
        inspTreeFilterField.getStyleClass().add("tree-search-field");
        inspTreeFilterField.setMinWidth(0);
        HBox.setHgrow(inspTreeFilterField, Priority.ALWAYS);

        Region clearIcon = new Region();
        clearIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        inspClearTreeFilterButton.setGraphic(clearIcon);
        inspClearTreeFilterButton.getStyleClass().addAll("icon-button", "icon-button-sm", "tree-search-clear");
        inspClearTreeFilterButton.setFocusTraversable(false);
        inspClearTreeFilterButton.setVisible(false);
        inspClearTreeFilterButton.setManaged(false);
        inspClearTreeFilterButton.setOnAction(event -> inspTreeFilterField.clear());

        HBox searchBar = new HBox(4, searchIcon, inspTreeFilterField, inspClearTreeFilterButton);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.getStyleClass().add("tree-search-bar");
        searchBar.setMinWidth(0);
        HBox.setHgrow(searchBar, Priority.ALWAYS);

        Button expandButton = new Button("Expand");
        expandButton.getStyleClass().add("resp-action-button");
        expandButton.setMinWidth(Region.USE_PREF_SIZE);
        expandButton.setTooltip(new Tooltip("Expand all JSON nodes"));
        expandButton.setOnAction(event -> setTreeExpanded(inspJsonTreeView.getRoot(), true));

        Button collapseButton = new Button("Collapse");
        collapseButton.getStyleClass().add("resp-action-button");
        collapseButton.setMinWidth(Region.USE_PREF_SIZE);
        collapseButton.setTooltip(new Tooltip("Collapse nested JSON nodes"));
        collapseButton.setOnAction(event -> collapseJsonTree());

        HBox treeToolbar = new HBox(6, searchBar, expandButton, collapseButton);
        treeToolbar.setAlignment(Pos.CENTER_LEFT);
        treeToolbar.getStyleClass().add("json-tree-toolbar");

        inspJsonTreeView.getStyleClass().add("json-tree-view");
        inspJsonTreeView.setMinSize(0, 0);
        inspJsonTreeView.setShowRoot(true);
        VBox.setVgrow(inspJsonTreeView, Priority.ALWAYS);

        inspSelectedPathLabel.getStyleClass().add("json-path-label");
        inspSelectedPathLabel.setMinWidth(0);
        inspSelectedPathLabel.setMaxWidth(Double.MAX_VALUE);
        inspSelectedPathLabel.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        HBox.setHgrow(inspSelectedPathLabel, Priority.ALWAYS);

        Button copyValueButton = new Button("Copy value");
        copyValueButton.getStyleClass().add("resp-action-button");
        copyValueButton.setMinWidth(Region.USE_PREF_SIZE);
        copyValueButton.setOnAction(event -> copySelectedTreeValue());

        Button copyPathButton = new Button("Copy path");
        copyPathButton.getStyleClass().add("resp-action-button");
        copyPathButton.setMinWidth(Region.USE_PREF_SIZE);
        copyPathButton.setOnAction(event -> copySelectedTreePath());

        inspJsonPathBar.getStyleClass().add("json-path-bar");
        inspJsonPathBar.setAlignment(Pos.CENTER_LEFT);
        inspJsonPathBar.setVisible(false);
        inspJsonPathBar.setManaged(false);
        inspJsonPathBar.getChildren().addAll(inspSelectedPathLabel, copyValueButton, copyPathButton);

        inspJsonTreePane.getChildren().addAll(treeToolbar, inspJsonTreeView, inspJsonPathBar);

        inspJsonTreeView.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldItem, newItem) -> updateSelectedPathBar());
        inspTreeFilterField.textProperty().addListener((obs, oldV, newV) -> {
            boolean hasText = newV != null && !newV.isEmpty();
            inspClearTreeFilterButton.setVisible(hasText);
            inspClearTreeFilterButton.setManaged(hasText);
            treeFilterDebounce.playFromStart();
        });

        inspJsonTreeView.setCellFactory(tree -> new TreeCell<>() {
            private final Label keyLabel = new Label();
            private final Label sepLabel = new Label(":");
            private final Label valueLabel = new Label();
            private final HBox row = new HBox(5, keyLabel, sepLabel, valueLabel);
            private final MenuItem copyValItem = new MenuItem("Copy value");
            private final MenuItem copyPathItem = new MenuItem("Copy JSONPath");
            private final ContextMenu cellMenu = new ContextMenu(copyValItem, copyPathItem);

            {
                keyLabel.getStyleClass().add("json-node-key");
                sepLabel.getStyleClass().add("json-node-sep");
                valueLabel.getStyleClass().add("json-node-value");
                row.getStyleClass().add("json-node-row");

                copyValItem.setOnAction(event -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyTextAllowEmpty(current.rawValue(), "Copied value");
                        flashLabel(inspSelectedPathLabel, "Copied value");
                    }
                });
                copyPathItem.setOnAction(event -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyTextAllowEmpty(current.jsonPath(), "Copied " + current.jsonPath());
                        flashLabel(inspSelectedPathLabel, "Copied " + current.jsonPath());
                    }
                });
                cellMenu.setOnShowing(event -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyPathItem.setText("Copy JSONPath (" + current.jsonPath() + ")");
                    }
                });

                setOnMouseClicked(event -> {
                    JsonNodeItem item = getItem();
                    if (item == null || isEmpty()) {
                        return;
                    }
                    if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !item.isContainer()) {
                        copyTextAllowEmpty(item.rawValue(), "Copied value");
                        flashLabel(inspSelectedPathLabel, "Copied value");
                    }
                });
            }

            @Override
            protected void updateItem(JsonNodeItem item, boolean empty) {
                super.updateItem(item, empty);
                valueLabel.getStyleClass().removeAll(
                        "json-val-string", "json-val-number", "json-val-boolean", "json-val-null", "json-val-container");
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    setContextMenu(null);
                    return;
                }
                keyLabel.setText(item.keyLabel());
                valueLabel.setText(item.valuePreview());
                String kindStyle = switch (item.kind()) {
                    case STRING -> "json-val-string";
                    case NUMBER -> "json-val-number";
                    case BOOLEAN -> "json-val-boolean";
                    case NULL -> "json-val-null";
                    case OBJECT, ARRAY -> "json-val-container";
                };
                valueLabel.getStyleClass().add(kindStyle);
                setGraphic(row);
                setText(null);
                setContextMenu(cellMenu);
            }
        });
    }

    private void updateJsonPayload(String jsonPayload) {
        if (Objects.equals(lastTreePayload, jsonPayload)) {
            return;
        }
        lastTreePayload = jsonPayload;
        parsedJsonRoot = null;
        jsonTreeParsed = false;
        if (inspTreeToggle != null && inspTreeToggle.isSelected()) {
            ensureJsonTreeParsed();
            refreshJsonTree();
        } else {
            inspJsonTreeView.setRoot(null);
        }
    }

    private void ensureJsonTreeParsed() {
        if (jsonTreeParsed) {
            return;
        }
        jsonTreeParsed = true;
        parsedJsonRoot = lastTreePayload == null ? null : JsonPathTreeBuilder.tryBuild(lastTreePayload).orElse(null);
    }

    private void renderBodyMode() {
        boolean hasJsonTree = lastTreePayload != null && (!jsonTreeParsed || parsedJsonRoot != null);
        if (hasJsonTree && inspTreeToggle.isSelected()) {
            boolean needsBuild = !jsonTreeParsed || inspJsonTreeView.getRoot() == null;
            ensureJsonTreeParsed();
            hasJsonTree = parsedJsonRoot != null;
            if (hasJsonTree && needsBuild) {
                refreshJsonTree();
            }
        }
        boolean showTree = hasJsonTree && inspTreeToggle.isSelected();
        inspTreeToggle.setDisable(!hasJsonTree);
        inspWrapToggle.setDisable(showTree);

        inspBodyEditor.setMouseTransparent(showTree);
        inspBodyEditor.setFocusTraversable(!showTree);

        inspJsonTreePane.setVisible(showTree);
        inspJsonTreePane.setManaged(showTree);
        if (showTree) {
            inspJsonTreePane.toFront();
        } else {
            inspBodyEditor.toFront();
            Platform.runLater(() -> {
                applyBodyWrap();
                inspBodyEditor.requestLayout();
            });
        }
        updateSelectedPathBar();
    }

    private void refreshJsonTree() {
        treeFilterDebounce.stop();
        if (parsedJsonRoot == null) {
            inspJsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        String query = inspTreeFilterField.getText();
        Optional<JsonNodeItem> filtered = JsonPathTreeBuilder.filterTree(parsedJsonRoot, query);
        if (filtered.isEmpty()) {
            inspJsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        boolean autoExpand = query != null && !query.isBlank();
        TreeItem<JsonNodeItem> rootItem = toTreeItem(filtered.get(), 0, autoExpand);
        inspJsonTreeView.setRoot(rootItem);
        inspJsonTreeView.getSelectionModel().select(rootItem);
        updateSelectedPathBar();
    }

    private static TreeItem<JsonNodeItem> toTreeItem(JsonNodeItem node, int depth, boolean expandAll) {
        TreeItem<JsonNodeItem> item = new TreeItem<>(node);
        item.setExpanded(expandAll || depth < 2);
        for (JsonNodeItem child : node.children()) {
            item.getChildren().add(toTreeItem(child, depth + 1, expandAll));
        }
        return item;
    }

    private void collapseJsonTree() {
        TreeItem<JsonNodeItem> rootItem = inspJsonTreeView.getRoot();
        if (rootItem == null) {
            return;
        }
        for (TreeItem<JsonNodeItem> child : rootItem.getChildren()) {
            setTreeExpanded(child, false);
        }
        rootItem.setExpanded(true);
    }

    private static void setTreeExpanded(TreeItem<?> item, boolean expanded) {
        if (item == null) {
            return;
        }
        item.setExpanded(expanded);
        for (TreeItem<?> child : item.getChildren()) {
            setTreeExpanded(child, expanded);
        }
    }

    private void updateSelectedPathBar() {
        TreeItem<JsonNodeItem> selected = inspJsonTreeView.getSelectionModel().getSelectedItem();
        JsonNodeItem item = selected == null ? null : selected.getValue();
        boolean visible = item != null && inspJsonTreePane.isVisible();
        inspJsonPathBar.setVisible(visible);
        inspJsonPathBar.setManaged(visible);
        if (item != null) {
            inspSelectedPathLabel.setText(item.jsonPath());
            inspSelectedPathLabel.setTooltip(new Tooltip(item.jsonPath()));
        }
    }

    private void copySelectedTreeValue() {
        TreeItem<JsonNodeItem> selected = inspJsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyTextAllowEmpty(selected.getValue().rawValue(), "Copied value");
            flashLabel(inspSelectedPathLabel, "Copied value");
        }
    }

    private void copySelectedTreePath() {
        TreeItem<JsonNodeItem> selected = inspJsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyTextAllowEmpty(selected.getValue().jsonPath(), "Copied " + selected.getValue().jsonPath());
            flashLabel(inspSelectedPathLabel, "Copied " + selected.getValue().jsonPath());
        }
    }

    private void applyHeadersWrap() {
        applyEditorWrap(inspHeadersEditor, inspHeadersWrapToggle != null && inspHeadersWrapToggle.isSelected());
    }

    private void applyBodyWrap() {
        applyEditorWrap(inspBodyEditor, inspWrapToggle != null && inspWrapToggle.isSelected());
    }

    private static void applyEditorWrap(CodeEditor editor, boolean on) {
        if (editor == null) {
            return;
        }
        for (Node node : editor.lookupAll(".code-area")) {
            if (node instanceof CodeArea area) {
                area.setWrapText(on);
            }
        }
    }

    private void copyTextAllowEmpty(String text, String confirmation) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
        if (confirmation != null && !confirmation.isBlank()) {
            status.show(confirmation);
        }
    }

    private static void flashLabel(Label anchor, String message) {
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        Tooltip tip = new Tooltip(message);
        tip.show(anchor, bounds.getMinX(), bounds.getMinY() - 28);
        PauseTransition pause = new PauseTransition(Duration.millis(900));
        pause.setOnFinished(event -> tip.hide());
        pause.play();
    }

    private static void flashButton(Button anchor, String message) {
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        Tooltip tip = new Tooltip(message);
        tip.show(anchor, bounds.getMinX(), bounds.getMaxY() + 4);
        PauseTransition pause = new PauseTransition(Duration.millis(900));
        pause.setOnFinished(event -> tip.hide());
        pause.play();
    }

    private static boolean looksLikeJson(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.stripLeading();
        return trimmed.startsWith("{") || trimmed.startsWith("[");
    }

    private static String detectBodyLanguage(List<KeyValue> headers, String explicitContentType, String body) {
        if (looksLikeJson(body)) {
            return "json";
        }
        String ct = explicitContentType == null ? "" : explicitContentType.toLowerCase(Locale.ROOT);
        if (ct.isBlank() && headers != null) {
            for (KeyValue header : headers) {
                if (header != null && header.enabled() && "content-type".equalsIgnoreCase(header.key().trim())) {
                    ct = header.value() == null ? "" : header.value().toLowerCase(Locale.ROOT);
                    break;
                }
            }
        }
        if (ct.contains("json")) {
            return "json";
        }
        if (ct.contains("html")) {
            return "html";
        }
        if (ct.contains("xml")) {
            return "xml";
        }
        String trimmed = body == null ? "" : body.stripLeading();
        if (trimmed.startsWith("<")) {
            return trimmed.toLowerCase(Locale.ROOT).contains("<html") ? "html" : "xml";
        }
        return "plaintext";
    }

    private static String formatBadge(String language) {
        if (language == null) {
            return "";
        }
        return switch (language) {
            case "json" -> "JSON";
            case "xml" -> "XML";
            case "html" -> "HTML";
            case HttpHeadersLanguage.ID -> "Form";
            default -> "";
        };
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
