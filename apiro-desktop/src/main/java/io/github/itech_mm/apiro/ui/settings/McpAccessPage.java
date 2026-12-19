package io.github.itech_mm.apiro.ui.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.FileProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalApplier;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.EditorStyle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Desktop "MCP access" settings page: license presence, client config copy (CodeEditor),
 * form-based local mcp-policy.json editor with optional JSON CodeEditor tab,
 * and recent mcp-audit.jsonl viewer/clear.
 */
final class McpAccessPage {

    private static final String POLICY_FILE = "mcp-policy.json";
    private static final String AUDIT_FILE = "mcp-audit.jsonl";
    private static final String LICENSE_FILE = "license.token";
    private static final String ENV_LICENSE = "APIRO_LICENSE_TOKEN";

    private static final int DEFAULT_TIMEOUT_SECONDS = 120;
    private static final int DEFAULT_MAX_CONCURRENT_RUNS = 2;
    private static final int DEFAULT_OUTPUT_BYTES = 65536;
    private static final int DEFAULT_MAX_SENDS = 500;
    private static final int DEFAULT_RATE_LIMIT = 60;

    private static final String OPT_DEFAULT = "Default";
    private static final String OPT_ALLOW = "Allow";
    private static final String OPT_BLOCK = "Block";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path home;
    private final ProjectRegistry registry;
    private final AppStatus status;
    private final SettingsPage page;

    // Client config section
    private final ComboBox<String> projectBox = new ComboBox<>();
    private final ComboBox<String> profileBox = new ComboBox<>(
            FXCollections.observableArrayList("explore", "test", "build", "full"));
    private final ComboBox<String> clientBox = new ComboBox<>(
            FXCollections.observableArrayList("claude-desktop", "claude-code", "cursor", "vscode", "generic"));
    private final CodeEditor snippetEditor = new CodeEditor();

    // Policy section mode tabs
    private final ToggleGroup policyModeGroup = new ToggleGroup();
    private final ToggleButton formTab = new ToggleButton("Form");
    private final ToggleButton jsonTab = new ToggleButton("JSON");
    private final VBox formPane = new VBox(10);
    private final VBox jsonPane = new VBox(6);
    private final Button formatJsonButton = new Button("Format JSON");
    private final CodeEditor policyEditor = new CodeEditor();
    private final Label policyStatus = new Label();
    private boolean switchingTab;

    // Policy form controls: limits
    private final Spinner<Integer> timeoutSpinner = intSpinner(1, 3600, DEFAULT_TIMEOUT_SECONDS, 10);
    private final Spinner<Integer> concurrencySpinner = intSpinner(1, 32, DEFAULT_MAX_CONCURRENT_RUNS, 1);
    private final Spinner<Integer> outputBytesSpinner = intSpinner(1024, 10_485_760, DEFAULT_OUTPUT_BYTES, 4096);
    private final Spinner<Integer> maxSendsSpinner = intSpinner(1, 100_000, DEFAULT_MAX_SENDS, 50);
    private final Spinner<Integer> rateLimitSpinner = intSpinner(1, 10_000, DEFAULT_RATE_LIMIT, 10);

    // Policy form controls: project overrides
    private final ComboBox<String> addProjectBox = new ComboBox<>();
    private final VBox projectCardsBox = new VBox(8);
    private final List<ProjectRow> projectRows = new ArrayList<>();
    private final Map<String, JsonElement> extraRootFields = new LinkedHashMap<>();

    // Proposals inbox section
    private final FileProposalStore proposalStore;
    private final VBox proposalsList = new VBox(6);
    private final VBox proposalDetailBox = new VBox(8);
    private final Label proposalMetaLabel = new Label();
    private final VBox proposalChecksBox = new VBox(4);
    private final CodeEditor proposalDiffEditor = new CodeEditor();
    private final Button acceptProposalButton = new Button("Accept selected");
    private final Button rejectProposalButton = new Button("Reject");
    private final Label proposalStatusLabel = new Label();
    private final Map<String, CheckBox> proposalCheckboxes = new LinkedHashMap<>();
    private ProposalSet selectedProposal;

    // Audit section
    private final VBox auditList = new VBox(4);

    private static final class EnvRow {
        final HBox root;
        final ComboBox<String> envNameBox;
        final ComboBox<String> accessBox;
        final ComboBox<String> unsafeBox;
        final Map<String, JsonElement> extraFields = new LinkedHashMap<>();

        EnvRow(String name, List<String> knownEnvs, String access, Boolean allowUnsafe, Runnable onRemove) {
            this.envNameBox = new ComboBox<>(FXCollections.observableArrayList(knownEnvs));
            this.envNameBox.setEditable(true);
            this.envNameBox.setPromptText("Environment (e.g. prod)");
            this.envNameBox.setPrefWidth(150);
            this.envNameBox.setMaxWidth(Double.MAX_VALUE);
            if (name != null && !name.isBlank()) {
                this.envNameBox.getEditor().setText(name);
                this.envNameBox.setValue(name);
            }

            this.accessBox = new ComboBox<>(
                    FXCollections.observableArrayList(OPT_DEFAULT, "none", "read", "execute"));
            this.accessBox.setPrefWidth(108);
            String normalizedAccess = normalizeAccessChoice(access);
            this.accessBox.setValue(normalizedAccess);

            this.unsafeBox = new ComboBox<>(
                    FXCollections.observableArrayList(OPT_DEFAULT, OPT_ALLOW, OPT_BLOCK));
            this.unsafeBox.setPrefWidth(104);
            this.unsafeBox.setValue(allowUnsafe == null ? OPT_DEFAULT : (allowUnsafe ? OPT_ALLOW : OPT_BLOCK));

            Button remove = new Button("Remove");
            remove.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
            remove.setOnAction(event -> onRemove.run());

            HBox.setHgrow(this.envNameBox, Priority.ALWAYS);
            this.root = new HBox(8, this.envNameBox, this.accessBox, this.unsafeBox, remove);
            this.root.setAlignment(Pos.CENTER_LEFT);
        }
    }

