package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.format.JsonPretty;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_framework.api_client.interceptor.HeaderRedactor;
import io.github.itech_framework.api_client.utils.response.RedirectHop;
import io.github.itech_framework.api_client.utils.response.SentRequest;
import io.github.itech_mm.apiro.service.http.HttpStatusText;
import io.github.itech_mm.apiro.service.manifest.ContractChecker;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.JsonNodeItem;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.HashMap;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;

@FxComponent("/views/components/response-panel.fxml")
public class ResponsePanelView {
    private enum ResponseTab {
        BODY, HEADERS, SENT, COOKIES, TIMELINE, HISTORY
    }

    private static final DateTimeFormatter HIST_TODAY = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter HIST_OTHER = DateTimeFormatter.ofPattern("MMM d, HH:mm");
    private static final double BAR_WIDTH = 120;
    private static final List<String> STATUS_STYLES = List.of("status-ok", "status-redirect", "status-error", "status-info");

    @FXML
    @Root
    private VBox root;
    @FXML
    private HBox tabBox;
    @FXML
    private HBox statusBox;
    @FXML
    private Region statusDot;
    @FXML
    private Label statusLabel;
    @FXML
    private Label metaLabel;
    @FXML
    private Label headersTimeLabel;
    @FXML
    private HBox timingBar;
    @FXML
    private Region timingHeaders;
    @FXML
    private Region timingBody;
    @FXML
    private StackPane contentStack;
    @FXML
    private CodeEditor viewer;
    @FXML
    private VBox jsonTreePane;
    @FXML
    private TextField treeFilterField;
    @FXML
    private Button clearTreeFilterButton;
    @FXML
    private TreeView<JsonNodeItem> jsonTreeView;
    @FXML
    private HBox jsonPathBar;
    @FXML
    private Label selectedPathLabel;
    @FXML
    private Button saveSelectedVarButton;
    @FXML
    private SplitPane historyPane;
    @FXML
    private ListView<ResponseHistoryEntry> historyList;
    @FXML
    private VBox historyPreviewPane;
    @FXML
    private Label historyPreviewMeta;
    @FXML
    private Button historyDiffButton;
    @FXML
    private Button historyPinButton;
    @FXML
    private Button historyCopyButton;
    @FXML
    private Label historyTruncatedNote;
    @FXML
    private TextArea historyPreviewArea;
    @FXML
    private ProgressIndicator sendingSpinner;

    private static final int PREVIEW_LIMIT = 1_000_000;

    @FXML
    private Hyperlink fullBodyButton;
    @FXML
    private Button contractButton;
    @FXML
    private Label mockChipLabel;
    @FXML
    private Button saveMockButton;
    @FXML
    private ToggleButton pinButton;
    @FXML
    private Button diffButton;
    @FXML
    private ToggleButton treeToggle;
    @FXML
    private ToggleButton prettyToggle;
    @FXML
    private ToggleButton wrapToggle;
    @FXML
    private Button copyButton;
    @FXML
    private Button saveButton;
    @FXML
    private Button clearButton;

    private boolean fullBody;
    private boolean sending;
    private static final double FULL_WIDTH = 1060;
    private static final double MEDIUM_WIDTH = 820;

    private final Tooltip statusTip = new Tooltip();
    private final Tooltip pinTip = new Tooltip("Pin current response as baseline for Diff");
    private Timeline ticker;
    private final ToggleGroup group = new ToggleGroup();
    private final Map<ResponseTab, ToggleButton> tabs = new EnumMap<>(ResponseTab.class);
    private ResponseData data;
    private ResponseData pinnedBaseline;
    private String pinnedHistoryId = "";
    private String currentRequestId = "";
    private boolean syncingPinButton;
    private List<ResponseHistoryEntry> historyEntries = List.of();
    private final Label historyPlaceholder = new Label("No past runs recorded for this request yet.");
    private ExchangeResult exchange;
    private List<String> unresolved = List.of();
    private String notice = "";
    private ContractChecker.Result contract = ContractChecker.Result.unchecked();
    private JsonNodeItem parsedJsonRoot;
    private boolean bodyLooksLikeJson;
    private boolean jsonTreeParsed;
    private long dataVersion;
    private String lastViewerKey = "";
    private long cachedPrettyVersion = -1;
    private String cachedPrettyBody;
    private ResponseData cachedDiffBaseline;
    private long cachedDiffVersion = -1;
    private String cachedDiffText = "";
    private final Map<String, String> historyFormattedCache = new HashMap<>();
    private final Map<String, String> historyDiffCache = new HashMap<>();
    private long historyDiffCacheVersion = -1;
    private final PauseTransition treeFilterDebounce = new PauseTransition(Duration.millis(90));
    private CodeArea cachedCodeArea;
    private Consumer<ExchangeResult> onSaveMock;
    private Consumer<JsonNodeItem> onSaveVariable;

