package io.github.itech_mm.apiro.ui.page.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.assist.FileProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalApplier;
import io.github.itech_mm.apiro.service.assist.ProposalBackupStore;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.editor.McpAuditLogLanguage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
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
import javafx.util.StringConverter;
import org.fxmisc.richtext.CodeArea;

@FxController
public class McpController implements Routable {

    private static final String POLICY_FILE = "mcp-policy.json";
    private static final String AUDIT_FILE = "mcp-audit.jsonl";

    private static final String OPT_DEFAULT = "Default";
    private static final String OPT_ALLOW = "Allow";
    private static final String OPT_BLOCK = "Block";

    private static final String LIMIT_50 = "50";
    private static final String LIMIT_200 = "200";
    private static final String LIMIT_500 = "500";
    private static final String LIMIT_ALL = "All";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private enum TabKind {
        POLICY,
        PROPOSALS,
        LOGS
    }

    private enum ProposalFilter {
        ALL("All"),
        PENDING("Pending"),
        ACCEPTED("Accepted"),
        REJECTED("Rejected"),
        STALE("Stale");

        final String label;

        ProposalFilter(String label) {
            this.label = label;
        }
    }

    private enum LogDecisionFilter {
        ALL("All"),
        ALLOWED("Allowed"),
        BLOCKED("Blocked / Error");

        final String label;

        LogDecisionFilter(String label) {
            this.label = label;
        }
    }

    private enum LogFormat {
        FORMATTED("Formatted"),
        JSONL("JSON");

        final String label;

        LogFormat(String label) {
            this.label = label;
        }
    }

    @FXML
    private StackPane root;

    @FXML
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private ComboBox<OpenProject> projectCombo;

    @FXML
    private Label keyBadge;

    @FXML
    private Button reloadButton;

    @FXML
    private Button saveButton;

    @FXML
    private HBox tabBar;

    @FXML
    private ToggleButton policyTab;

    @FXML
    private ToggleButton proposalsTab;

    @FXML
    private ToggleButton logsTab;

    @FXML
    private StackPane tabHost;

    @Use
    private ProjectSession session;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    private final ProjectRegistry registry = ProjectRegistry.standard();
    private final Path home = registry.home();
    private final FileProposalStore proposalStore = FileProposalStore.at(home);
    private final ProposalBackupStore backupStore = ProposalBackupStore.at(home);
    private final Subscriptions subscriptions = new Subscriptions();
    private final Subscriptions targetSubscriptions = new Subscriptions();

    private final ToggleGroup tabGroup = new ToggleGroup();
    private TabKind activeTab = TabKind.POLICY;

    private ScrollPane policyPane;
    private final Label policyPathHint = new Label();
    private final Label policyOverrideBadge = new Label("Defaults");
    private final CheckBox suppressBodiesBox = new CheckBox("Suppress response bodies");
    private final TextField allowHostsField = new TextField();
    private final VBox envRowsBox = new VBox(8);
    private final Label envEmptyLabel = new Label("No environment overrides configured. Built-in defaults apply to all environments.");
    private final List<EnvRow> envRows = new ArrayList<>();
    private final Map<String, JsonElement> extraProjectFields = new LinkedHashMap<>();
    private final Label policyStatus = new Label();

    private SplitPane proposalsPane;
    private final ObservableList<ProposalSet> visibleProposals = FXCollections.observableArrayList();
    private final List<ProposalSet> allProjectProposals = new ArrayList<>();
    private final ListView<ProposalSet> proposalListView = new ListView<>(visibleProposals);
    private final Label proposalListPlaceholder = new Label("No proposals yet.");
    private ProposalFilter proposalFilter = ProposalFilter.ALL;
    private final VBox proposalDetailContainer = new VBox(8);
    private final VBox proposalEmptyDetail = new VBox(6);
    private final Label proposalTitleLabel = new Label();
    private final Label proposalStatusPill = new Label();
    private final Label proposalMetaLabel = new Label();
    private final VBox proposalChecksBox = new VBox(5);
    private final CodeEditor proposalDiffEditor = new CodeEditor();
    private final ToggleButton proposalWrapToggle = new ToggleButton();
    private final Button acceptProposalButton = new Button("Accept selected");
    private final Button rejectProposalButton = new Button("Reject");
    private final Button undoProposalButton = new Button("Undo AI change");
    private final Label proposalStatusLabel = new Label();
    private final Map<String, CheckBox> proposalCheckboxes = new LinkedHashMap<>();
    private ProposalSet selectedProposal;
    private String currentProposalDiff = "";
    private int diffRenderSeq;
    private boolean syncingProposalSelection;

    private VBox logsPane;
    private final List<JsonObject> allProjectAuditEntries = new ArrayList<>();
    private final TextField logSearchField = new TextField();
    private final Button logClearSearchButton = new Button();
    private final ComboBox<String> logLimitCombo = new ComboBox<>(
            FXCollections.observableArrayList(LIMIT_50, LIMIT_200, LIMIT_500, LIMIT_ALL));
    private final Label logSummaryLabel = new Label();
    private final ToggleButton logWrapToggle = new ToggleButton();
    private final CodeEditor auditLogEditor = new CodeEditor();
    private LogDecisionFilter logDecisionFilter = LogDecisionFilter.ALL;
    private LogFormat logFormat = LogFormat.FORMATTED;
    private String currentAuditText = "";
    private String currentAuditLanguage = McpAuditLogLanguage.ID;
    private int auditRenderSeq;

    private OpenProject target;
    private String projectKey = "";
    private String storedProjectKey = "";
    private boolean registeredInCli;
    private boolean syncingProjects;
    private boolean disposed;

    private static final class EnvRow {
        final HBox root;
        final ComboBox<String> envNameBox;
        final ComboBox<String> accessBox;
        final ComboBox<String> unsafeBox;
        final Map<String, JsonElement> extraFields = new LinkedHashMap<>();

        EnvRow(String name, List<String> knownEnvs, String access, Boolean allowUnsafe, Runnable onRemove) {
            this.envNameBox = new ComboBox<>(FXCollections.observableArrayList(knownEnvs));
            this.envNameBox.setEditable(true);
            this.envNameBox.setPromptText("Environment (e.g. UAT, prod)");
            this.envNameBox.setPrefWidth(180);
            this.envNameBox.setMaxWidth(Double.MAX_VALUE);
            if (name != null && !name.isBlank()) {
                this.envNameBox.getEditor().setText(name);
                this.envNameBox.setValue(name);
            }

            this.accessBox = new ComboBox<>(
                    FXCollections.observableArrayList(OPT_DEFAULT, "none", "read", "execute"));
            this.accessBox.setPrefWidth(120);
            this.accessBox.setValue(normalizeAccessChoice(access));

            this.unsafeBox = new ComboBox<>(
                    FXCollections.observableArrayList(OPT_DEFAULT, OPT_ALLOW, OPT_BLOCK));
            this.unsafeBox.setPrefWidth(120);
            this.unsafeBox.setValue(allowUnsafe == null ? OPT_DEFAULT : (allowUnsafe ? OPT_ALLOW : OPT_BLOCK));

            Button remove = new Button("Remove");
            remove.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
            remove.setMinWidth(Region.USE_PREF_SIZE);
            remove.setOnAction(event -> onRemove.run());

            HBox.setHgrow(this.envNameBox, Priority.ALWAYS);
            this.root = new HBox(8, this.envNameBox, this.accessBox, this.unsafeBox, remove);
            this.root.setAlignment(Pos.CENTER_LEFT);
        }
    }