    private static final class ProjectRow {
        final String projectName;
        final VBox card;
        final CheckBox suppressBodiesBox;
        final TextField allowHostsField;
        final VBox envRowsBox;
        final List<EnvRow> envRows = new ArrayList<>();
        final List<String> knownEnvs;
        final Map<String, JsonElement> extraFields = new LinkedHashMap<>();

        ProjectRow(String projectName, List<String> knownEnvs, Runnable onRemoveProject) {
            this.projectName = projectName;
            this.knownEnvs = List.copyOf(knownEnvs);

            Label title = new Label(projectName);
            title.getStyleClass().add("plugin-card-title");

            this.suppressBodiesBox = new CheckBox("Suppress response bodies");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Button removeProject = new Button("Remove");
            removeProject.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
            removeProject.setOnAction(event -> onRemoveProject.run());

            HBox header = new HBox(10, title, this.suppressBodiesBox, spacer, removeProject);
            header.setAlignment(Pos.CENTER_LEFT);

            Label hostsLabel = new Label("Allowed hosts (comma-separated, optional)");
            hostsLabel.getStyleClass().add("settings-page-hint");
            this.allowHostsField = new TextField();
            this.allowHostsField.setPromptText("e.g. api.example.com, localhost");

            Label envLabel = new Label("Environment overrides (name · access · unsafe methods)");
            envLabel.getStyleClass().add("settings-page-hint");

            this.envRowsBox = new VBox(6);

            Button addEnv = new Button("+ Add environment");
            addEnv.getStyleClass().add("link-button");
            addEnv.setOnAction(event -> addEnvironment("", null, null, Map.of()));

            this.card = new VBox(6, header, hostsLabel, this.allowHostsField, envLabel, this.envRowsBox, addEnv);
            this.card.getStyleClass().add("mock-section");
        }

        void addEnvironment(String name, String access, Boolean allowUnsafe, Map<String, JsonElement> extras) {
            EnvRow[] holder = new EnvRow[1];
            EnvRow row = new EnvRow(name, knownEnvs, access, allowUnsafe, () -> {
                envRows.remove(holder[0]);
                envRowsBox.getChildren().remove(holder[0].root);
            });
            row.extraFields.putAll(extras);
            holder[0] = row;
            envRows.add(row);
            envRowsBox.getChildren().add(row.root);
        }
    }

    McpAccessPage(AppStatus status) {
        this.status = status;
        this.registry = ProjectRegistry.standard();
        this.home = registry.home();
        this.proposalStore = FileProposalStore.at(this.home);

        List<String> projectNames = loadRegisteredProjectNames();
        projectBox.setItems(FXCollections.observableArrayList(projectNames));
        projectBox.setEditable(true);
        projectBox.setPromptText("Project name");
        if (!projectNames.isEmpty()) {
            projectBox.setValue(projectNames.get(0));
            projectBox.getEditor().setText(projectNames.get(0));
        }

        addProjectBox.setItems(FXCollections.observableArrayList(projectNames));
        addProjectBox.setEditable(true);
        addProjectBox.setPromptText("Select or type project name");

        VBox content = new VBox(14);
        content.getChildren().addAll(
                licenseSection(),
                clientConfigSection(),
                policySection(),
                proposalsSection(),
                auditSection());
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox root = new VBox(scroll);
        VBox.setVgrow(root, Priority.ALWAYS);
        this.page = new SettingsPage("MCP access", root);

        profileBox.setValue("test");
        clientBox.setValue("claude-desktop");
        refreshSnippet(comboText(projectBox));
        loadPolicy();
        refreshProposals();
        refreshAudit();
    }

    SettingsPage page() {
        return page;
    }

    private VBox licenseSection() {
        Label heading = sectionTitle("License status");
        String envToken = System.getenv(ENV_LICENSE);
        Path localToken = home.resolve(LICENSE_FILE);
        String summary;
        if (envToken != null && !envToken.isBlank()) {
            summary = "Token detected in environment variable " + ENV_LICENSE + " (value hidden).";
        } else if (Files.isRegularFile(localToken)) {
            summary = "Token file present at " + localToken + " (value hidden).";
        } else {
            summary = "No license token configured. Set " + ENV_LICENSE
                    + " or place a token file at " + localToken + ".";
        }
        Label info = new Label(summary);
        info.setWrapText(true);
        info.getStyleClass().add("settings-page-hint");
        return new VBox(4, heading, info);
    }