    @OnInit
    private void init() {
        viewer.setEditable(false);
        EditorStyle.apply(viewer);

        for (ResponseTab tab : ResponseTab.values()) {
            ToggleButton button = new ToggleButton();
            button.getStyleClass().add("resp-tab");
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setToggleGroup(group);
            button.setUserData(tab);
            tabs.put(tab, button);
            tabBox.getChildren().add(button);
        }

        group.selectedToggleProperty().addListener((observable, oldToggle, newToggle) -> onSelectionChanged(oldToggle, newToggle));
        group.selectToggle(tabs.get(ResponseTab.BODY));
        prettyToggle.selectedProperty().addListener((observable, oldValue, newValue) -> renderContent());
        treeToggle.selectedProperty().addListener((observable, oldValue, newValue) -> renderContent());
        wrapToggle.selectedProperty().addListener((observable, oldValue, newValue) -> applyWrap());
        viewer.skinProperty().addListener((observable, oldValue, newValue) -> {
            cachedCodeArea = null;
            Platform.runLater(this::applyWrap);
        });
        root.widthProperty().addListener((observable, oldValue, newValue) -> applyCompact(newValue.doubleValue()));

        pinButton.setTooltip(pinTip);
        pinButton.selectedProperty().addListener((observable, oldValue, selected) -> onPinToggled(selected));
        diffButton.setTooltip(new Tooltip("Compare pinned baseline against current response"));
        treeToggle.setTooltip(new Tooltip("Inspect JSON body as an interactive path tree"));

        initJsonTree();
        initHistoryPane();

        wrapToggle.setTooltip(new Tooltip("Soft-wrap long lines"));
        copyButton.setTooltip(new Tooltip("Copy response"));
        saveButton.setTooltip(new Tooltip("Save response to a file"));
        clearButton.setTooltip(new Tooltip("Clear response"));

        clear();
    }

    public VBox getRoot() {
        return root;
    }

    public void setOnSaveMock(Consumer<ExchangeResult> handler) {
        this.onSaveMock = handler;
        updateActions();
    }

    public void setOnSaveVariable(Consumer<JsonNodeItem> handler) {
        this.onSaveVariable = handler;
        updateSelectedPathBar();
    }

    public void beginRequest(String requestId) {
        String nextId = requestId == null ? "" : requestId;
        if (Objects.equals(currentRequestId, nextId)) {
            return;
        }
        currentRequestId = nextId;
        clearPinnedBaseline();
        historyEntries = List.of();
        historyFormattedCache.clear();
        historyDiffCache.clear();
        if (historyList != null) {
            historyList.getItems().clear();
        }
        updateTabLabels();
        refreshHistoryPreviewIfVisible();
        updateActions();
    }

    public void setRequestHistory(String requestId, List<ResponseHistoryEntry> entries) {
        String nextId = requestId == null ? "" : requestId;
        boolean switchedRequest = !Objects.equals(currentRequestId, nextId);
        currentRequestId = nextId;
        if (switchedRequest) {
            clearPinnedBaseline();
        }
        historyEntries = entries == null ? List.of() : List.copyOf(entries);
        historyFormattedCache.clear();
        historyDiffCache.clear();
        if (historyList != null) {
            ResponseHistoryEntry previous = historyList.getSelectionModel().getSelectedItem();
            String keepId = !switchedRequest && previous != null ? previous.id() : "";
            historyList.getItems().setAll(historyEntries);
            if (!keepId.isEmpty()) {
                historyEntries.stream().filter(e -> keepId.equals(e.id())).findFirst()
                        .ifPresent(e -> historyList.getSelectionModel().select(e));
            } else if (!historyEntries.isEmpty()) {
                historyList.getSelectionModel().select(0);
            }
            historyList.refresh();
        }
        updateTabLabels();
        refreshHistoryPreviewIfVisible();
        updateActions();
    }

    public void showResult(ExchangeResult result, List<String> undefined) {
        showResult(result, undefined, ContractChecker.Result.unchecked());
    }

    public void showResult(ExchangeResult result, List<String> undefined, ContractChecker.Result contractResult) {
        fullBody = false;
        setSending(false);
        exchange = result;
        dataVersion++;
        data = result.response();
        unresolved = undefined == null ? List.of() : List.copyOf(undefined);
        notice = "";
        this.contract = contractResult == null ? ContractChecker.Result.unchecked() : contractResult;
        parsedJsonRoot = null;
        jsonTreeParsed = false;
        bodyLooksLikeJson = data != null && looksLikeJson(data.body());
        cachedPrettyVersion = -1;
        cachedPrettyBody = null;
        historyDiffCache.clear();

        show(statusBox, true);
        updateContractChip(this.contract);
        updateMockChip(result);
        updateStatus(data);
        updateTabLabels();
        renderContent();
    }

    public void showFailure(FailureKind kind, String message) {
        showNotice("Failed", label(kind), message == null ? "" : message, "status-error");
    }

    public void showCancelled() {
        showNotice("Cancelled", "", "The request was cancelled.", "status-info");
    }

    public void clear() {
        setSending(false);
        dataVersion++;
        data = null;
        exchange = null;
        unresolved = List.of();
        notice = "";
        parsedJsonRoot = null;
        jsonTreeParsed = false;
        bodyLooksLikeJson = false;
        cachedPrettyVersion = -1;
        cachedPrettyBody = null;
        historyDiffCache.clear();
        contract = ContractChecker.Result.unchecked();
        show(statusBox, false);
        updateContractChip(contract);
        updateMockChip(null);
        setStatusTip(null);
        updateTabLabels();
        renderContent();
    }

    public void showSending(long startedNanos) {
        dataVersion++;
        data = null;
        exchange = null;
        unresolved = List.of();
        parsedJsonRoot = null;
        jsonTreeParsed = false;
        bodyLooksLikeJson = false;
        cachedPrettyVersion = -1;
        cachedPrettyBody = null;
        historyDiffCache.clear();
        notice = "Waiting for the server to respond...";
        contract = ContractChecker.Result.unchecked();
        setSending(true);
        show(statusBox, true);
        updateContractChip(contract);
        updateMockChip(null);
        applyStyle(statusLabel, "status-info");
        statusLabel.setText("Sending...");
        setWidth(timingHeaders, 0);
        setWidth(timingBody, 0);
        headersTimeLabel.setText("");
        updateSendingElapsed(startedNanos);
        ticker = new Timeline(new KeyFrame(Duration.millis(100), event -> updateSendingElapsed(startedNanos)));
        ticker.setCycleCount(Timeline.INDEFINITE);
        ticker.play();
        updateTabLabels();
        renderContent();
    }