    @OnInit
    private void init() {
        McpAuditLogLanguage.ensureRegistered();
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

        policyPane = buildPolicyPane();
        proposalsPane = buildProposalsPane();
        logsPane = buildLogsPane();
        tabHost.getChildren().setAll(policyPane, proposalsPane, logsPane);

        policyTab.setToggleGroup(tabGroup);
        policyTab.setUserData(TabKind.POLICY);
        proposalsTab.setToggleGroup(tabGroup);
        proposalsTab.setUserData(TabKind.PROPOSALS);
        logsTab.setToggleGroup(tabGroup);
        logsTab.setUserData(TabKind.LOGS);
        tabGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                tabGroup.selectToggle(oldToggle);
                return;
            }
            switchTab((TabKind) newToggle.getUserData());
        });
        switchTab(TabKind.POLICY);

        subscriptions.on(projectCombo.valueProperty(), (obs, oldValue, newValue) -> onProjectPicked(newValue));
        subscriptions.on(session.projects(), change -> onProjectsChanged());

        prepareTarget(fallback());
        loadAll();
    }

    @Override
    public void onNavigate(Object arguments) {
        if (disposed) {
            return;
        }
        OpenProject current = target;
        if (current == null || !session.projects().contains(current)) {
            prepareTarget(fallback());
        } else {
            syncCombo();
        }
        loadAll();
    }

    @Override
    public void dispose() {
        disposed = true;
        subscriptions.close();
        targetSubscriptions.close();
    }

    @FXML
    private void onSave() {
        saveProjectPolicy();
    }

    @FXML
    private void onReload() {
        loadAll();
    }

    @FXML
    private void onOpenProject() {
        commands.run(Command.OPEN_PROJECT);
    }

    private void switchTab(TabKind next) {
        activeTab = next == null ? TabKind.POLICY : next;
        show(policyPane, activeTab == TabKind.POLICY);
        show(proposalsPane, activeTab == TabKind.PROPOSALS);
        show(logsPane, activeTab == TabKind.LOGS);
        saveButton.setVisible(activeTab == TabKind.POLICY);
        saveButton.setManaged(activeTab == TabKind.POLICY);
        if (activeTab == TabKind.PROPOSALS && selectedProposal != null) {
            scheduleProposalDiffRefresh(currentProposalDiff);
        } else if (activeTab == TabKind.LOGS) {
            scheduleAuditRefresh(currentAuditLanguage, currentAuditText);
        }
    }

    private ScrollPane buildPolicyPane() {
        policyPathHint.setWrapText(true);
        policyPathHint.getStyleClass().add("settings-page-hint");
        HBox.setHgrow(policyPathHint, Priority.ALWAYS);

        policyOverrideBadge.getStyleClass().add("mock-status-pill");
        policyOverrideBadge.setMinWidth(Region.USE_PREF_SIZE);

        HBox banner = new HBox(10, policyPathHint, policyOverrideBadge);
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.getStyleClass().add("mcp-banner");

        Label generalTitle = new Label("General & host allowlist");
        generalTitle.getStyleClass().add("mcp-card-title");

        Label suppressHint = new Label("When enabled, HTTP response bodies are omitted from MCP tool outputs for this project.");
        suppressHint.setWrapText(true);
        suppressHint.getStyleClass().add("settings-page-hint");

        Label hostsLabel = new Label("Allowed hosts (comma-separated, optional)");
        hostsLabel.getStyleClass().add("settings-field-label");
        allowHostsField.getStyleClass().add("mock-field");
        allowHostsField.setPromptText("e.g. api.example.com, localhost");

        VBox generalCard = new VBox(8, generalTitle, suppressBodiesBox, suppressHint, hostsLabel, allowHostsField);
        generalCard.getStyleClass().add("mock-section");

        Label envTitle = new Label("Environment overrides");
        envTitle.getStyleClass().add("mcp-card-title");

        Button addEnv = new Button("+ Add environment");
        addEnv.getStyleClass().add("settings-browse-button");
        addEnv.setOnAction(event -> addEnvironmentRow("", null, null, Map.of()));

        Region envSpacer = new Region();
        HBox.setHgrow(envSpacer, Priority.ALWAYS);
        HBox envHeaderBar = new HBox(8, envTitle, envSpacer, addEnv);
        envHeaderBar.setAlignment(Pos.CENTER_LEFT);

        Label colEnv = new Label("ENVIRONMENT");
        colEnv.getStyleClass().add("mcp-env-header");
        colEnv.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(colEnv, Priority.ALWAYS);

        Label colAccess = new Label("ACCESS LEVEL");
        colAccess.getStyleClass().add("mcp-env-header");
        colAccess.setPrefWidth(120);

        Label colUnsafe = new Label("UNSAFE METHODS");
        colUnsafe.getStyleClass().add("mcp-env-header");
        colUnsafe.setPrefWidth(120);

        Region colAction = new Region();
        colAction.setPrefWidth(62);

        HBox tableHeader = new HBox(8, colEnv, colAccess, colUnsafe, colAction);
        tableHeader.setAlignment(Pos.CENTER_LEFT);

        envEmptyLabel.setWrapText(true);
        envEmptyLabel.getStyleClass().add("settings-page-hint");

        VBox envCard = new VBox(8, envHeaderBar, tableHeader, envEmptyLabel, envRowsBox);
        envCard.getStyleClass().add("mock-section");

        Button clearOverrideButton = new Button("Clear override");
        clearOverrideButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        clearOverrideButton.setOnAction(event -> clearProjectOverride());

        policyStatus.setWrapText(true);
        policyStatus.getStyleClass().add("settings-page-hint");
        HBox.setHgrow(policyStatus, Priority.ALWAYS);

        HBox footer = new HBox(10, policyStatus, clearOverrideButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        VBox inner = new VBox(12, banner, generalCard, envCard, footer);
        inner.setPadding(new Insets(4, 2, 12, 0));

        ScrollPane scroll = new ScrollPane(inner);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        return scroll;
    }

    private SplitPane buildProposalsPane() {
        ToggleGroup filterGroup = new ToggleGroup();
        HBox filterBar = new HBox(4);
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.getStyleClass().add("filter-chip-bar");
        for (ProposalFilter pf : ProposalFilter.values()) {
            ToggleButton chip = new ToggleButton(pf.label);
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(filterGroup);
            chip.setUserData(pf);
            if (pf == ProposalFilter.ALL) {
                chip.setSelected(true);
            }
            filterBar.getChildren().add(chip);
        }
        filterGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                filterGroup.selectToggle(oldToggle);
                return;
            }
            proposalFilter = (ProposalFilter) newToggle.getUserData();
            applyProposalFilter();
        });

        proposalListPlaceholder.getStyleClass().add("settings-page-hint");
        proposalListView.setPlaceholder(proposalListPlaceholder);
        proposalListView.getStyleClass().add("mcp-proposal-list");
        proposalListView.setCellFactory(list -> new ProposalCell());
        proposalListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSet, newSet) -> {
            if (syncingProposalSelection) {
                return;
            }
            if (newSet != null) {
                selectProposal(newSet);
            } else {
                hideProposalDetail();
            }
        });
        VBox.setVgrow(proposalListView, Priority.ALWAYS);

        VBox leftPane = new VBox(8, filterBar, proposalListView);
        leftPane.setMinWidth(240);
        leftPane.setPadding(new Insets(4, 8, 2, 0));

        proposalTitleLabel.getStyleClass().add("mcp-card-title");
        proposalTitleLabel.setWrapText(true);
        HBox.setHgrow(proposalTitleLabel, Priority.ALWAYS);

        proposalStatusPill.getStyleClass().add("mock-status-pill");
        proposalStatusPill.setMinWidth(Region.USE_PREF_SIZE);

        HBox detailHeader = new HBox(8, proposalTitleLabel, proposalStatusPill);
        detailHeader.setAlignment(Pos.CENTER_LEFT);

        proposalMetaLabel.setWrapText(true);
        proposalMetaLabel.getStyleClass().add("settings-page-hint");

        Label checksHeading = new Label("Changes");
        checksHeading.getStyleClass().add("mcp-env-header");

        Button selectAll = new Button("All");
        selectAll.getStyleClass().add("link-button");
        selectAll.setOnAction(event -> setAllProposalChecks(true));

        Button selectNone = new Button("None");
        selectNone.getStyleClass().add("link-button");
        selectNone.setOnAction(event -> setAllProposalChecks(false));

        Region checksSpacer = new Region();
        HBox.setHgrow(checksSpacer, Priority.ALWAYS);
        HBox checksHeader = new HBox(6, checksHeading, checksSpacer, selectAll, selectNone);
        checksHeader.setAlignment(Pos.CENTER_LEFT);

        ScrollPane checksScroll = new ScrollPane(proposalChecksBox);
        checksScroll.setFitToWidth(true);
        checksScroll.setPrefHeight(96);
        checksScroll.setMaxHeight(130);
        checksScroll.getStyleClass().add("mcp-checks-scroll");

        VBox metaCard = new VBox(6, detailHeader, proposalMetaLabel, checksHeader, checksScroll);
        metaCard.getStyleClass().add("mcp-detail-card");

        Label diffLabel = new Label("Preview diff (JSON)");
        diffLabel.getStyleClass().add("settings-field-label");

        Button copyDiffButton = new Button("Copy JSON");
        copyDiffButton.getStyleClass().add("resp-action-button");
        copyDiffButton.setGraphic(icon("icon-copy", true));
        copyDiffButton.setOnAction(event -> copyText(currentProposalDiff, "Copied proposal diff JSON."));

        proposalWrapToggle.setGraphic(icon("icon-wrap", true));
        proposalWrapToggle.getStyleClass().add("filter-chip");
        proposalWrapToggle.setTooltip(new Tooltip("Soft-wrap JSON diff"));
        proposalWrapToggle.setFocusTraversable(false);
        proposalWrapToggle.selectedProperty().addListener((obs, oldV, newV) ->
                applyEditorWrap(proposalDiffEditor, Boolean.TRUE.equals(newV)));

        Region diffSpacer = new Region();
        HBox.setHgrow(diffSpacer, Priority.ALWAYS);
        HBox diffToolbar = new HBox(6, diffLabel, diffSpacer, proposalWrapToggle, copyDiffButton);
        diffToolbar.setAlignment(Pos.CENTER_LEFT);
        diffToolbar.getStyleClass().add("mcp-editor-toolbar");

        EditorStyle.applyInset(proposalDiffEditor);
        proposalDiffEditor.getStyleClass().addAll("override-editor", "mcp-code-editor");
        proposalDiffEditor.setEditable(false);
        proposalDiffEditor.setShowLineNumbers(true);
        proposalDiffEditor.setLanguage("json");
        proposalDiffEditor.setMinHeight(180);
        proposalDiffEditor.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            if (newSkin != null) {
                scheduleProposalDiffRefresh(currentProposalDiff);
            }
        });
        VBox.setVgrow(proposalDiffEditor, Priority.ALWAYS);

        acceptProposalButton.getStyleClass().add("mcp-primary-button");
        acceptProposalButton.setOnAction(event -> acceptSelectedProposal());

        rejectProposalButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        rejectProposalButton.setOnAction(event -> rejectSelectedProposal());

        undoProposalButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        undoProposalButton.setOnAction(event -> undoSelectedProposal());
        show(undoProposalButton, false);

        proposalStatusLabel.setWrapText(true);
        proposalStatusLabel.getStyleClass().add("settings-page-hint");
        HBox.setHgrow(proposalStatusLabel, Priority.ALWAYS);

        HBox actions = new HBox(8, acceptProposalButton, rejectProposalButton, undoProposalButton, proposalStatusLabel);
        actions.setAlignment(Pos.CENTER_LEFT);

        proposalDetailContainer.getChildren().setAll(metaCard, diffToolbar, proposalDiffEditor, actions);
        VBox.setVgrow(proposalDetailContainer, Priority.ALWAYS);

        Label emptyTitle = new Label("Select a proposal");
        emptyTitle.getStyleClass().add("mcp-card-title");
        Label emptyHint = new Label("Pick a proposal from the list to inspect its changes and preview the highlighted JSON diff.");
        emptyHint.setWrapText(true);
        emptyHint.setMaxWidth(360);
        emptyHint.getStyleClass().add("settings-page-hint");
        proposalEmptyDetail.setAlignment(Pos.CENTER);
        proposalEmptyDetail.getChildren().setAll(emptyTitle, emptyHint);

        StackPane rightPane = new StackPane(proposalEmptyDetail, proposalDetailContainer);
        rightPane.setMinWidth(320);
        rightPane.setPadding(new Insets(4, 0, 2, 8));
        show(proposalDetailContainer, false);
        show(proposalEmptyDetail, true);

        SplitPane split = new SplitPane(leftPane, rightPane);
        split.getStyleClass().addAll("main-split", "mcp-split");
        split.setDividerPositions(0.36);
        return split;
    }

    private VBox buildLogsPane() {
        logSearchField.setPromptText("Filter tool, env, decision, code, item ID...");
        logSearchField.getStyleClass().add("tree-search-field");
        logSearchField.setMinWidth(0);
        HBox.setHgrow(logSearchField, Priority.ALWAYS);

        logClearSearchButton.setGraphic(icon("icon-close", true));
        logClearSearchButton.getStyleClass().addAll("icon-button", "icon-button-sm", "tree-search-clear");
        logClearSearchButton.setFocusTraversable(false);
        logClearSearchButton.setVisible(false);
        logClearSearchButton.setManaged(false);
        logClearSearchButton.setOnAction(event -> logSearchField.clear());

        logSearchField.textProperty().addListener((obs, oldV, newV) -> {
            boolean hasText = newV != null && !newV.isEmpty();
            logClearSearchButton.setVisible(hasText);
            logClearSearchButton.setManaged(hasText);
            renderFilteredAuditLog();
        });

        HBox searchBar = new HBox(4, icon("icon-search", true), logSearchField, logClearSearchButton);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.getStyleClass().add("tree-search-bar");
        HBox.setHgrow(searchBar, Priority.ALWAYS);

        ToggleGroup decisionGroup = new ToggleGroup();
        HBox decisionChips = new HBox(4);
        decisionChips.setAlignment(Pos.CENTER_LEFT);
        for (LogDecisionFilter df : LogDecisionFilter.values()) {
            ToggleButton chip = new ToggleButton(df.label);
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(decisionGroup);
            chip.setUserData(df);
            if (df == LogDecisionFilter.ALL) {
                chip.setSelected(true);
            }
            decisionChips.getChildren().add(chip);
        }
        decisionGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                decisionGroup.selectToggle(oldToggle);
                return;
            }
            logDecisionFilter = (LogDecisionFilter) newToggle.getUserData();
            renderFilteredAuditLog();
        });

        logLimitCombo.setValue(LIMIT_200);
        logLimitCombo.setPrefWidth(82);
        logLimitCombo.valueProperty().addListener((obs, oldV, newV) -> renderFilteredAuditLog());

        HBox topRow = new HBox(8, searchBar, decisionChips, logLimitCombo);
        topRow.setAlignment(Pos.CENTER_LEFT);

        logSummaryLabel.getStyleClass().add("mock-rule-meta");
        logSummaryLabel.setMinWidth(Region.USE_PREF_SIZE);

        ToggleGroup formatGroup = new ToggleGroup();
        HBox formatChips = new HBox(4);
        formatChips.setAlignment(Pos.CENTER_LEFT);
        for (LogFormat lf : LogFormat.values()) {
            ToggleButton chip = new ToggleButton(lf.label);
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(formatGroup);
            chip.setUserData(lf);
            if (lf == LogFormat.FORMATTED) {
                chip.setSelected(true);
            }
            formatChips.getChildren().add(chip);
        }
        formatGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                formatGroup.selectToggle(oldToggle);
                return;
            }
            logFormat = (LogFormat) newToggle.getUserData();
            renderFilteredAuditLog();
        });

        logWrapToggle.setGraphic(icon("icon-wrap", true));
        logWrapToggle.getStyleClass().add("filter-chip");
        logWrapToggle.setTooltip(new Tooltip("Soft-wrap log lines"));
        logWrapToggle.setFocusTraversable(false);
        logWrapToggle.selectedProperty().addListener((obs, oldV, newV) ->
                applyEditorWrap(auditLogEditor, Boolean.TRUE.equals(newV)));

        Button copyLogButton = new Button("Copy log");
        copyLogButton.getStyleClass().add("resp-action-button");
        copyLogButton.setGraphic(icon("icon-copy", true));
        copyLogButton.setOnAction(event -> copyText(currentAuditText, "Copied MCP activity log."));

        Button refreshLogButton = new Button("Refresh");
        refreshLogButton.getStyleClass().add("resp-action-button");
        refreshLogButton.setGraphic(icon("icon-refresh", true));
        refreshLogButton.setOnAction(event -> refreshAudit());

        Button clearLogButton = new Button("Clear project log");
        clearLogButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        clearLogButton.setOnAction(event -> clearProjectAudit());

        Region bottomSpacer = new Region();
        HBox.setHgrow(bottomSpacer, Priority.ALWAYS);
        HBox bottomRow = new HBox(8, logSummaryLabel, formatChips, bottomSpacer, logWrapToggle, copyLogButton, refreshLogButton, clearLogButton);
        bottomRow.setAlignment(Pos.CENTER_LEFT);

        VBox toolbar = new VBox(7, topRow, bottomRow);
        toolbar.getStyleClass().add("mcp-log-toolbar");

        EditorStyle.applyInset(auditLogEditor);
        auditLogEditor.getStyleClass().addAll("scenario-log", "mcp-code-editor");
        auditLogEditor.setEditable(false);
        auditLogEditor.setShowLineNumbers(true);
        auditLogEditor.setLanguage(McpAuditLogLanguage.ID);
        auditLogEditor.setMinHeight(200);
        auditLogEditor.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            if (newSkin != null) {
                scheduleAuditRefresh(currentAuditLanguage, currentAuditText);
            }
        });
        VBox.setVgrow(auditLogEditor, Priority.ALWAYS);

        VBox pane = new VBox(8, toolbar, auditLogEditor);
        pane.setPadding(new Insets(4, 0, 2, 0));
        return pane;
    }

    private void onProjectPicked(OpenProject picked) {
        if (!syncingProjects && picked != null && picked != target) {
            prepareTarget(picked);
            loadAll();
        }
    }

    private void onProjectsChanged() {
        if (target == null || !session.projects().contains(target)) {
            prepareTarget(fallback());
            loadAll();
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
        targetSubscriptions.close();
        if (target != null) {
            targetSubscriptions.on(target.projectProperty(), (obs, oldProject, newProject) -> {
                resolveProjectKey();
                syncCombo();
                updateKeyHint();
            });
        }
        boolean open = target != null;
        content.setVisible(open);
        content.setManaged(open);
        emptyState.setVisible(!open);
        emptyState.setManaged(!open);
        reloadButton.setDisable(!open);
        saveButton.setDisable(!open);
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

    private void loadAll() {
        if (target == null) {
            projectKey = "";
            storedProjectKey = "";
            registeredInCli = false;
            keyBadge.setVisible(false);
            keyBadge.setManaged(false);
            clearForm();
            allProjectProposals.clear();
            visibleProposals.clear();
            hideProposalDetail();
            allProjectAuditEntries.clear();
            renderFilteredAuditLog();
            updateTabLabels();
            return;
        }
        resolveProjectKey();
        loadProjectPolicy();
        updateKeyHint();
        refreshProposals();
        refreshAudit();
    }

    private void resolveProjectKey() {
        registeredInCli = false;
        storedProjectKey = "";
        if (target == null) {
            projectKey = "";
            return;
        }
        Path targetFile = target.file() == null ? null : target.file().toAbsolutePath().normalize();
        if (targetFile != null) {
            try {
                for (ProjectRegistry.Entry entry : registry.entries()) {
                    if (entry.file() != null && !entry.file().isBlank()) {
                        Path entryFile = Path.of(entry.file()).toAbsolutePath().normalize();
                        if (entryFile.equals(targetFile)) {
                            projectKey = entry.name();
                            registeredInCli = true;
                            return;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        String name = target.project().name();
        if (name != null && !name.isBlank()) {
            projectKey = name.trim();
        } else if (targetFile != null) {
            String fileName = targetFile.getFileName().toString();
            projectKey = fileName.endsWith(".apiro.json")
                    ? fileName.substring(0, fileName.length() - ".apiro.json".length())
                    : fileName;
        } else {
            projectKey = "";
        }
    }

    private void updateKeyHint() {
        if (projectKey.isEmpty()) {
            keyBadge.setVisible(false);
            keyBadge.setManaged(false);
            policyPathHint.setText("");
            return;
        }
        keyBadge.setText((registeredInCli ? "CLI: " : "Key: ") + projectKey);
        keyBadge.setTooltip(new Tooltip(registeredInCli
                ? "Matched in CLI projects.json"
                : "Not registered in CLI projects.json yet"));
        keyBadge.setVisible(true);
        keyBadge.setManaged(true);

        policyPathHint.setText(home.resolve(POLICY_FILE)
                + "  ·  Global limits stay in Settings → MCP access.");
    }

    private void updateOverrideBadge(boolean hasOverride) {
        policyOverrideBadge.getStyleClass().removeAll("mock-log-status-ok");
        if (hasOverride) {
            policyOverrideBadge.setText("Custom override");
            policyOverrideBadge.getStyleClass().add("mock-log-status-ok");
        } else {
            policyOverrideBadge.setText("Defaults");
        }
    }

    private void updateTabLabels() {
        long pending = allProjectProposals.stream()
                .filter(p -> p.status() == ProposalSet.Status.PENDING)
                .count();
        proposalsTab.setText(pending > 0 ? "Proposals (" + pending + ")" : "Proposals");
        logsTab.setText(allProjectAuditEntries.isEmpty()
                ? "Activity Log"
                : "Activity Log (" + allProjectAuditEntries.size() + ")");
    }

    private void clearForm() {
        extraProjectFields.clear();
        envRows.clear();
        envRowsBox.getChildren().clear();
        syncEnvEmptyState();
        suppressBodiesBox.setSelected(false);
        allowHostsField.clear();
        selectedProposal = null;
    }

    private void syncEnvEmptyState() {
        boolean empty = envRows.isEmpty();
        envEmptyLabel.setVisible(empty);
        envEmptyLabel.setManaged(empty);
    }

    private void loadProjectPolicy() {
        clearForm();
        JsonObject policyRoot = readPolicyRoot();
        if (policyRoot == null) {
            updateOverrideBadge(false);
            return;
        }
        JsonObject projects = policyRoot.has("projects") && policyRoot.get("projects").isJsonObject()
                ? policyRoot.getAsJsonObject("projects") : null;
        if (projects == null) {
            updateOverrideBadge(false);
            setPolicyStatus("No override saved for '" + projectKey + "'. Built-in defaults apply.");
            return;
        }
        String matchedKey = findMatchingKey(projects, projectKey);
        if (matchedKey == null) {
            updateOverrideBadge(false);
            setPolicyStatus("No override saved for '" + projectKey + "'. Built-in defaults apply.");
            return;
        }
        storedProjectKey = matchedKey;
        JsonObject pp = projects.getAsJsonObject(matchedKey);
        if (pp.has("allowHosts") && pp.get("allowHosts").isJsonArray()) {
            List<String> hosts = new ArrayList<>();
            for (JsonElement elem : pp.getAsJsonArray("allowHosts")) {
                if (elem != null && elem.isJsonPrimitive()) {
                    String host = elem.getAsString().trim();
                    if (!host.isEmpty()) {
                        hosts.add(host);
                    }
                }
            }
            allowHostsField.setText(String.join(", ", hosts));
        }
        suppressBodiesBox.setSelected(
                pp.has("suppressBodies") && pp.get("suppressBodies").isJsonPrimitive()
                        && pp.get("suppressBodies").getAsBoolean());
        for (Map.Entry<String, JsonElement> field : pp.entrySet()) {
            String fk = field.getKey();
            if (!"environments".equals(fk) && !"allowHosts".equals(fk) && !"suppressBodies".equals(fk)) {
                extraProjectFields.put(fk, field.getValue().deepCopy());
            }
        }
        if (pp.has("environments") && pp.get("environments").isJsonObject()) {
            JsonObject envs = pp.getAsJsonObject("environments");
            for (Map.Entry<String, JsonElement> envEntry : envs.entrySet()) {
                if (!envEntry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject ep = envEntry.getValue().getAsJsonObject();
                String access = ep.has("access") && ep.get("access").isJsonPrimitive()
                        ? ep.get("access").getAsString() : null;
                Boolean allowUnsafe = ep.has("allowUnsafe") && ep.get("allowUnsafe").isJsonPrimitive()
                        ? ep.get("allowUnsafe").getAsBoolean() : null;
                Map<String, JsonElement> envExtras = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> ef : ep.entrySet()) {
                    String ek = ef.getKey();
                    if (!"access".equals(ek) && !"allowUnsafe".equals(ek)) {
                        envExtras.put(ek, ef.getValue().deepCopy());
                    }
                }
                addEnvironmentRow(envEntry.getKey(), access, allowUnsafe, envExtras);
            }
        }
        updateOverrideBadge(!pp.isEmpty());
        setPolicyStatus("Loaded override for '" + matchedKey + "'.");
    }

    private void saveProjectPolicy() {
        if (target == null || projectKey.isEmpty()) {
            return;
        }
        JsonObject policyRoot = readPolicyRoot();
        if (policyRoot == null) {
            return;
        }
        JsonObject projectObj;
        try {
            projectObj = buildProjectObject();
        } catch (IllegalArgumentException error) {
            setPolicyError(error.getMessage());
            return;
        }
        JsonObject projects = policyRoot.has("projects") && policyRoot.get("projects").isJsonObject()
                ? policyRoot.getAsJsonObject("projects") : new JsonObject();
        String effectiveKey = storedProjectKey.isEmpty() ? projectKey : storedProjectKey;
        String matchedKey = findMatchingKey(projects, effectiveKey);
        if (matchedKey != null && !matchedKey.equals(effectiveKey)) {
            projects.remove(matchedKey);
        }
        if (projectObj.isEmpty()) {
            projects.remove(effectiveKey);
            storedProjectKey = "";
        } else {
            projects.add(effectiveKey, projectObj);
            storedProjectKey = effectiveKey;
        }
        policyRoot.add("projects", projects);
        try {
            AtomicFiles.write(home.resolve(POLICY_FILE), GSON.toJson(policyRoot) + "\n");
            updateOverrideBadge(!projectObj.isEmpty());
            setPolicyStatus(projectObj.isEmpty()
                    ? "Removed empty override for '" + effectiveKey + "'."
                    : "Saved MCP policy override for '" + effectiveKey + "'.");
            if (status != null) {
                status.show("Saved MCP policy for " + effectiveKey + ".");
            }
        } catch (IOException error) {
            setPolicyError("Save failed: " + error.getMessage());
        }
    }

    private void clearProjectOverride() {
        if (target == null || projectKey.isEmpty()) {
            return;
        }
        clearForm();
        saveProjectPolicy();
    }

    private JsonObject buildProjectObject() {
        JsonObject pp = new JsonObject();
        for (Map.Entry<String, JsonElement> extra : extraProjectFields.entrySet()) {
            pp.add(extra.getKey(), extra.getValue().deepCopy());
        }
        JsonObject envsObj = new JsonObject();
        for (EnvRow envRow : envRows) {
            String envName = comboText(envRow.envNameBox);
            if (envName.isEmpty()) {
                throw new IllegalArgumentException("Environment name is required.");
            }
            JsonObject ep = new JsonObject();
            for (Map.Entry<String, JsonElement> extra : envRow.extraFields.entrySet()) {
                ep.add(extra.getKey(), extra.getValue().deepCopy());
            }
            String accessChoice = envRow.accessBox.getValue();
            if (accessChoice != null && !OPT_DEFAULT.equals(accessChoice)) {
                ep.addProperty("access", accessChoice);
            }
            String unsafeChoice = envRow.unsafeBox.getValue();
            if (OPT_ALLOW.equals(unsafeChoice)) {
                ep.addProperty("allowUnsafe", true);
            } else if (OPT_BLOCK.equals(unsafeChoice)) {
                ep.addProperty("allowUnsafe", false);
            }
            envsObj.add(envName, ep);
        }
        if (!envsObj.isEmpty()) {
            pp.add("environments", envsObj);
        }
        String rawHosts = allowHostsField.getText() == null ? "" : allowHostsField.getText();
        JsonArray hostsArr = new JsonArray();
        for (String part : rawHosts.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                hostsArr.add(trimmed);
            }
        }
        if (!hostsArr.isEmpty()) {
            pp.add("allowHosts", hostsArr);
        }
        if (suppressBodiesBox.isSelected()) {
            pp.addProperty("suppressBodies", true);
        }
        return pp;
    }

    private JsonObject readPolicyRoot() {
        Path file = home.resolve(POLICY_FILE);
        if (!Files.isRegularFile(file)) {
            JsonObject empty = new JsonObject();
            empty.add("projects", new JsonObject());
            return empty;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                JsonObject empty = new JsonObject();
                empty.add("projects", new JsonObject());
                return empty;
            }
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (IOException | JsonParseException | IllegalStateException error) {
            setPolicyError("Invalid policy JSON on disk: " + error.getMessage());
            return null;
        }
    }

    private void addEnvironmentRow(String name, String access, Boolean allowUnsafe, Map<String, JsonElement> extras) {
        List<String> knownEnvs = knownEnvironmentNames();
        EnvRow[] holder = new EnvRow[1];
        EnvRow row = new EnvRow(name, knownEnvs, access, allowUnsafe, () -> {
            envRows.remove(holder[0]);
            envRowsBox.getChildren().remove(holder[0].root);
            syncEnvEmptyState();
        });
        row.extraFields.putAll(extras);
        holder[0] = row;
        envRows.add(row);
        envRowsBox.getChildren().add(row.root);
        syncEnvEmptyState();
    }

    private List<String> knownEnvironmentNames() {
        List<String> envs = new ArrayList<>();
        if (target == null) {
            return envs;
        }
        for (Environment env : target.project().environments()) {
            if (env.name() != null && !env.name().isBlank()) {
                envs.add(env.name());
            }
        }
        return envs;
    }

    public void refreshProposalsFromExternal() {
        if (disposed) {
            return;
        }
        refreshProposals();
    }

    private void refreshProposals() {
        allProjectProposals.clear();
        if (target == null || projectKey.isEmpty()) {
            visibleProposals.clear();
            hideProposalDetail();
            updateTabLabels();
            return;
        }
        for (ProposalSet raw : proposalStore.list(null, null)) {
            if (matchesCurrentProject(raw)) {
                allProjectProposals.add(effectiveProposal(raw));
            }
        }
        updateTabLabels();
        applyProposalFilter();
    }

    private void applyProposalFilter() {
        String keepId = selectedProposal == null ? null : selectedProposal.id();
        List<ProposalSet> filtered = new ArrayList<>();
        for (ProposalSet set : allProjectProposals) {
            boolean match = switch (proposalFilter) {
                case ALL -> true;
                case PENDING -> set.status() == ProposalSet.Status.PENDING;
                case ACCEPTED -> set.status() == ProposalSet.Status.ACCEPTED
                        || set.status() == ProposalSet.Status.PARTIAL
                        || set.status() == ProposalSet.Status.AUTO_APPLIED;
                case REJECTED -> set.status() == ProposalSet.Status.REJECTED
                        || set.status() == ProposalSet.Status.UNDONE;
                case STALE -> set.status() == ProposalSet.Status.STALE;
            };
            if (match) {
                filtered.add(set);
            }
        }

        proposalListPlaceholder.setText(allProjectProposals.isEmpty()
                ? "No MCP proposals for '" + projectKey + "'."
                : "No proposals match this filter.");

        syncingProposalSelection = true;
        try {
            visibleProposals.setAll(filtered);
            ProposalSet toSelect = null;
            if (keepId != null) {
                for (ProposalSet set : filtered) {
                    if (keepId.equals(set.id())) {
                        toSelect = set;
                        break;
                    }
                }
            }
            if (toSelect == null && !filtered.isEmpty()) {
                toSelect = filtered.get(0);
            }
            if (toSelect != null) {
                proposalListView.getSelectionModel().select(toSelect);
            } else {
                proposalListView.getSelectionModel().clearSelection();
            }
        } finally {
            syncingProposalSelection = false;
        }

        ProposalSet active = proposalListView.getSelectionModel().getSelectedItem();
        if (active != null) {
            selectProposal(active);
        } else {
            hideProposalDetail();
        }
    }

    private boolean matchesCurrentProject(ProposalSet set) {
        if (set == null || set.project() == null) {
            return false;
        }
        String p = set.project().trim();
        return p.equalsIgnoreCase(projectKey)
                || (!storedProjectKey.isEmpty() && p.equalsIgnoreCase(storedProjectKey));
    }

    private void hideProposalDetail() {
        selectedProposal = null;
        currentProposalDiff = "";
        proposalDiffEditor.setText("");
        show(proposalDetailContainer, false);
        show(proposalEmptyDetail, true);
    }

    private ProposalSet effectiveProposal(ProposalSet raw) {
        try {
            Project project = target != null ? target.project() : null;
            if (project != null && raw.status() == ProposalSet.Status.PENDING
                    && ProposalValidator.isStale(raw, project)) {
                return raw.withStatus(ProposalSet.Status.STALE);
            }
        } catch (RuntimeException ignored) {
        }
        return raw;
    }

    private void selectProposal(ProposalSet set) {
        this.selectedProposal = set;
        proposalCheckboxes.clear();
        proposalChecksBox.getChildren().clear();

        proposalTitleLabel.setText(set.title());
        applyStatusPill(proposalStatusPill, set.status());

        StringBuilder meta = new StringBuilder();
        if (!set.rationale().isBlank()) {
            meta.append(set.rationale());
        }
        if (!set.createdAt().isBlank()) {
            if (!meta.isEmpty()) {
                meta.append("\n");
            }
            meta.append("Created: ").append(set.createdAt().replace('T', ' '));
        }
        if (!set.validation().valid()) {
            if (!meta.isEmpty()) {
                meta.append("\n");
            }
            meta.append("Validation errors: ").append(String.join("; ", set.validation().errors()));
        } else if (!set.validation().warnings().isEmpty()) {
            if (!meta.isEmpty()) {
                meta.append("\n");
            }
            meta.append("Warnings: ").append(String.join("; ", set.validation().warnings()));
        }
        if (set.verification().attempted()) {
            if (!meta.isEmpty()) {
                meta.append("\n");
            }
            meta.append("Verification: ").append(set.verification().environment())
                    .append(" → ").append(set.verification().outcome());
        }
        proposalMetaLabel.setText(meta.toString());
        show(proposalMetaLabel, !meta.isEmpty());

        boolean canDecide = set.status() == ProposalSet.Status.PENDING;
        for (ProposedChange change : set.changes()) {
            CheckBox box = new CheckBox(change.type() + ": "
                    + (change.summary().isBlank() ? change.targetId() : change.summary()));
            box.setWrapText(true);
            box.setSelected(canDecide ? set.validation().valid() : set.acceptedChangeIds().contains(change.id()));
            box.setDisable(!canDecide);
            box.selectedProperty().addListener((obs, oldV, newV) -> updateProposalDiff());
            proposalCheckboxes.put(change.id(), box);
            proposalChecksBox.getChildren().add(box);
        }

        boolean isAutoApplied = set.status() == ProposalSet.Status.AUTO_APPLIED;
        boolean hasBackup = isAutoApplied && backupStore.exists(set.project(), set.id());
        acceptProposalButton.setDisable(!canDecide || !set.validation().valid() || set.changes().isEmpty());
        rejectProposalButton.setDisable(!canDecide);
        show(acceptProposalButton, !isAutoApplied);
        show(rejectProposalButton, !isAutoApplied);
        show(undoProposalButton, isAutoApplied);
        undoProposalButton.setDisable(!hasBackup || target == null);
        String statusHint = switch (set.status()) {
            case STALE -> "Project changed since this proposal was created. Re-propose from MCP.";
            case AUTO_APPLIED -> hasBackup
                    ? "Auto-applied with undo backup available."
                    : "Auto-applied (undo backup not found).";
            case UNDONE -> "Undone back to the snapshot saved before this AI edit.";
            default -> "";
        };
        proposalStatusLabel.setText(statusHint);

        show(proposalEmptyDetail, false);
        show(proposalDetailContainer, true);
        updateProposalDiff();
    }

    private void setAllProposalChecks(boolean selected) {
        if (selectedProposal == null || selectedProposal.status() != ProposalSet.Status.PENDING) {
            return;
        }
        for (CheckBox box : proposalCheckboxes.values()) {
            if (!box.isDisable()) {
                box.setSelected(selected);
            }
        }
        updateProposalDiff();
    }

    private void updateProposalDiff() {
        if (selectedProposal == null) {
            currentProposalDiff = "";
            proposalDiffEditor.setText("");
            return;
        }
        Set<String> checked = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> entry : proposalCheckboxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                checked.add(entry.getKey());
            }
        }
        currentProposalDiff = ProposalApplier.previewDiffJson(selectedProposal, checked);
        scheduleProposalDiffRefresh(currentProposalDiff);
    }

    private void scheduleProposalDiffRefresh(String json) {
        String safe = json == null ? "" : json;
        proposalDiffEditor.setLanguage("json");
        proposalDiffEditor.setText(safe);
        int token = ++diffRenderSeq;
        Platform.runLater(() -> {
            if (disposed || token != diffRenderSeq) {
                return;
            }
            if (!proposalDetailContainer.isVisible() || activeTab != TabKind.PROPOSALS) {
                return;
            }
            EditorStyle.reapply(proposalDiffEditor, true);
            proposalDiffEditor.setLanguage("json");
            if (safe.isEmpty()) {
                proposalDiffEditor.setText("");
            } else {
                proposalDiffEditor.setText("");
                proposalDiffEditor.setText(safe);
            }
            applyEditorWrap(proposalDiffEditor, proposalWrapToggle.isSelected());
            proposalDiffEditor.requestLayout();
        });
    }

    private void acceptSelectedProposal() {
        if (selectedProposal == null || selectedProposal.status() != ProposalSet.Status.PENDING || target == null) {
            return;
        }
        Set<String> acceptedIds = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> entry : proposalCheckboxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                acceptedIds.add(entry.getKey());
            }
        }
        if (acceptedIds.isEmpty()) {
            proposalStatusLabel.setText("Select at least one change to accept.");
            return;
        }
        Path projectFile = target.file();
        try {
            ProjectStore.Opened opened = ProjectStore.open(projectFile);
            if (ProposalValidator.isStale(selectedProposal, opened.project())) {
                proposalStore.save(selectedProposal.withStatus(ProposalSet.Status.STALE));
                proposalStatusLabel.setText("Proposal is stale because the project changed.");
                refreshProposals();
                return;
            }
            Project updated = ProposalApplier.applySelected(
                    opened.project(), selectedProposal.changes(), acceptedIds);
            ProjectStore.save(updated, opened.state(), projectFile);
            target.updateProject(current -> updated);
            ProposalSet.Status nextStatus = acceptedIds.size() == selectedProposal.changes().size()
                    ? ProposalSet.Status.ACCEPTED
                    : ProposalSet.Status.PARTIAL;
            proposalStore.save(selectedProposal.withStatus(
                    nextStatus, List.copyOf(acceptedIds), Instant.now().toString()));
            if (status != null) {
                status.show("Applied " + acceptedIds.size() + " proposed change(s) to "
                        + selectedProposal.project() + ".");
            }
            refreshProposals();
        } catch (IOException | RuntimeException error) {
            proposalStatusLabel.setText("Failed to apply proposal: " + error.getMessage());
        }
    }

    private void rejectSelectedProposal() {
        if (selectedProposal == null || selectedProposal.status() != ProposalSet.Status.PENDING) {
            return;
        }
        ProposalSet rejected = selectedProposal.withStatus(
                ProposalSet.Status.REJECTED, List.of(), Instant.now().toString());
        proposalStore.save(rejected);
        if (status != null) {
            status.show("Rejected proposal '" + rejected.title() + "'.");
        }
        refreshProposals();
    }

    private void undoSelectedProposal() {
        if (selectedProposal == null || selectedProposal.status() != ProposalSet.Status.AUTO_APPLIED || target == null) {
            return;
        }
        Path projectFile = target.file();
        try {
            ProjectStore.Opened opened = ProjectStore.open(projectFile);
            java.util.Optional<Project> snapshot = backupStore.load(
                    selectedProposal.project(), selectedProposal.id(), opened.state());
            if (snapshot.isEmpty()) {
                proposalStatusLabel.setText("Undo backup not found for this proposal.");
                undoProposalButton.setDisable(true);
                return;
            }
            Project restored = snapshot.get();
            ProjectStore.save(restored, opened.state(), projectFile);
            target.updateProject(current -> restored);
            proposalStore.save(selectedProposal.withStatus(
                    ProposalSet.Status.UNDONE, List.of(), Instant.now().toString()));
            if (status != null) {
                status.show("Undid AI change '" + selectedProposal.title() + "' on "
                        + selectedProposal.project() + ".");
            }
            refreshProposals();
        } catch (IOException | RuntimeException error) {
            proposalStatusLabel.setText("Failed to undo AI change: " + error.getMessage());
        }
    }

    private void refreshAudit() {
        allProjectAuditEntries.clear();
        if (target == null || projectKey.isEmpty()) {
            updateTabLabels();
            renderFilteredAuditLog();
            return;
        }
        Path file = home.resolve(AUDIT_FILE);
        if (!Files.isRegularFile(file)) {
            updateTabLabels();
            renderFilteredAuditLog();
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = lines.size() - 1; i >= 0; i--) {
                String trimmed = lines.get(i).trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
                    if (matchesAuditProject(str(obj, "project"))) {
                        allProjectAuditEntries.add(obj);
                    }
                } catch (JsonParseException | IllegalStateException ignored) {
                }
            }
            updateTabLabels();
            renderFilteredAuditLog();
        } catch (IOException error) {
            updateTabLabels();
            logSummaryLabel.setText("Read error");
            currentAuditLanguage = McpAuditLogLanguage.ID;
            currentAuditText = "Could not read MCP audit log: " + error.getMessage();
            scheduleAuditRefresh(currentAuditLanguage, currentAuditText);
        }
    }

    private void renderFilteredAuditLog() {
        if (target == null || projectKey.isEmpty()) {
            logSummaryLabel.setText("0 entries");
            currentAuditLanguage = McpAuditLogLanguage.ID;
            currentAuditText = "";
            scheduleAuditRefresh(currentAuditLanguage, currentAuditText);
            return;
        }
        String query = logSearchField.getText() == null ? "" : logSearchField.getText().trim().toLowerCase(Locale.ROOT);
        int limit = parseLimit(logLimitCombo.getValue());
        List<JsonObject> filtered = new ArrayList<>();
        for (JsonObject entry : allProjectAuditEntries) {
            if (!matchesDecisionFilter(entry)) {
                continue;
            }
            if (!query.isEmpty() && !entry.toString().toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            filtered.add(entry);
            if (limit > 0 && filtered.size() >= limit) {
                break;
            }
        }

        int total = allProjectAuditEntries.size();
        logSummaryLabel.setText(filtered.size() == total
                ? total + " entry(s)"
                : "Showing " + filtered.size() + " of " + total);

        if (logFormat == LogFormat.JSONL) {
            currentAuditLanguage = "json";
            currentAuditText = McpAuditLogLanguage.formatJson(filtered);
        } else {
            currentAuditLanguage = McpAuditLogLanguage.ID;
            currentAuditText = McpAuditLogLanguage.formatEntries(filtered, projectKey);
        }
        scheduleAuditRefresh(currentAuditLanguage, currentAuditText);
    }

    private boolean matchesDecisionFilter(JsonObject entry) {
        if (logDecisionFilter == LogDecisionFilter.ALL) {
            return true;
        }
        String decision = str(entry, "decision").toUpperCase(Locale.ROOT);
        String outcome = str(entry, "outcome").toUpperCase(Locale.ROOT);
        boolean blockedOrError = decision.contains("DENY")
                || decision.contains("BLOCK")
                || outcome.contains("BLOCK")
                || outcome.contains("DEN")
                || outcome.contains("ERR")
                || outcome.contains("FAIL")
                || outcome.contains("INVALID")
                || outcome.contains("TIMEOUT");
        return logDecisionFilter == LogDecisionFilter.BLOCKED ? blockedOrError : !blockedOrError;
    }

    private void scheduleAuditRefresh(String language, String text) {
        String lang = language == null ? McpAuditLogLanguage.ID : language;
        String safe = text == null ? "" : text;
        auditLogEditor.setLanguage(lang);
        auditLogEditor.setText(safe);
        int token = ++auditRenderSeq;
        Platform.runLater(() -> {
            if (disposed || token != auditRenderSeq) {
                return;
            }
            if (activeTab != TabKind.LOGS) {
                return;
            }
            EditorStyle.reapply(auditLogEditor, true);
            auditLogEditor.setLanguage(lang);
            if (safe.isEmpty()) {
                auditLogEditor.setText("");
            } else {
                auditLogEditor.setText("");
                auditLogEditor.setText(safe);
            }
            applyEditorWrap(auditLogEditor, logWrapToggle.isSelected());
            auditLogEditor.requestLayout();
        });
    }

    private void clearProjectAudit() {
        if (target == null || projectKey.isEmpty()) {
            return;
        }
        Path file = home.resolve(AUDIT_FILE);
        if (!Files.isRegularFile(file)) {
            refreshAudit();
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            List<String> kept = new ArrayList<>();
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
                    if (!matchesAuditProject(str(obj, "project"))) {
                        kept.add(trimmed);
                    }
                } catch (JsonParseException | IllegalStateException error) {
                    kept.add(trimmed);
                }
            }
            if (kept.isEmpty()) {
                Files.deleteIfExists(file);
            } else {
                AtomicFiles.write(file, String.join("\n", kept) + "\n");
            }
            refreshAudit();
            if (status != null) {
                status.show("Cleared MCP activity log for " + projectKey + ".");
            }
        } catch (IOException error) {
            if (status != null) {
                status.show("Could not clear MCP log: " + error.getMessage());
            }
        }
    }

    private boolean matchesAuditProject(String proj) {
        if (proj == null || proj.isBlank()) {
            return false;
        }
        String trimmed = proj.trim();
        return trimmed.equalsIgnoreCase(projectKey)
                || (!storedProjectKey.isEmpty() && trimmed.equalsIgnoreCase(storedProjectKey));
    }

    private void copyText(String text, String confirmation) {
        if (text == null || text.isBlank()) {
            return;
        }
        ClipboardContent clipboard = new ClipboardContent();
        clipboard.putString(text);
        Clipboard.getSystemClipboard().setContent(clipboard);
        if (status != null) {
            status.show(confirmation);
        }
    }

    private void setPolicyStatus(String message) {
        policyStatus.getStyleClass().remove("settings-error");
        if (!policyStatus.getStyleClass().contains("settings-page-hint")) {
            policyStatus.getStyleClass().add("settings-page-hint");
        }
        policyStatus.setText(message);
    }

    private void setPolicyError(String message) {
        policyStatus.getStyleClass().remove("settings-page-hint");
        if (!policyStatus.getStyleClass().contains("settings-error")) {
            policyStatus.getStyleClass().add("settings-error");
        }
        policyStatus.setText(message);
    }

    private static final class ProposalCell extends ListCell<ProposalSet> {
        private final Label title = new Label();
        private final Label pill = new Label();
        private final Label meta = new Label();
        private final HBox top = new HBox(6, title, pill);
        private final VBox box = new VBox(3, top, meta);

        ProposalCell() {
            title.getStyleClass().add("mcp-proposal-title");
            title.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(title, Priority.ALWAYS);
            pill.getStyleClass().add("mock-status-pill");
            pill.setMinWidth(Region.USE_PREF_SIZE);
            top.setAlignment(Pos.CENTER_LEFT);
            meta.getStyleClass().add("mcp-proposal-meta");
        }

        @Override
        protected void updateItem(ProposalSet item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            title.setText(item.title());
            applyStatusPill(pill, item.status());
            String date = item.createdAt().length() >= 10 ? item.createdAt().substring(0, 10) : item.createdAt();
            meta.setText(item.changes().size() + " change(s)" + (date.isBlank() ? "" : "  ·  " + date));
            setText(null);
            setGraphic(box);
        }
    }

    private static void applyStatusPill(Label pill, ProposalSet.Status status) {
        pill.getStyleClass().removeAll("mock-log-status-ok", "mock-log-status-miss", "mock-log-status-err");
        pill.setText(status.name());
        switch (status) {
            case ACCEPTED, AUTO_APPLIED -> pill.getStyleClass().add("mock-log-status-ok");
            case REJECTED -> pill.getStyleClass().add("mock-log-status-err");
            case PARTIAL, STALE, UNDONE -> pill.getStyleClass().add("mock-log-status-miss");
            case PENDING -> {
            }
        }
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

    private static Region icon(String styleClass, boolean small) {
        Region region = new Region();
        region.getStyleClass().add("icon");
        if (small) {
            region.getStyleClass().add("icon-sm");
        }
        region.getStyleClass().add(styleClass);
        return region;
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static int parseLimit(String value) {
        if (value == null || LIMIT_ALL.equals(value)) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException error) {
            return 200;
        }
    }

    private static String findMatchingKey(JsonObject obj, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        String lower = candidate.trim().toLowerCase(Locale.ROOT);
        for (String key : obj.keySet()) {
            if (key.trim().toLowerCase(Locale.ROOT).equals(lower)) {
                return key;
            }
        }
        return null;
    }

    private static String displayName(OpenProject project) {
        String name = project.project().name();
        return name.isBlank() ? project.file().getFileName().toString() : name;
    }

    private static String comboText(ComboBox<String> box) {
        if (box.isEditable()) {
            String typed = box.getEditor().getText();
            if (typed != null) {
                return typed.trim();
            }
        }
        String value = box.getValue();
        return value == null ? "" : value.trim();
    }

    private static String normalizeAccessChoice(String raw) {
        if (raw == null || raw.isBlank()) {
            return OPT_DEFAULT;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "none", "blocked", "deny" -> "none";
            case "read", "readonly", "read-only" -> "read";
            case "execute", "exec", "run" -> "execute";
            default -> OPT_DEFAULT;
        };
    }

    private static String str(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
    }
}