    private VBox clientConfigSection() {
        Label heading = sectionTitle("Client configuration");
        projectBox.getEditor().textProperty().addListener((obs, old, next) ->
                refreshSnippet(next == null ? "" : next.trim()));
        projectBox.valueProperty().addListener((obs, old, next) ->
                refreshSnippet(next == null ? comboText(projectBox) : next.trim()));
        profileBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());
        clientBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());

        Button copy = new Button("Copy");
        copy.getStyleClass().add("settings-browse-button");
        copy.setOnAction(event -> {
            ClipboardContent clip = new ClipboardContent();
            clip.putString(snippetEditor.getText());
            Clipboard.getSystemClipboard().setContent(clip);
            if (status != null) {
                status.show("Copied MCP client configuration.");
            }
        });

        HBox controls = new HBox(8,
                new Label("Project"), projectBox,
                new Label("Profile"), profileBox,
                new Label("Client"), clientBox,
                copy);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(projectBox, Priority.ALWAYS);

        EditorStyle.applyInset(snippetEditor);
        snippetEditor.getStyleClass().add("override-editor");
        snippetEditor.setEditable(false);
        snippetEditor.setShowLineNumbers(false);
        snippetEditor.setLanguage("json");
        snippetEditor.setMinHeight(120);
        snippetEditor.setPrefHeight(165);

        return new VBox(6, heading, controls, snippetEditor);
    }

    private VBox policySection() {
        Label heading = sectionTitle("Local policy (" + home.resolve(POLICY_FILE) + ")");
        Label hint = new Label(
                "Configure execution limits and per-project overrides with the form, or switch to the JSON code editor.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-page-hint");

        formTab.setToggleGroup(policyModeGroup);
        jsonTab.setToggleGroup(policyModeGroup);
        formTab.getStyleClass().add("plugin-tab");
        jsonTab.getStyleClass().add("plugin-tab");
        formTab.setSelected(true);

        HBox tabs = new HBox(4, formTab, jsonTab);
        tabs.getStyleClass().add("plugin-tabs");

        Region tabSpacer = new Region();
        HBox.setHgrow(tabSpacer, Priority.ALWAYS);

        formatJsonButton.getStyleClass().add("link-button");
        formatJsonButton.setVisible(false);
        formatJsonButton.setManaged(false);
        formatJsonButton.setOnAction(event -> formatPolicyJson());

        HBox modeBar = new HBox(8, tabs, tabSpacer, formatJsonButton);
        modeBar.setAlignment(Pos.CENTER_LEFT);

        buildFormPane();
        buildJsonPane();

        policyModeGroup.selectedToggleProperty().addListener((obs, prev, next) -> {
            if (switchingTab) {
                return;
            }
            if (next == null) {
                switchingTab = true;
                (prev == null ? formTab : prev).setSelected(true);
                switchingTab = false;
                return;
            }
            if (next == jsonTab) {
                try {
                    String json = serializeFormToJson();
                    policyEditor.setText(json);
                    showJsonTab();
                    setPolicyStatus("Synced from form.");
                } catch (IllegalArgumentException error) {
                    switchingTab = true;
                    formTab.setSelected(true);
                    switchingTab = false;
                    setPolicyError(error.getMessage());
                }
            } else {
                String raw = policyEditor.getText() == null ? "" : policyEditor.getText().trim();
                try {
                    JsonObject obj = raw.isEmpty() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
                    applyJsonToForm(obj);
                    showFormTab();
                    setPolicyStatus("Synced from JSON.");
                } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
                    switchingTab = true;
                    jsonTab.setSelected(true);
                    switchingTab = false;
                    setPolicyError("Fix JSON before switching to Form: " + error.getMessage());
                }
            }
        });

        Button save = new Button("Save policy");
        save.getStyleClass().add("settings-browse-button");
        save.setOnAction(event -> savePolicy());

        Button reload = new Button("Reload");
        reload.getStyleClass().add("link-button");
        reload.setOnAction(event -> loadPolicy());

        policyStatus.getStyleClass().add("settings-page-hint");
        HBox bar = new HBox(8, save, reload, policyStatus);
        bar.setAlignment(Pos.CENTER_LEFT);

        return new VBox(8, heading, hint, modeBar, formPane, jsonPane, bar);
    }

    private void buildFormPane() {
        Label limitsTitle = new Label("Execution limits");
        limitsTitle.getStyleClass().add("plugin-card-title");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(190);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);

        addLimitRow(grid, 0, "Request timeout (seconds)", timeoutSpinner);
        addLimitRow(grid, 1, "Max concurrent runs", concurrencySpinner);
        addLimitRow(grid, 2, "Max output size (bytes)", outputBytesSpinner);
        addLimitRow(grid, 3, "Max sends per session", maxSendsSpinner);
        addLimitRow(grid, 4, "Rate limit (requests / min)", rateLimitSpinner);

        VBox limitsCard = new VBox(8, limitsTitle, grid);
        limitsCard.getStyleClass().add("mock-section");

        Label projectsTitle = new Label("Project overrides");
        projectsTitle.getStyleClass().add("plugin-card-title");

        Button addProject = new Button("Add project");
        addProject.getStyleClass().add("settings-browse-button");
        addProject.setOnAction(event -> {
            String name = comboText(addProjectBox);
            if (name.isEmpty()) {
                setPolicyError("Select or type a project name to add.");
                return;
            }
            if (hasProjectRow(name)) {
                setPolicyError("Project '" + name + "' is already in the list.");
                return;
            }
            addProjectRow(name, List.of(), false, Map.of());
            addProjectBox.getEditor().clear();
            addProjectBox.setValue(null);
            renderProjectCardsEmptyState();
            setPolicyStatus("Added project override for '" + name + "'. Remember to save.");
        });

        HBox addBar = new HBox(8, addProjectBox, addProject);
        addBar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(addProjectBox, Priority.ALWAYS);

        formPane.getChildren().setAll(limitsCard, projectsTitle, addBar, projectCardsBox);
    }

    private void buildJsonPane() {
        EditorStyle.applyInset(policyEditor);
        policyEditor.getStyleClass().add("override-editor");
        policyEditor.setEditable(true);
        policyEditor.setShowLineNumbers(true);
        policyEditor.setLanguage("json");
        policyEditor.setMinHeight(220);
        policyEditor.setPrefHeight(280);

        jsonPane.getChildren().setAll(policyEditor);
        jsonPane.setVisible(false);
        jsonPane.setManaged(false);
    }

    private void showFormTab() {
        formPane.setVisible(true);
        formPane.setManaged(true);
        jsonPane.setVisible(false);
        jsonPane.setManaged(false);
        formatJsonButton.setVisible(false);
        formatJsonButton.setManaged(false);
    }

    private void showJsonTab() {
        formPane.setVisible(false);
        formPane.setManaged(false);
        jsonPane.setVisible(true);
        jsonPane.setManaged(true);
        formatJsonButton.setVisible(true);
        formatJsonButton.setManaged(true);
    }

    private VBox proposalsSection() {
        Label heading = sectionTitle("Proposals inbox");
        Button refresh = new Button("Refresh");
        refresh.getStyleClass().add("link-button");
        refresh.setOnAction(event -> refreshProposals());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, heading, spacer, refresh);
        header.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label(
                "Review proposed MCP changes before applying them to a project. Select which changes to accept.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-page-hint");

        EditorStyle.applyInset(proposalDiffEditor);
        proposalDiffEditor.getStyleClass().add("override-editor");
        proposalDiffEditor.setEditable(false);
        proposalDiffEditor.setShowLineNumbers(true);
        proposalDiffEditor.setLanguage("json");
        proposalDiffEditor.setMinHeight(140);
        proposalDiffEditor.setPrefHeight(190);

        proposalMetaLabel.setWrapText(true);
        proposalMetaLabel.getStyleClass().add("settings-page-hint");

        acceptProposalButton.getStyleClass().add("settings-browse-button");
        acceptProposalButton.setOnAction(event -> acceptSelectedProposal());

        rejectProposalButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        rejectProposalButton.setOnAction(event -> rejectSelectedProposal());

        proposalStatusLabel.getStyleClass().add("settings-page-hint");
        HBox actions = new HBox(8, acceptProposalButton, rejectProposalButton, proposalStatusLabel);
        actions.setAlignment(Pos.CENTER_LEFT);

        proposalDetailBox.getStyleClass().add("mock-section");
        proposalDetailBox.getChildren().setAll(
                proposalMetaLabel,
                proposalChecksBox,
                proposalDiffEditor,
                actions);
        proposalDetailBox.setVisible(false);
        proposalDetailBox.setManaged(false);

        return new VBox(6, header, hint, proposalsList, proposalDetailBox);
    }

    private void refreshProposals() {
        proposalsList.getChildren().clear();
        List<ProposalSet> all = proposalStore.list(null, null);
        if (all.isEmpty()) {
            Label empty = new Label("No MCP proposals waiting for review.");
            empty.getStyleClass().add("settings-page-hint");
            proposalsList.getChildren().add(empty);
            selectedProposal = null;
            proposalDetailBox.setVisible(false);
            proposalDetailBox.setManaged(false);
            return;
        }
        int shown = 0;
        for (ProposalSet raw : all) {
            if (shown >= 20) {
                break;
            }
            ProposalSet effective = effectiveProposal(raw);
            Button row = new Button("[" + effective.status().name() + "]  "
                    + effective.title() + "  ·  " + effective.project()
                    + "  (" + effective.changes().size() + " change(s))");
            row.setMaxWidth(Double.MAX_VALUE);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("link-button");
            row.setOnAction(event -> selectProposal(effective));
            proposalsList.getChildren().add(row);
            shown++;
        }
        if (selectedProposal != null) {
            String targetId = selectedProposal.id();
            String targetProj = selectedProposal.project();
            proposalStore.find(targetProj, targetId)
                    .map(this::effectiveProposal)
                    .ifPresentOrElse(this::selectProposal, () -> {
                        selectedProposal = null;
                        proposalDetailBox.setVisible(false);
                        proposalDetailBox.setManaged(false);
                    });
        }
    }

    private ProposalSet effectiveProposal(ProposalSet raw) {
        try {
            ProjectRegistry.Entry entry = registry.find(raw.project()).orElse(null);
            if (entry != null && entry.file() != null && !entry.file().isBlank()) {
                Project project = ProjectStore.open(Path.of(entry.file())).project();
                if (raw.status() == ProposalSet.Status.PENDING && ProposalValidator.isStale(raw, project)) {
                    return raw.withStatus(ProposalSet.Status.STALE);
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return raw;
    }

    private void selectProposal(ProposalSet set) {
        this.selectedProposal = set;
        proposalCheckboxes.clear();
        proposalChecksBox.getChildren().clear();

        StringBuilder meta = new StringBuilder();
        meta.append(set.title()).append("  ·  ").append(set.status().name());
        if (!set.rationale().isBlank()) {
            meta.append("\n").append(set.rationale());
        }
        if (!set.validation().valid()) {
            meta.append("\nValidation errors: ").append(String.join("; ", set.validation().errors()));
        } else if (!set.validation().warnings().isEmpty()) {
            meta.append("\nWarnings: ").append(String.join("; ", set.validation().warnings()));
        }
        if (set.verification().attempted()) {
            meta.append("\nVerification: ").append(set.verification().environment())
                    .append(" → ").append(set.verification().outcome());
        }
        proposalMetaLabel.setText(meta.toString());

        boolean canDecide = set.status() == ProposalSet.Status.PENDING;
        for (ProposedChange change : set.changes()) {
            CheckBox box = new CheckBox(change.type() + ": "
                    + (change.summary().isBlank() ? change.targetId() : change.summary()));
            box.setSelected(canDecide ? set.validation().valid() : set.acceptedChangeIds().contains(change.id()));
            box.setDisable(!canDecide);
            box.selectedProperty().addListener((obs, oldV, newV) -> updateProposalDiff());
            proposalCheckboxes.put(change.id(), box);
            proposalChecksBox.getChildren().add(box);
        }

        acceptProposalButton.setDisable(!canDecide || !set.validation().valid() || set.changes().isEmpty());
        rejectProposalButton.setDisable(!canDecide);
        proposalStatusLabel.setText(set.status() == ProposalSet.Status.STALE
                ? "Project changed since this proposal was created. Re-propose from MCP."
                : "");
        updateProposalDiff();
        proposalDetailBox.setVisible(true);
        proposalDetailBox.setManaged(true);
    }

    private void updateProposalDiff() {
        if (selectedProposal == null) {
            proposalDiffEditor.setText("");
            return;
        }
        Set<String> checked = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> entry : proposalCheckboxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                checked.add(entry.getKey());
            }
        }
        proposalDiffEditor.setText(ProposalApplier.previewDiffJson(selectedProposal, checked));
    }

    private void acceptSelectedProposal() {
        if (selectedProposal == null || selectedProposal.status() != ProposalSet.Status.PENDING) {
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
        ProjectRegistry.Entry entry = registry.find(selectedProposal.project()).orElse(null);
        if (entry == null || entry.file() == null || entry.file().isBlank()) {
            proposalStatusLabel.setText("Project '" + selectedProposal.project() + "' is not registered.");
            return;
        }
        Path projectFile = Path.of(entry.file());
        try {
            ProjectStore.Opened opened = ProjectStore.open(projectFile);
            if (ProposalValidator.isStale(selectedProposal, opened.project())) {
                ProposalSet stale = selectedProposal.withStatus(ProposalSet.Status.STALE);
                proposalStore.save(stale);
                proposalStatusLabel.setText("Proposal is stale because the project changed.");
                refreshProposals();
                return;
            }
            Project updated = ProposalApplier.applySelected(
                    opened.project(), selectedProposal.changes(), acceptedIds);
            ProjectStore.save(updated, opened.state(), projectFile);
            ProposalSet.Status nextStatus = acceptedIds.size() == selectedProposal.changes().size()
                    ? ProposalSet.Status.ACCEPTED
                    : ProposalSet.Status.PARTIAL;
            ProposalSet decided = selectedProposal.withStatus(
                    nextStatus, List.copyOf(acceptedIds), Instant.now().toString());
            proposalStore.save(decided);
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

    private VBox auditSection() {
        Label heading = sectionTitle("Recent MCP activity");
        Button refresh = new Button("Refresh");
        refresh.getStyleClass().add("link-button");
        refresh.setOnAction(event -> refreshAudit());

        Button clear = new Button("Clear MCP log");
        clear.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        clear.setOnAction(event -> {
            try {
                Files.deleteIfExists(home.resolve(AUDIT_FILE));
                refreshAudit();
                if (status != null) {
                    status.show("Cleared MCP audit log.");
                }
            } catch (IOException error) {
                if (status != null) {
                    status.show("Could not clear MCP log: " + error.getMessage());
                }
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, heading, spacer, refresh, clear);
        header.setAlignment(Pos.CENTER_LEFT);
        return new VBox(6, header, auditList);
    }

    private void refreshSnippet() {
        refreshSnippet(comboText(projectBox));
    }

    private void refreshSnippet(String rawProject) {
        String project = rawProject == null ? "" : rawProject.trim();
        String profile = profileBox.getValue() == null ? "test" : profileBox.getValue();
        String client = clientBox.getValue() == null ? "generic" : clientBox.getValue();
        List<String> args = new ArrayList<>();
        args.add("mcp");
        args.add("serve");
        if (!project.isEmpty()) {
            args.add("--project");
            args.add(project);
        }
        args.add("--profile");
        args.add(profile);

        if ("claude-code".equals(client)) {
            snippetEditor.setLanguage("plaintext");
            snippetEditor.setText("claude mcp add apiro -e APIRO_LICENSE_TOKEN=<your-token> -- apiro "
                    + String.join(" ", args));
            return;
        }
        Map<String, Object> server = new LinkedHashMap<>();
        if ("vscode".equals(client)) {
            server.put("type", "stdio");
        }
        server.put("command", "apiro");
        server.put("args", args);
        server.put("env", Map.of("APIRO_LICENSE_TOKEN", "<your-token>"));
        String rootKey = "vscode".equals(client) ? "servers" : "mcpServers";
        snippetEditor.setLanguage("json");
        snippetEditor.setText(GSON.toJson(Map.of(rootKey, Map.of("apiro", server))));
    }

    private void loadPolicy() {
        Path file = home.resolve(POLICY_FILE);
        if (!Files.isRegularFile(file)) {
            applyJsonToForm(defaultPolicyObject());
            policyEditor.setText(GSON.toJson(defaultPolicyObject()));
            setPolicyStatus("Using built-in defaults (file not created yet).");
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            policyEditor.setText(raw);
            JsonObject obj = raw.isBlank() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
            applyJsonToForm(obj);
            setPolicyStatus("Loaded.");
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
            setPolicyError("Invalid policy JSON on disk: " + error.getMessage());
            switchingTab = true;
            jsonTab.setSelected(true);
            switchingTab = false;
            showJsonTab();
        } catch (IOException error) {
            setPolicyError("Error reading file: " + error.getMessage());
        }
    }

    private void savePolicy() {
        String textToWrite;
        if (jsonTab.isSelected()) {
            String raw = policyEditor.getText() == null ? "" : policyEditor.getText().trim();
            try {
                JsonObject obj = raw.isEmpty() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
                applyJsonToForm(obj);
                textToWrite = GSON.toJson(obj);
                policyEditor.setText(textToWrite);
            } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
                setPolicyError("Invalid JSON: " + error.getMessage());
                return;
            }
        } else {
            try {
                textToWrite = serializeFormToJson();
                policyEditor.setText(textToWrite);
            } catch (IllegalArgumentException error) {
                setPolicyError(error.getMessage());
                return;
            }
        }
        try {
            AtomicFiles.write(home.resolve(POLICY_FILE), textToWrite + "\n");
            setPolicyStatus("Saved.");
            if (status != null) {
                status.show("Saved MCP policy file.");
            }
        } catch (IOException error) {
            setPolicyError("Save failed: " + error.getMessage());
        }
    }

    private void formatPolicyJson() {
        String raw = policyEditor.getText() == null ? "" : policyEditor.getText().trim();
        if (raw.isEmpty()) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            policyEditor.setText(GSON.toJson(parsed));
            setPolicyStatus("Formatted JSON.");
        } catch (JsonParseException error) {
            setPolicyError("Cannot format invalid JSON: " + error.getMessage());
        }
    }

    private void applyJsonToForm(JsonObject root) {
        extraRootFields.clear();
        projectRows.clear();
        projectCardsBox.getChildren().clear();

        int timeout = DEFAULT_TIMEOUT_SECONDS;
        int concurrency = DEFAULT_MAX_CONCURRENT_RUNS;
        int outputBytes = DEFAULT_OUTPUT_BYTES;
        int maxSends = DEFAULT_MAX_SENDS;
        int rateLimit = DEFAULT_RATE_LIMIT;

        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            String key = entry.getKey();
            if (!"projects".equals(key) && !"limits".equals(key)) {
                extraRootFields.put(key, entry.getValue().deepCopy());
            }
        }

        if (root.has("limits") && root.get("limits").isJsonObject()) {
            JsonObject limits = root.getAsJsonObject("limits");
            timeout = intMember(limits, "timeoutSeconds", timeout, 1, 3600);
            concurrency = intMember(limits, "maxConcurrentRuns", concurrency, 1, 32);
            outputBytes = intMember(limits, "outputBytes", outputBytes, 1024, 10_485_760);
            maxSends = intMember(limits, "maxSendsPerSession", maxSends, 1, 100_000);
            rateLimit = intMember(limits, "rateLimitPerMinute", rateLimit, 1, 10_000);
        }

        setSpinnerValue(timeoutSpinner, timeout);
        setSpinnerValue(concurrencySpinner, concurrency);
        setSpinnerValue(outputBytesSpinner, outputBytes);
        setSpinnerValue(maxSendsSpinner, maxSends);
        setSpinnerValue(rateLimitSpinner, rateLimit);

        if (root.has("projects") && root.get("projects").isJsonObject()) {
            JsonObject projects = root.getAsJsonObject("projects");
            for (Map.Entry<String, JsonElement> projEntry : projects.entrySet()) {
                if (!projEntry.getValue().isJsonObject()) {
                    continue;
                }
                String projName = projEntry.getKey();
                JsonObject pp = projEntry.getValue().getAsJsonObject();

                List<String> hosts = new ArrayList<>();
                if (pp.has("allowHosts") && pp.get("allowHosts").isJsonArray()) {
                    for (JsonElement elem : pp.getAsJsonArray("allowHosts")) {
                        if (elem != null && elem.isJsonPrimitive()) {
                            String h = elem.getAsString().trim();
                            if (!h.isEmpty()) {
                                hosts.add(h);
                            }
                        }
                    }
                }
                boolean suppressBodies = pp.has("suppressBodies") && pp.get("suppressBodies").isJsonPrimitive()
                        && pp.get("suppressBodies").getAsBoolean();

                Map<String, JsonElement> projExtras = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> field : pp.entrySet()) {
                    String fk = field.getKey();
                    if (!"environments".equals(fk) && !"allowHosts".equals(fk) && !"suppressBodies".equals(fk)) {
                        projExtras.put(fk, field.getValue().deepCopy());
                    }
                }

                ProjectRow row = addProjectRow(projName, hosts, suppressBodies, projExtras);
                if (pp.has("environments") && pp.get("environments").isJsonObject()) {
                    JsonObject envs = pp.getAsJsonObject("environments");
                    for (Map.Entry<String, JsonElement> envEntry : envs.entrySet()) {
                        if (!envEntry.getValue().isJsonObject()) {
                            continue;
                        }
                        JsonObject ep = envEntry.getValue().getAsJsonObject();
                        String access = ep.has("access") && ep.get("access").isJsonPrimitive()
                                ? ep.get("access").getAsString() : null;
                        if (access != null && !access.isBlank()) {
                            validateAccessValue(access, projName, envEntry.getKey());
                        }
                        Boolean allowUnsafe = ep.has("allowUnsafe") && ep.get("allowUnsafe").isJsonPrimitive()
                                ? ep.get("allowUnsafe").getAsBoolean() : null;
                        Map<String, JsonElement> envExtras = new LinkedHashMap<>();
                        for (Map.Entry<String, JsonElement> ef : ep.entrySet()) {
                            String ek = ef.getKey();
                            if (!"access".equals(ek) && !"allowUnsafe".equals(ek)) {
                                envExtras.put(ek, ef.getValue().deepCopy());
                            }
                        }
                        row.addEnvironment(envEntry.getKey(), access, allowUnsafe, envExtras);
                    }
                }
            }
        }
        renderProjectCardsEmptyState();
    }

    private String serializeFormToJson() {
        JsonObject root = new JsonObject();
        for (Map.Entry<String, JsonElement> extra : extraRootFields.entrySet()) {
            root.add(extra.getKey(), extra.getValue().deepCopy());
        }

        JsonObject projectsObj = new JsonObject();
        for (ProjectRow row : projectRows) {
            JsonObject pp = new JsonObject();
            for (Map.Entry<String, JsonElement> extra : row.extraFields.entrySet()) {
                pp.add(extra.getKey(), extra.getValue().deepCopy());
            }

            JsonObject envsObj = new JsonObject();
            for (EnvRow envRow : row.envRows) {
                String envName = comboText(envRow.envNameBox);
                if (envName.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Environment name is required in project '" + row.projectName + "'.");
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

            String rawHosts = row.allowHostsField.getText() == null ? "" : row.allowHostsField.getText();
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

            if (row.suppressBodiesBox.isSelected()) {
                pp.addProperty("suppressBodies", true);
            }
            projectsObj.add(row.projectName, pp);
        }
        root.add("projects", projectsObj);

        JsonObject limits = new JsonObject();
        limits.addProperty("timeoutSeconds", readSpinnerInt(timeoutSpinner, 1, 3600, "Request timeout"));
        limits.addProperty("maxConcurrentRuns", readSpinnerInt(concurrencySpinner, 1, 32, "Max concurrent runs"));
        limits.addProperty("outputBytes", readSpinnerInt(outputBytesSpinner, 1024, 10_485_760, "Max output size"));
        limits.addProperty("maxSendsPerSession", readSpinnerInt(maxSendsSpinner, 1, 100_000, "Max sends per session"));
        limits.addProperty("rateLimitPerMinute", readSpinnerInt(rateLimitSpinner, 1, 10_000, "Rate limit"));
        root.add("limits", limits);

        return GSON.toJson(root);
    }

    private ProjectRow addProjectRow(
            String projectName,
            List<String> allowHosts,
            boolean suppressBodies,
            Map<String, JsonElement> extras) {
        List<String> knownEnvs = loadProjectEnvironmentNames(projectName);
        ProjectRow[] holder = new ProjectRow[1];
        ProjectRow row = new ProjectRow(projectName, knownEnvs, () -> {
            projectRows.remove(holder[0]);
            projectCardsBox.getChildren().remove(holder[0].card);
            renderProjectCardsEmptyState();
        });
        row.suppressBodiesBox.setSelected(suppressBodies);
        row.allowHostsField.setText(String.join(", ", allowHosts));
        row.extraFields.putAll(extras);
        holder[0] = row;
        projectRows.add(row);
        projectCardsBox.getChildren().removeIf(node -> "empty-projects-hint".equals(node.getId()));
        projectCardsBox.getChildren().add(row.card);
        return row;
    }

    private void renderProjectCardsEmptyState() {
        projectCardsBox.getChildren().removeIf(node -> "empty-projects-hint".equals(node.getId()));
        if (projectRows.isEmpty()) {
            Label empty = new Label("No project overrides configured. Built-in safety defaults apply to all projects.");
            empty.setId("empty-projects-hint");
            empty.setWrapText(true);
            empty.getStyleClass().add("settings-page-hint");
            projectCardsBox.getChildren().add(empty);
        }
    }

    private boolean hasProjectRow(String name) {
        return projectRows.stream().anyMatch(row -> row.projectName.equalsIgnoreCase(name));
    }

    private List<String> loadRegisteredProjectNames() {
        List<String> names = new ArrayList<>();
        try {
            for (ProjectRegistry.Entry entry : registry.entries()) {
                if (entry.name() != null && !entry.name().isBlank()) {
                    names.add(entry.name());
                }
            }
        } catch (RuntimeException ignored) {
        }
        return names;
    }

    private List<String> loadProjectEnvironmentNames(String projectName) {
        List<String> envs = new ArrayList<>();
        try {
            ProjectRegistry.Entry entry = registry.find(projectName).orElse(null);
            if (entry != null && entry.file() != null && !entry.file().isBlank()) {
                ProjectStore.Opened opened = ProjectStore.open(Path.of(entry.file()));
                for (Environment env : opened.project().environments()) {
                    if (env.name() != null && !env.name().isBlank()) {
                        envs.add(env.name());
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return envs;
    }

    private void refreshAudit() {
        auditList.getChildren().clear();
        Path file = home.resolve(AUDIT_FILE);
        if (!Files.isRegularFile(file)) {
            Label empty = new Label("No MCP calls recorded yet.");
            empty.getStyleClass().add("settings-page-hint");
            auditList.getChildren().add(empty);
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int shown = 0;
            for (int i = lines.size() - 1; i >= 0 && shown < 15; i--) {
                String trimmed = lines.get(i).trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
                    String tool = str(obj, "tool");
                    String proj = str(obj, "project");
                    String env = str(obj, "environment");
                    String decision = str(obj, "decision");
                    String outcome = str(obj, "outcome");
                    String time = str(obj, "timestamp");
                    Label row = new Label(time + "  ·  " + tool
                            + (proj.isEmpty() ? "" : "  [" + proj + (env.isEmpty() ? "" : "/" + env) + "]")
                            + "  —  " + decision + " / " + outcome);
                    row.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
                    auditList.getChildren().add(row);
                    shown++;
                } catch (JsonParseException | IllegalStateException ignored) {
                }
            }
            if (shown == 0) {
                Label empty = new Label("No MCP calls recorded yet.");
                empty.getStyleClass().add("settings-page-hint");
                auditList.getChildren().add(empty);
            }
        } catch (IOException error) {
            Label err = new Label("Could not read MCP audit log: " + error.getMessage());
            err.getStyleClass().add("settings-error");
            auditList.getChildren().add(err);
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

    private static JsonObject defaultPolicyObject() {
        JsonObject root = new JsonObject();
        root.add("projects", new JsonObject());
        JsonObject limits = new JsonObject();
        limits.addProperty("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS);
        limits.addProperty("maxConcurrentRuns", DEFAULT_MAX_CONCURRENT_RUNS);
        limits.addProperty("outputBytes", DEFAULT_OUTPUT_BYTES);
        limits.addProperty("maxSendsPerSession", DEFAULT_MAX_SENDS);
        limits.addProperty("rateLimitPerMinute", DEFAULT_RATE_LIMIT);
        root.add("limits", limits);
        return root;
    }

    private static Spinner<Integer> intSpinner(int min, int max, int initial, int step) {
        Spinner<Integer> spinner = new Spinner<>(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, initial, step));
        spinner.setEditable(true);
        spinner.setPrefWidth(150);
        return spinner;
    }

    private static void setSpinnerValue(Spinner<Integer> spinner, int value) {
        spinner.getValueFactory().setValue(value);
        spinner.getEditor().setText(String.valueOf(value));
    }

    private static int readSpinnerInt(Spinner<Integer> spinner, int min, int max, String label) {
        String raw = spinner.getEditor().getText() == null ? "" : spinner.getEditor().getText().trim();
        int value;
        try {
            value = raw.isEmpty() ? spinner.getValue() : Integer.parseInt(raw);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(label + " must be a whole number.");
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(label + " must be between " + min + " and " + max + ".");
        }
        spinner.getValueFactory().setValue(value);
        return value;
    }

    private static void addLimitRow(GridPane grid, int row, String labelText, Spinner<Integer> spinner) {
        Label label = new Label(labelText);
        grid.add(label, 0, row);
        grid.add(spinner, 1, row);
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

    private static int intMember(JsonObject obj, String key, int fallback, int min, int max) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        if (!obj.get(key).isJsonPrimitive() || !obj.get(key).getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Limit '" + key + "' must be a number.");
        }
        int parsed = obj.get(key).getAsInt();
        return Math.max(min, Math.min(max, parsed));
    }

    private static void validateAccessValue(String raw, String project, String env) {
        switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "none", "blocked", "deny", "read", "readonly", "read-only", "execute", "exec", "run" -> {
            }
            default -> throw new IllegalArgumentException(
                    "Invalid access '" + raw + "' for " + project + "/" + env + ". Use none, read, or execute.");
        }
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

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("settings-field-label");
        return label;
    }

    private static String str(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
    }
}