    private void updateSendingElapsed(long startedNanos) {
        double seconds = (System.nanoTime() - startedNanos) / 1_000_000_000.0;
        metaLabel.setText(String.format(Locale.ROOT, "%.1f s", seconds));
    }

    private void setStatusTip(String text) {
        Tooltip.uninstall(statusBox, statusTip);
        if (text != null && !text.isBlank()) {
            statusTip.setText(text);
            Tooltip.install(statusBox, statusTip);
        }
    }

    private void applyCompact(double width) {
        boolean full = width >= FULL_WIDTH;
        boolean medium = width >= MEDIUM_WIDTH;
        show(timingBar, full);
        show(headersTimeLabel, full);
        show(metaLabel, medium);
    }

    private void setSending(boolean on) {
        sending = on;
        if (on) {
            setStatusTip(null);
        }
        if (ticker != null) {
            ticker.stop();
            ticker = null;
        }
        show(sendingSpinner, on);
        show(statusDot, !on);
    }

    private void showNotice(String title, String meta, String message, String style) {
        setSending(false);
        dataVersion++;
        data = null;
        exchange = null;
        unresolved = List.of();
        parsedJsonRoot = null;
        jsonTreeParsed = false;
        bodyLooksLikeJson = false;
        cachedPrettyVersion = -1;
        cachedPrettyBody = null;
        historyDiffCache.clear();
        notice = message;
        contract = ContractChecker.Result.unchecked();
        show(statusBox, true);
        updateContractChip(contract);
        updateMockChip(null);
        applyStyle(statusDot, style);
        applyStyle(statusLabel, style);
        statusLabel.setText(title);
        metaLabel.setText(meta);
        setStatusTip(null);
        setWidth(timingHeaders, 0);
        setWidth(timingBody, 0);
        headersTimeLabel.setText("");
        updateTabLabels();
        renderContent();
    }

    private void onSelectionChanged(Toggle oldToggle, Toggle newToggle) {
        if (newToggle == null) {
            group.selectToggle(oldToggle);
            return;
        }
        renderContent();
    }

    private ResponseTab selectedTab() {
        Toggle selected = group.getSelectedToggle();
        return selected == null ? ResponseTab.BODY : (ResponseTab) selected.getUserData();
    }

    private void updateStatus(ResponseData response) {
        String style = styleFor(response.status());
        applyStyle(statusDot, style);
        applyStyle(statusLabel, style);
        String reason = response.statusText().isBlank()
                ? HttpStatusText.of(response.status())
                : response.statusText();
        statusLabel.setText((response.status() + " " + reason).trim());

        String meta = response.totalMillis() + " ms \u00b7 " + formatSize(response.sizeBytes());
        if (response.attempts() > 1) {
            meta += " \u00b7 " + response.attempts() + " attempts";
        }
        metaLabel.setText(meta);

        long bodyTransfer = Math.max(0, response.totalMillis() - response.headersMillis());
        StringBuilder tip = new StringBuilder();
        tip.append("HTTP ").append(statusLabel.getText()).append(" (").append(statusCategory(response.status())).append(")\n");
        tip.append("Headers (TTFB): ").append(response.headersMillis()).append(" ms\n");
        tip.append("Body transfer: ").append(bodyTransfer).append(" ms\n");
        tip.append("Total duration: ").append(response.totalMillis()).append(" ms\n");
        tip.append(String.format(Locale.ROOT, "Payload size: %s (%,d bytes)%n",
                formatSize(response.sizeBytes()), response.sizeBytes()));
        tip.append("Attempts: ").append(response.attempts());
        if (exchange != null && exchange.mocked() && !exchange.mockRuleName().isBlank()) {
            tip.append("\nMock rule: ").append(exchange.mockRuleName());
        }
        setStatusTip(tip.toString());

        long total = Math.max(1, response.totalMillis());
        double ratio = Math.min(1.0, Math.max(0.0, (double) response.headersMillis() / total));
        setWidth(timingHeaders, BAR_WIDTH * ratio);
        setWidth(timingBody, BAR_WIDTH * (1 - ratio));
        headersTimeLabel.setText("headers " + response.headersMillis() + " ms");
    }

    private static String statusCategory(int status) {
        if (status >= 100 && status < 200) {
            return "1xx Informational";
        }
        if (status >= 200 && status < 300) {
            return "2xx Success";
        }
        if (status >= 300 && status < 400) {
            return "3xx Redirect";
        }
        if (status >= 400 && status < 500) {
            return "4xx Client Error";
        }
        if (status >= 500) {
            return "5xx Server Error";
        }
        return "Response";
    }

    private void updateTabLabels() {
        tabs.get(ResponseTab.BODY).setText("Body");
        tabs.get(ResponseTab.HEADERS).setText(withCount("Headers", data == null ? 0 : data.headers().size()));
        tabs.get(ResponseTab.SENT).setText("Sent");
        tabs.get(ResponseTab.COOKIES).setText(withCount("Cookies", data == null ? 0 : data.cookies().size()));
        tabs.get(ResponseTab.TIMELINE).setText("Timeline");
        tabs.get(ResponseTab.HISTORY).setText(withCount("History", historyEntries.size()));
    }

    private void renderContent() {
        boolean truncated = false;
        ResponseTab tab = selectedTab();
        boolean isBodyTab = tab == ResponseTab.BODY;
        boolean showHistory = tab == ResponseTab.HISTORY;
        boolean canHaveJsonTree = isBodyTab && data != null && bodyLooksLikeJson && (!jsonTreeParsed || parsedJsonRoot != null);
        if (canHaveJsonTree && treeToggle.isSelected()) {
            ensureJsonTreeParsed();
            canHaveJsonTree = parsedJsonRoot != null;
        }
        boolean showTree = canHaveJsonTree && treeToggle.isSelected();

        treeToggle.setDisable(sending || !canHaveJsonTree);
        show(prettyToggle, isBodyTab && !showTree);

        // Keep CodeEditor visible and managed in contentStack so its skin, JSON formatting, and syntax spans
        // are never torn down when toggling Tree or History tabs.
        boolean overlayActive = showTree || showHistory;
        viewer.setMouseTransparent(overlayActive);
        viewer.setFocusTraversable(!overlayActive);

        if (!showHistory) {
            String viewerKey = data == null
                    ? "notice:" + tab + ":" + (isBodyTab ? notice : "")
                    : "data:" + dataVersion + ":" + tab + ":" + prettyToggle.isSelected() + ":" + fullBody;

            if (!viewerKey.equals(lastViewerKey)) {
                lastViewerKey = viewerKey;
                if (data == null) {
                    display("plaintext", isBodyTab ? notice : "");
                } else {
                    switch (tab) {
                        case BODY -> truncated = displayBody(data.body());
                        case HEADERS -> display("plaintext", lines(data.headers(), ": "));
                        case SENT -> display("plaintext", sentText());
                        case COOKIES -> display("plaintext", lines(data.cookies(), "="));
                        case TIMELINE -> display("plaintext", timelineText());
                        case HISTORY -> {
                        }
                    }
                }
            } else if (data != null && tab == ResponseTab.BODY) {
                truncated = !fullBody && data.body().length() > PREVIEW_LIMIT;
            }
        }

        if (showTree) {
            refreshJsonTree();
        }
        if (showHistory) {
            refreshHistoryList();
            updateHistoryPreview();
        }
        show(jsonTreePane, showTree);
        show(historyPane, showHistory);
        if (showHistory) {
            historyPane.toFront();
        } else if (showTree) {
            jsonTreePane.toFront();
        } else {
            viewer.toFront();
            Platform.runLater(() -> {
                applyWrap();
                viewer.requestLayout();
            });
        }
        show(fullBodyButton, !overlayActive && truncated);
        updateActions();
    }

    private void initJsonTree() {
        jsonTreeView.setShowRoot(true);
        jsonTreeView.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldItem, newItem) -> updateSelectedPathBar());
        treeFilterDebounce.setOnFinished(event -> {
            if (selectedTab() == ResponseTab.BODY && treeToggle.isSelected()) {
                refreshJsonTree();
            }
        });
        treeFilterField.textProperty().addListener((obs, oldV, newV) -> {
            boolean hasText = newV != null && !newV.isEmpty();
            show(clearTreeFilterButton, hasText);
            treeFilterDebounce.playFromStart();
        });

        jsonTreeView.setCellFactory(tree -> new TreeCell<>() {
            private final Label keyLabel = new Label();
            private final Label sepLabel = new Label(":");
            private final Label valueLabel = new Label();
            private final HBox row = new HBox(5, keyLabel, sepLabel, valueLabel);
            private final MenuItem copyValItem = new MenuItem("Copy value");
            private final MenuItem copyPathItem = new MenuItem("Copy JSONPath");
            private final MenuItem saveVarItem = new MenuItem("Save to variable...");
            private final ContextMenu cellMenu = new ContextMenu(copyValItem, copyPathItem, saveVarItem);

            {
                keyLabel.getStyleClass().add("json-node-key");
                sepLabel.getStyleClass().add("json-node-sep");
                valueLabel.getStyleClass().add("json-node-value");
                row.getStyleClass().add("json-node-row");

                copyValItem.setOnAction(e -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyText(current.rawValue());
                    }
                });
                copyPathItem.setOnAction(e -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyText(current.jsonPath());
                    }
                });
                saveVarItem.setOnAction(e -> {
                    JsonNodeItem current = getItem();
                    if (current != null && onSaveVariable != null) {
                        onSaveVariable.accept(current);
                    }
                });
                cellMenu.setOnShowing(e -> {
                    JsonNodeItem current = getItem();
                    if (current != null) {
                        copyPathItem.setText("Copy JSONPath (" + current.jsonPath() + ")");
                    }
                    saveVarItem.setVisible(onSaveVariable != null);
                });

                setOnMouseClicked(event -> {
                    JsonNodeItem item = getItem();
                    if (item == null || isEmpty()) {
                        return;
                    }
                    if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !item.isContainer()) {
                        copyText(item.rawValue());
                        flashLabel(selectedPathLabel, "Copied value");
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

    private void ensureJsonTreeParsed() {
        if (jsonTreeParsed) {
            return;
        }
        jsonTreeParsed = true;
        if (data == null || !bodyLooksLikeJson) {
            parsedJsonRoot = null;
            return;
        }
        parsedJsonRoot = JsonPathTreeBuilder.tryBuild(data.body()).orElse(null);
    }

    private void refreshJsonTree() {
        treeFilterDebounce.stop();
        if (parsedJsonRoot == null) {
            jsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        String query = treeFilterField.getText();
        Optional<JsonNodeItem> filtered = JsonPathTreeBuilder.filterTree(parsedJsonRoot, query);
        if (filtered.isEmpty()) {
            jsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        boolean autoExpand = query != null && !query.isBlank();
        TreeItem<JsonNodeItem> rootItem = toTreeItem(filtered.get(), 0, autoExpand);
        jsonTreeView.setRoot(rootItem);
        jsonTreeView.getSelectionModel().select(rootItem);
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

    private void updateSelectedPathBar() {
        TreeItem<JsonNodeItem> selected = jsonTreeView == null ? null : jsonTreeView.getSelectionModel().getSelectedItem();
        JsonNodeItem item = selected == null ? null : selected.getValue();
        boolean visible = item != null && jsonTreePane != null && jsonTreePane.isVisible();
        show(jsonPathBar, visible);
        if (item != null) {
            selectedPathLabel.setText(item.jsonPath());
            show(saveSelectedVarButton, onSaveVariable != null);
        }
    }

    private void onPinToggled(boolean selected) {
        if (syncingPinButton) {
            return;
        }
        if (selected) {
            if (data == null) {
                pinButton.setSelected(false);
                return;
            }
            pinnedBaseline = data;
            pinnedHistoryId = "";
            pinButton.setText("Pinned");
            pinTip.setText("Baseline pinned (" + pinnedBaseline.status() + ") \u2014 click to unpin");
        } else {
            pinnedBaseline = null;
            pinnedHistoryId = "";
            pinButton.setText("Pin");
            pinTip.setText("Pin current response as baseline for Diff");
        }
        updateDiffButton();
        refreshHistoryList();
        refreshHistoryPreviewIfVisible();
    }

    private void clearPinnedBaseline() {
        pinnedBaseline = null;
        pinnedHistoryId = "";
        syncingPinButton = true;
        try {
            if (pinButton != null) {
                pinButton.setSelected(false);
                pinButton.setText("Pin");
            }
        } finally {
            syncingPinButton = false;
        }
        pinTip.setText("Pin current response as baseline for Diff");
        updateDiffButton();
    }

    private void pinFromHistory(ResponseHistoryEntry entry) {
        if (entry == null || !entry.hasPayload() || entry.responseData() == null) {
            return;
        }
        if (entry.id().equals(pinnedHistoryId)) {
            clearPinnedBaseline();
            refreshHistoryList();
            updateHistoryPreview();
            return;
        }
        pinnedBaseline = entry.responseData();
        pinnedHistoryId = entry.id();
        syncingPinButton = true;
        try {
            pinButton.setSelected(true);
            pinButton.setText("Pinned");
        } finally {
            syncingPinButton = false;
        }
        pinTip.setText("Baseline pinned from history (" + entry.status() + " \u00b7 "
                + formatHistoryTime(entry.sentAtMillis()) + ") \u2014 click to unpin");
        updateActions();
        refreshHistoryList();
        updateHistoryPreview();
    }

    private void diffAgainstHistory(ResponseHistoryEntry entry) {
        if (entry == null || !entry.hasPayload() || entry.responseData() == null || data == null) {
            return;
        }
        ResponseDiffDialog.show(owner(), entry.responseData(), data);
    }

    private void initHistoryPane() {
        if (historyList == null) {
            return;
        }
        historyPlaceholder.getStyleClass().add("muted");
        historyList.setPlaceholder(historyPlaceholder);
        historyList.setCellFactory(view -> new HistoryEntryCell());
        historyList.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldItem, newItem) -> refreshHistoryPreviewIfVisible());
        refreshHistoryPreviewIfVisible();
    }

    private void refreshHistoryList() {
        if (historyList != null) {
            historyList.refresh();
        }
    }

    private void refreshHistoryPreviewIfVisible() {
        if (selectedTab() == ResponseTab.HISTORY) {
            updateHistoryPreview();
        } else {
            }
    }

    private void updateHistoryPreview() {
        if (historyPreviewArea == null || historyList == null) {
            return;
        }
        ResponseHistoryEntry selected = historyList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            historyPreviewMeta.setText("Select a past run to preview or diff");
            historyDiffButton.setDisable(true);
            historyPinButton.setDisable(true);
            historyPinButton.setText("Pin");
            historyCopyButton.setDisable(true);
            show(historyTruncatedNote, false);
            historyPreviewArea.setText("");
            return;
        }
        StringBuilder meta = new StringBuilder();
        if (!selected.failure().isBlank()) {
            meta.append("Failed (").append(selected.failure()).append(")");
        } else if (selected.status() > 0) {
            meta.append("HTTP ").append(selected.status());
        } else {
            meta.append("Run");
        }
        meta.append(" \u00b7 ").append(selected.durationMillis()).append(" ms");
        if (selected.sizeBytes() > 0) {
            meta.append(" \u00b7 ").append(formatSize(selected.sizeBytes()));
        }
        if (!selected.environmentName().isBlank()) {
            meta.append(" \u00b7 ").append(selected.environmentName());
        }
        meta.append(" \u00b7 ").append(formatHistoryTime(selected.sentAtMillis()));
        historyPreviewMeta.setText(meta.toString());

        boolean hasPayload = selected.hasPayload() && selected.responseData() != null;
        boolean canDiff = hasPayload && data != null && !sending;
        historyDiffButton.setDisable(!canDiff);
        if (canDiff) {
            if (historyDiffCacheVersion != dataVersion) {
                historyDiffCache.clear();
                historyDiffCacheVersion = dataVersion;
            }
            String summary = historyDiffCache.computeIfAbsent(selected.id(),
                    id -> ResponseHistoryEntry.diffSummary(selected.responseData(), data));
            historyDiffButton.setText("Diff (" + summary + ")");
        } else {
            historyDiffButton.setText("Diff vs Current");
        }
        boolean isPinned = selected.id().equals(pinnedHistoryId);
        historyPinButton.setDisable(!hasPayload);
        historyPinButton.setText(isPinned ? "Unpin" : "Pin");
        show(historyTruncatedNote, selected.truncatedPayload());

        if (!hasPayload) {
            historyPreviewArea.setText(!selected.failure().isBlank()
                    ? "Request failed: " + selected.failure()
                    : "No saved response payload for this run.");
            historyCopyButton.setDisable(true);
            updateActions();
            return;
        }
        ResponseData snap = selected.responseData();
        String body = snap.body();
        String formattedBody = historyFormattedCache.computeIfAbsent(selected.id(),
                id -> looksLikeJson(body)
                        ? JsonPretty.format(body).orElse(body)
                        : XmlPretty.looksLikeXml(body) ? XmlPretty.format(body).orElse(body) : body);
        StringBuilder content = new StringBuilder();
        if (!snap.headers().isEmpty()) {
            content.append("--- Response Headers (").append(snap.headers().size()).append(") ---\n");
            content.append(lines(snap.headers(), ": ")).append("\n\n");
        }
        content.append("--- Body ---\n");
        content.append(formattedBody.isEmpty() ? "(empty body)" : formattedBody);
        historyPreviewArea.setText(content.toString());
        historyCopyButton.setDisable(body.isEmpty());
        updateActions();
    }

    @FXML
    private void onDiffSelectedHistory() {
        diffAgainstHistory(historyList.getSelectionModel().getSelectedItem());
    }

    @FXML
    private void onPinSelectedHistory() {
        pinFromHistory(historyList.getSelectionModel().getSelectedItem());
    }

    @FXML
    private void onCopySelectedHistory() {
        ResponseHistoryEntry selected = historyList.getSelectionModel().getSelectedItem();
        if (selected != null && selected.hasPayload() && selected.responseData() != null) {
            copyText(selected.responseData().body());
            flash(historyCopyButton, "Copied body");
        }
    }

    private static String formatHistoryTime(long millis) {
        ZonedDateTime when = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return (when.toLocalDate().equals(LocalDate.now()) ? HIST_TODAY : HIST_OTHER).format(when);
    }

    private final class HistoryEntryCell extends ListCell<ResponseHistoryEntry> {
        private final Label statusTag = new Label();
        private final Label timeLabel = new Label();
        private final Label metaLabel = new Label();
        private final Label pinnedTag = new Label("Pinned");
        private final Region spacer = new Region();
        private final Button diffBtn = new Button("Diff");
        private final Button pinBtn = new Button("Pin");
        private final HBox row = new HBox(6);

        private HistoryEntryCell() {
            statusTag.getStyleClass().add("status-text");
            statusTag.setMinWidth(Region.USE_PREF_SIZE);
            timeLabel.getStyleClass().add("resp-history-meta");
            timeLabel.setMinWidth(Region.USE_PREF_SIZE);
            metaLabel.getStyleClass().add("muted");
            metaLabel.setMinWidth(0);
            metaLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            pinnedTag.getStyleClass().add("resp-history-pin-tag");
            pinnedTag.setMinWidth(Region.USE_PREF_SIZE);

            diffBtn.getStyleClass().add("resp-action-button");
            diffBtn.setMinWidth(Region.USE_PREF_SIZE);
            diffBtn.setFocusTraversable(false);
            diffBtn.setOnAction(event -> {
                event.consume();
                diffAgainstHistory(getItem());
            });

            pinBtn.getStyleClass().add("resp-action-button");
            pinBtn.setMinWidth(Region.USE_PREF_SIZE);
            pinBtn.setFocusTraversable(false);
            pinBtn.setOnAction(event -> {
                event.consume();
                pinFromHistory(getItem());
            });

            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("resp-history-row");
            row.getChildren().addAll(statusTag, timeLabel, metaLabel, spacer, pinnedTag, diffBtn, pinBtn);
        }

        @Override
        protected void updateItem(ResponseHistoryEntry item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            if (!item.failure().isBlank()) {
                statusTag.setText("ERR");
                applyStyle(statusTag, "status-error");
            } else if (item.status() > 0) {
                statusTag.setText(String.valueOf(item.status()));
                applyStyle(statusTag, styleFor(item.status()));
            } else {
                statusTag.setText("\u2014");
                applyStyle(statusTag, "status-info");
            }
            timeLabel.setText(formatHistoryTime(item.sentAtMillis()));
            StringBuilder info = new StringBuilder();
            info.append(item.durationMillis()).append(" ms");
            if (!item.environmentName().isBlank()) {
                info.append(" \u00b7 ").append(item.environmentName());
            }
            if (item.mocked()) {
                info.append(" \u00b7 MOCK");
            }
            metaLabel.setText(info.toString());

            boolean isPinned = item.id().equals(pinnedHistoryId);
            show(pinnedTag, isPinned);
            boolean hasPayload = item.hasPayload() && item.responseData() != null;
            diffBtn.setDisable(!hasPayload || data == null || sending);
            pinBtn.setDisable(!hasPayload);
            pinBtn.setText(isPinned ? "Unpin" : "Pin");
            setGraphic(row);
            setText(null);
        }
    }

    private void updateDiffButton() {
        boolean canDiff = pinnedBaseline != null && data != null && !sending;
        show(diffButton, canDiff);
        if (canDiff) {
            if (cachedDiffBaseline != pinnedBaseline || cachedDiffVersion != dataVersion) {
                ResponseDiff.Result preview = ResponseDiff.compare(pinnedBaseline, data);
                cachedDiffBaseline = pinnedBaseline;
                cachedDiffVersion = dataVersion;
                cachedDiffText = !preview.hasChanges()
                        ? "Diff (identical)"
                        : String.format(Locale.ROOT, "Diff (+%d/-%d)",
                                preview.addedCount(), preview.removedCount());
            }
            diffButton.setText(cachedDiffText);
        }
    }

    private void updateMockChip(ExchangeResult result) {
        boolean mocked = result != null && result.mocked();
        show(mockChipLabel, mocked);
        if (mocked) {
            String rule = result.mockRuleName();
            mockChipLabel.setText(rule.isBlank() ? "Mock: no rule matched" : "Mocked by " + rule);
        } else {
            mockChipLabel.setText("");
        }
    }

    private void updateActions() {
        boolean content = !sending && (data != null || !notice.isEmpty());
        boolean historyContent = selectedTab() == ResponseTab.HISTORY && !currentText().isEmpty();
        copyButton.setDisable(!content && !historyContent);
        saveButton.setDisable(!content && !historyContent);
        clearButton.setDisable(!content);
        boolean canHaveJsonTree = selectedTab() == ResponseTab.BODY && data != null && bodyLooksLikeJson
                && (!jsonTreeParsed || parsedJsonRoot != null);
        treeToggle.setDisable(sending || !canHaveJsonTree);
        pinButton.setDisable(sending || (data == null && pinnedBaseline == null));
        updateDiffButton();
        boolean canSaveMock = !sending && data != null && onSaveMock != null && (exchange == null || !exchange.mocked());
        show(saveMockButton, canSaveMock);
    }

    private void updateContractChip(ContractChecker.Result result) {
        if (contractButton == null) {
            return;
        }
        contractButton.getStyleClass().removeAll("contract-ok", "contract-drift");
        if (result == null || result.status() == ContractChecker.Status.UNCHECKED) {
            show(contractButton, false);
            contractButton.setTooltip(null);
            return;
        }
        if (result.status() == ContractChecker.Status.OK) {
            contractButton.setText("Contract OK");
            contractButton.getStyleClass().add("contract-ok");
            contractButton.setTooltip(new Tooltip("Response matches declared manifest schema"));
        } else {
            contractButton.setText("Contract Drift (" + result.mismatches().size() + ")");
            contractButton.getStyleClass().add("contract-drift");
            contractButton.setTooltip(new Tooltip(String.join("\n", result.mismatches())));
        }
        show(contractButton, true);
    }

    @FXML
    private void onDiff() {
        if (pinnedBaseline != null && data != null) {
            ResponseDiffDialog.show(owner(), pinnedBaseline, data);
        }
    }

    @FXML
    private void onClearTreeFilter() {
        treeFilterField.clear();
    }

    @FXML
    private void onExpandJsonTree() {
        setTreeExpanded(jsonTreeView.getRoot(), true);
    }

    @FXML
    private void onCollapseJsonTree() {
        TreeItem<JsonNodeItem> rootItem = jsonTreeView.getRoot();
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

    @FXML
    private void onCopySelectedValue() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyText(selected.getValue().rawValue());
            flashLabel(selectedPathLabel, "Copied value");
        }
    }

    @FXML
    private void onCopySelectedPath() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyText(selected.getValue().jsonPath());
            flashLabel(selectedPathLabel, "Copied " + selected.getValue().jsonPath());
        }
    }

    @FXML
    private void onSaveSelectedVar() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null && onSaveVariable != null) {
            onSaveVariable.accept(selected.getValue());
        }
    }

    @FXML
    private void onContract() {
        if (contract == null || contract.status() == ContractChecker.Status.UNCHECKED) {
            return;
        }
        if (contract.status() == ContractChecker.Status.OK) {
            String statusText = data == null ? "" : " for HTTP " + data.status();
            AlertDialog.builder()
                    .level(AlertDialog.Level.INFO)
                    .title("Contract Check")
                    .message("The response body matches the declared manifest schema" + statusText + ".")
                    .addOwner(owner())
                    .addButton("OK", null)
                    .build()
                    .show();
            return;
        }
        String details = contract.mismatches().stream()
                .map(line -> "- " + line)
                .collect(Collectors.joining("\n"));
        AlertDialog.builder()
                .level(AlertDialog.Level.WARNING)
                .title("Contract Drift Detected")
                .message("The live response differs from the imported manifest contract:\n\n" + details)
                .addOwner(owner())
                .addButton("OK", null)
                .build()
                .show();
    }

    @FXML
    private void onSaveMock() {
        if (onSaveMock != null && exchange != null) {
            onSaveMock.accept(exchange);
        }
    }

    private void applyWrap() {
        boolean on = wrapToggle.isSelected();
        if (cachedCodeArea != null) {
            cachedCodeArea.setWrapText(on);
            return;
        }
        for (Node node : viewer.lookupAll(".code-area")) {
            if (node instanceof CodeArea area) {
                cachedCodeArea = area;
                area.setWrapText(on);
            }
        }
    }

    private boolean previewing() {
        return data != null && selectedTab() == ResponseTab.BODY && !fullBody && data.body().length() > PREVIEW_LIMIT;
    }

    private String currentText() {
        if (selectedTab() == ResponseTab.HISTORY && historyList != null) {
            ResponseHistoryEntry selected = historyList.getSelectionModel().getSelectedItem();
            if (selected != null && selected.hasPayload() && selected.responseData() != null) {
                return selected.responseData().body();
            }
            return historyPreviewArea == null ? "" : historyPreviewArea.getText();
        }
        return previewing() ? data.body() : viewer.getText();
    }

    private String suggestedName() {
        if (selectedTab() == ResponseTab.HISTORY) {
            ResponseHistoryEntry selected = historyList == null ? null : historyList.getSelectionModel().getSelectedItem();
            if (selected != null && selected.hasPayload() && selected.responseData() != null
                    && looksLikeJson(selected.responseData().body())) {
                return "response-history.json";
            }
            return "response-history.txt";
        }
        if (data == null) {
            return "response.txt";
        }
        return switch (selectedTab()) {
            case BODY -> looksLikeJson(data.body()) ? "response.json" : "response.txt";
            case HEADERS -> "response-headers.txt";
            case SENT -> "request-sent.txt";
            case COOKIES -> "response-cookies.txt";
            case TIMELINE -> "response-timeline.txt";
            case HISTORY -> "response-history.txt";
        };
    }

    private Stage owner() {
        return root.getScene() != null && root.getScene().getWindow() instanceof Stage stage ? stage : null;
    }

    private static void copyText(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void flashLabel(Label anchor, String message) {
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

    private void flash(Button anchor, String message) {
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        Tooltip tip = new Tooltip(message);
        tip.show(anchor, bounds.getMaxX() + 6, bounds.getMinY());
        PauseTransition pause = new PauseTransition(Duration.millis(900));
        pause.setOnFinished(event -> tip.hide());
        pause.play();
    }

    private boolean displayBody(String body) {
        if (fullBody || body.length() <= PREVIEW_LIMIT) {
            boolean json = looksLikeJson(body);
            boolean xml = !json && XmlPretty.looksLikeXml(body);
            String text = body;
            if ((json || xml) && prettyToggle.isSelected()) {
                if (cachedPrettyVersion != dataVersion || cachedPrettyBody == null) {
                    cachedPrettyBody = json
                            ? JsonPretty.format(body).orElse(body)
                            : XmlPretty.format(body).orElse(body);
                    cachedPrettyVersion = dataVersion;
                }
                text = cachedPrettyBody;
            }
            display(json ? "json" : xml ? "xml" : "plaintext", text);
            return false;
        }
        int end = PREVIEW_LIMIT;
        if (Character.isHighSurrogate(body.charAt(end - 1))) {
            end--;
        }
        display("plaintext", body.substring(0, end) + String.format(Locale.ROOT,
                "%n%n... Preview limited to the first %,d of %,d characters. Choose \"Show full body\" to load all of it.",
                end, body.length()));
        return true;
    }

    private String sentText() {
        StringBuilder text = new StringBuilder();
        if (!unresolved.isEmpty()) {
            text.append("Undefined variables: ")
                    .append(unresolved.stream().map(name -> "${" + name + "}").collect(Collectors.joining(", ")))
                    .append("\n\n");
        }
        SentRequest sent = exchange == null ? null : exchange.sent();
        if (sent == null) {
            return text.append("Not available").toString();
        }
        text.append(sent.method()).append(' ').append(sent.uri()).append('\n');
        HeaderRedactor.defaults().redact(sent.headers())
                .forEach((name, values) -> values.forEach(value -> text.append(name).append(": ").append(value).append('\n')));
        return text.toString().stripTrailing();
    }

    private String timelineText() {
        List<RedirectHop> hops = exchange == null ? List.of() : exchange.redirects();
        StringBuilder text = new StringBuilder();
        text.append("Headers received  ").append(data.headersMillis()).append(" ms\n");
        text.append("Total             ").append(data.totalMillis()).append(" ms\n");
        text.append("Attempts          ").append(data.attempts()).append('\n');
        text.append("Redirects         ").append(hops.size());
        for (RedirectHop hop : hops) {
            text.append("\n  ").append(hop.status()).append(' ').append(hop.from()).append(" -> ").append(hop.location());
        }
        if (!hops.isEmpty()) {
            text.append("\n\nHeaders other than Accept, Accept-Charset, Accept-Language, Content-Type and User-Agent")
                    .append(" are dropped when a redirect leaves the origin.");
        }
        return text.toString();
    }

    private void display(String language, String text) {
        viewer.setLanguage(language);
        viewer.setText(text);
    }

    private static String lines(List<KeyValue> items, String separator) {
        return items.stream()
                .map(item -> item.key() + separator + item.value())
                .collect(Collectors.joining("\n"));
    }

    private static boolean looksLikeJson(String body) {
        String trimmed = body.stripLeading();
        return trimmed.startsWith("{") || trimmed.startsWith("[");
    }

    private static String withCount(String title, int count) {
        return count > 0 ? title + " " + count : title;
    }

    private static String label(FailureKind kind) {
        return switch (kind) {
            case INVALID_REQUEST -> "Invalid request";
            case FILE_MISSING -> "File missing";
            case TIMEOUT -> "Timed out";
            case UNKNOWN_HOST -> "Unknown host";
            case CONNECTION -> "Connection failed";
            case TLS -> "TLS error";
            case BODY_TOO_LARGE -> "Response too large";
            case OTHER -> "Error";
        };
    }

    private static String styleFor(int status) {
        if (status >= 200 && status < 300) {
            return "status-ok";
        }
        if (status >= 300 && status < 400) {
            return "status-redirect";
        }
        if (status >= 400) {
            return "status-error";
        }
        return "status-info";
    }

    private static void applyStyle(Node node, String style) {
        node.getStyleClass().removeAll(STATUS_STYLES);
        node.getStyleClass().add(style);
    }

    private static void setWidth(Region region, double width) {
        region.setMinWidth(width);
        region.setPrefWidth(width);
        region.setMaxWidth(width);
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    @FXML
    private void onShowFullBody() {
        fullBody = true;
        renderContent();
    }

    @FXML
    private void onCopy() {
        copyText(currentText());
        flash(copyButton, "Copied");
    }

    @FXML
    private void onSave() {
        String text = currentText();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save response");
        String name = suggestedName();
        chooser.setInitialFileName(name);
        FileChooser.ExtensionFilter json = new FileChooser.ExtensionFilter("JSON", "*.json");
        FileChooser.ExtensionFilter plain = new FileChooser.ExtensionFilter("Text", "*.txt");
        chooser.getExtensionFilters().addAll(json, plain, new FileChooser.ExtensionFilter("All files", "*.*"));
        chooser.setSelectedExtensionFilter(name.endsWith(".json") ? json : plain);
        File file = chooser.showSaveDialog(owner());
        if (file == null) {
            return;
        }
        try {
            Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
            flash(saveButton, "Saved");
        } catch (IOException e) {
            AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Save failed")
                    .message("Could not save the response: " + e.getMessage()).addOwner(owner())
                    .addButton("OK", null).build().show();
        }
    }

    @FXML
    private void onClear() {
        clear();
    }
}
