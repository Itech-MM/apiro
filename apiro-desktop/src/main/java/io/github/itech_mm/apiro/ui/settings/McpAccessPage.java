package io.github.itech_mm.apiro.ui.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.mcp.McpClientConfig;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.LicenseLimits;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_framework.java_fx.utils.concurrent.BackgroundTaskService;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import io.github.itech_mm.apiro.service.app.CliDetector;
import io.github.itech_mm.apiro.service.app.CliInstaller;
import io.github.itech_mm.apiro.service.update.UpdateCheckService;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.help.ExternalLinks;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Duration;

final class McpAccessPage {

    private static final String POLICY_FILE = "mcp-policy.json";
    private static final String LICENSE_EXT = ".fxs";
    private static final DateTimeFormatter EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter UPDATED_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final String BUDGET_POLICY_DEFAULT = "(policy)";

    private enum UsagePreset {
        LOW("low", "Low (Token saver)", 60, 1, 8192, 100, 20, true,
                "Minimal token usage: 8 KB cap (~2,048 tokens/call), 100 sends/session, bodies suppressed."),
        NORMAL("normal", "Normal (Balanced)", 90, 2, 32768, 300, 40, false,
                "Balanced limits: 32 KB cap (~8,192 tokens/call), 300 sends/session, bodies included."),
        HIGH("high", "High (Full detail)", 120, 2, 65536, 500, 60, false,
                "Full built-in defaults: 64 KB cap (~16,384 tokens/call), 500 sends/session, bodies included."),
        CUSTOM("custom", "Custom", 120, 2, 65536, 500, 60, false,
                "Custom limits configured below. Adjust any value freely.");

        final String id;
        final String label;
        final int timeoutSeconds;
        final int maxConcurrentRuns;
        final int outputBytes;
        final int maxSendsPerSession;
        final int rateLimitPerMinute;
        final boolean suppressBodies;
        final String description;

        UsagePreset(
                String id,
                String label,
                int timeoutSeconds,
                int maxConcurrentRuns,
                int outputBytes,
                int maxSendsPerSession,
                int rateLimitPerMinute,
                boolean suppressBodies,
                String description) {
            this.id = id;
            this.label = label;
            this.timeoutSeconds = timeoutSeconds;
            this.maxConcurrentRuns = maxConcurrentRuns;
            this.outputBytes = outputBytes;
            this.maxSendsPerSession = maxSendsPerSession;
            this.rateLimitPerMinute = rateLimitPerMinute;
            this.suppressBodies = suppressBodies;
            this.description = description;
        }

        boolean isPreset() {
            return this != CUSTOM;
        }

        static UsagePreset parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "low", "economy", "saver", "minimal" -> LOW;
                case "normal", "balanced", "medium", "standard" -> NORMAL;
                case "high", "full", "detailed", "max" -> HIGH;
                case "custom" -> CUSTOM;
                default -> throw new IllegalArgumentException(
                        "Limit 'preset' must be one of: low, normal, high, custom.");
            };
        }

        static UsagePreset match(
                int timeoutSeconds,
                int maxConcurrentRuns,
                int outputBytes,
                int maxSendsPerSession,
                int rateLimitPerMinute,
                boolean suppressBodies) {
            for (UsagePreset candidate : new UsagePreset[] {LOW, NORMAL, HIGH}) {
                if (candidate.timeoutSeconds == timeoutSeconds
                        && candidate.maxConcurrentRuns == maxConcurrentRuns
                        && candidate.outputBytes == outputBytes
                        && candidate.maxSendsPerSession == maxSendsPerSession
                        && candidate.rateLimitPerMinute == rateLimitPerMinute
                        && candidate.suppressBodies == suppressBodies) {
                    return candidate;
                }
            }
            return CUSTOM;
        }
    }

    private static final int DEFAULT_TIMEOUT_SECONDS = UsagePreset.HIGH.timeoutSeconds;
    private static final int DEFAULT_MAX_CONCURRENT_RUNS = UsagePreset.HIGH.maxConcurrentRuns;
    private static final int DEFAULT_OUTPUT_BYTES = UsagePreset.HIGH.outputBytes;
    private static final int DEFAULT_MAX_SENDS = UsagePreset.HIGH.maxSendsPerSession;
    private static final int DEFAULT_RATE_LIMIT = UsagePreset.HIGH.rateLimitPerMinute;
    private static final boolean DEFAULT_SUPPRESS_BODIES = UsagePreset.HIGH.suppressBodies;
    private static final int MAX_TIMEOUT_SECONDS = 3600;
    private static final int MAX_CONCURRENT_RUNS = 32;
    private static final int MAX_OUTPUT_BYTES = 10_485_760;
    private static final int MAX_SENDS = 100_000;
    private static final int MAX_RATE_LIMIT = 10_000;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Window owner;
    private final Path home;
    private final ProjectRegistry registry;
    private final AppStatus status;
    private final Runnable onAccessChanged;
    private final SettingsPage page;
    private final ScrollPane signInScroll;
    private final ScrollPane settingsScroll;
    private final VBox loadingBox;
    private final VBox signInNoticeBox = new VBox(6);
    private final Label signInTitle = new Label();
    private final Label signInSubtitle = new Label();
    private final TextField fingerprintField = new TextField();
    private final Label selectedFileLabel = new Label("No file selected");
    private final Label signInMessage = new Label();
    private final Button activateButton = new Button("Activate MCP");
    private final Button cancelReplaceButton = new Button("Cancel");
    private final Label licenseSummaryBadge = new Label();
    private final Label licenseFeaturesValue = new Label();
    private final Label licenseExpiryValue = new Label();
    private final FlowPane licenseLimitsPane = new FlowPane(6, 6);
    private final VBox licenseLimitsSection = new VBox(5);
    private final VBox licenseUsageBox = new VBox(6);
    private final Button usageRefreshButton = new Button("Refresh");
    private final Label usageUpdatedLabel = new Label();
    private final Label licenseEnvNote = new Label();
    private final Button signOutButton = new Button("Sign out");
    private String selectedLicenseData;
    private boolean replacingToken;
    private LicenseLimits activeLimits = LicenseLimits.legacyDefaults();
    private boolean autoApplyFeatureAllowed = true;
    private String activeLicenseId = "";
    private String lastUsageUpdatedAt = "";
    private volatile boolean usageRefreshRunning;
    private volatile boolean initialLoadDone;
    private final VBox cliBannerCard = new VBox(4);
    private final Region cliStatusDot = new Region();
    private final Label cliStatusTitle = new Label("Checking for Apiro CLI...");
    private final Label cliStatusMessage = new Label();
    private final Button cliInstallButton = new Button("Install CLI");
    private final Button cliDownloadButton = new Button("Download manually");
    private final Button cliRecheckButton = new Button("Check again");
    private volatile boolean cliMissing;
    private volatile boolean cliChecked;
    private volatile boolean cliCheckRunning;
    private volatile boolean cliInstallRunning;
    private volatile UpdateCheckService.ReleaseInfo availableCliRelease;

    private String lastStateSignature = "";
    private Window watchedWindow;

    private final ComboBox<String> projectBox = new ComboBox<>();
    private final ComboBox<String> profileBox = new ComboBox<>(
            FXCollections.observableArrayList("explore", "test", "build", "full"));
    private final ComboBox<String> budgetBox = new ComboBox<>(
            FXCollections.observableArrayList(BUDGET_POLICY_DEFAULT, "low", "normal", "high"));
    private final ComboBox<String> clientBox = new ComboBox<>(
            FXCollections.observableArrayList("claude-desktop", "claude-code", "cursor", "vscode", "generic"));
    private final ToggleGroup setupModeGroup = new ToggleGroup();
    private final ToggleButton safeModeButton = new ToggleButton("Safe (Read-only)");
    private final ToggleButton testModeButton = new ToggleButton("Test (Mocks & GET)");
    private final ToggleButton buildModeButton = new ToggleButton("Build (Suggest edits)");
    private final Label modeHintLabel = new Label();
    private boolean syncingMode;
    private final CheckBox autoApproveCheck = new CheckBox("Auto-approve all tools without prompting");
    private final Label clientHintLabel = new Label();
    private final CodeEditor snippetEditor = new CodeEditor();
    private final ToggleButton advancedToggle = new ToggleButton("▸ Advanced settings & global policy");

    private final ToggleGroup policyModeGroup = new ToggleGroup();
    private final ToggleButton formTab = new ToggleButton("Form");
    private final ToggleButton jsonTab = new ToggleButton("JSON");
    private final VBox formPane = new VBox(10);
    private final VBox jsonPane = new VBox(6);
    private final Button formatJsonButton = new Button("Format JSON");
    private CodeEditor policyEditor;
    private String pendingPolicyText = "";
    private final Label policyStatus = new Label();
    private boolean switchingTab;
    private boolean applyingPreset;

    private final ToggleGroup presetGroup = new ToggleGroup();
    private final ToggleButton lowPresetButton = new ToggleButton(UsagePreset.LOW.label);
    private final ToggleButton normalPresetButton = new ToggleButton(UsagePreset.NORMAL.label);
    private final ToggleButton highPresetButton = new ToggleButton(UsagePreset.HIGH.label);
    private final ToggleButton customPresetButton = new ToggleButton(UsagePreset.CUSTOM.label);
    private final Label estimateBadge = new Label();
    private final Label presetHint = new Label();
    private final Label outputTokensLabel = new Label();

    private final Spinner<Integer> timeoutSpinner = intSpinner(1, MAX_TIMEOUT_SECONDS, DEFAULT_TIMEOUT_SECONDS, 10);
    private final Spinner<Integer> concurrencySpinner = intSpinner(1, MAX_CONCURRENT_RUNS, DEFAULT_MAX_CONCURRENT_RUNS, 1);
    private final Spinner<Integer> outputBytesSpinner = intSpinner(1024, MAX_OUTPUT_BYTES, DEFAULT_OUTPUT_BYTES, 4096);
    private final Spinner<Integer> maxSendsSpinner = intSpinner(1, MAX_SENDS, DEFAULT_MAX_SENDS, 50);
    private final Spinner<Integer> rateLimitSpinner = intSpinner(1, MAX_RATE_LIMIT, DEFAULT_RATE_LIMIT, 10);
    private final Label timeoutCapNote = new Label();
    private final Label concurrencyCapNote = new Label();
    private final Label outputBytesCapNote = new Label();
    private final Label maxSendsCapNote = new Label();
    private final Label rateLimitCapNote = new Label();
    private final CheckBox suppressBodiesCheck = new CheckBox("Suppress response bodies globally");

    private final VBox projectWriteModeRows = new VBox(6);
    private final Map<String, ComboBox<String>> projectWriteModeBoxes = new LinkedHashMap<>();
    private JsonObject preservedProjects = new JsonObject();
    private final Map<String, JsonElement> extraRootFields = new LinkedHashMap<>();

    McpAccessPage(Window owner, AppStatus status, Runnable onAccessChanged) {
        this.owner = owner;
        this.status = status;
        this.onAccessChanged = onAccessChanged;
        this.registry = ProjectRegistry.standard();
        this.home = registry.home();

        projectBox.setEditable(true);
        projectBox.setPromptText("Project name");

        VBox signInContent = buildSignInView();
        signInContent.setPadding(new Insets(8, 8, 20, 2));
        this.signInScroll = new ScrollPane(signInContent);
        this.signInScroll.setFitToWidth(true);
        this.signInScroll.getStyleClass().add("settings-scroll");
        this.signInScroll.setVisible(false);
        this.signInScroll.setManaged(false);
        VBox.setVgrow(this.signInScroll, Priority.ALWAYS);

        VBox settingsContent = new VBox(14);
        settingsContent.setPadding(new Insets(8, 8, 20, 2));
        settingsContent.getChildren().addAll(
                cliStatusSection(),
                licenseSection(),
                clientConfigSection(),
                policySection());
        this.settingsScroll = new ScrollPane(settingsContent);
        this.settingsScroll.setFitToWidth(true);
        this.settingsScroll.getStyleClass().add("settings-scroll");
        this.settingsScroll.setVisible(false);
        this.settingsScroll.setManaged(false);
        VBox.setVgrow(this.settingsScroll, Priority.ALWAYS);

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setMaxSize(24, 24);
        Label loadingLabel = new Label("Loading MCP access...");
        loadingLabel.getStyleClass().add("settings-page-hint");
        this.loadingBox = new VBox(8, spinner, loadingLabel);
        this.loadingBox.setAlignment(Pos.CENTER);
        VBox.setVgrow(this.loadingBox, Priority.ALWAYS);

        VBox root = new VBox(this.loadingBox, this.signInScroll, this.settingsScroll);
        VBox.setVgrow(root, Priority.ALWAYS);
        this.page = new SettingsPage("MCP access", root);

        profileBox.setValue("explore");
        budgetBox.setValue(BUDGET_POLICY_DEFAULT);
        clientBox.setValue("claude-desktop");
        syncModeSelection("explore");
        refreshSnippet(comboText(projectBox));
        loadInitialStateAsync();
        bindFocusRefresh(root);
    }

    private record PolicyFileRead(boolean exists, String raw, String readError) {
    }

    private record InitialState(
            McpLicenseAccess.Status accessStatus,
            List<String> projectNames,
            UsageLedger.Snapshot usage,
            PolicyFileRead policyFile,
            String signature) {
    }

    private void loadInitialStateAsync() {
        BackgroundTaskService.getInstance().executeTask(
                () -> {
                    McpLicenseAccess.Status accessStatus = McpLicenseAccess.status();
                    String signature = McpLicenseAccess.stateSignature();
                    List<String> projectNames = loadRegisteredProjectNames();
                    UsageLedger.Snapshot usage = null;
                    if (accessStatus.unlocked()) {
                        usage = UsageLedger.readSnapshot(home, accessStatus.result().licenseId());
                    }
                    PolicyFileRead policyFile = readPolicyFileFromDisk();
                    return new InitialState(accessStatus, projectNames, usage, policyFile, signature);
                },
                state -> {
                    initialLoadDone = true;
                    lastStateSignature = state.signature();
                    applyProjectChoices(state.projectNames());
                    refreshSnippet(comboText(projectBox));
                    applyAccessStatus(state.accessStatus(), state.usage(), false);
                    applyPolicyFileRead(state.policyFile());
                    rebuildProjectWriteModeRows();
                    loadingBox.setVisible(false);
                    loadingBox.setManaged(false);
                    if (state.accessStatus().unlocked()) {
                        checkCliAsync();
                    }
                },
                error -> {
                    initialLoadDone = true;
                    loadingBox.setVisible(false);
                    loadingBox.setManaged(false);
                    refreshAccessView();
                    loadPolicy();
                    if (McpLicenseAccess.isUnlocked()) {
                        checkCliAsync();
                    }
                });
    }

    private PolicyFileRead readPolicyFileFromDisk() {
        Path file = home.resolve(POLICY_FILE);
        if (!Files.isRegularFile(file)) {
            return new PolicyFileRead(false, "", "");
        }
        try {
            return new PolicyFileRead(true, Files.readString(file, StandardCharsets.UTF_8), "");
        } catch (IOException error) {
            return new PolicyFileRead(true, "", error.getMessage() == null ? "IO error" : error.getMessage());
        }
    }

    private void applyPolicyFileRead(PolicyFileRead read) {
        if (read == null || !read.exists()) {
            JsonObject defaults = defaultPolicyObject();
            applyJsonToForm(defaults);
            setPolicyEditorText(GSON.toJson(defaults));
            setPolicyStatus("Using built-in defaults (file not created yet).");
            return;
        }
        if (!read.readError().isEmpty()) {
            setPolicyError("Error reading file: " + read.readError());
            return;
        }
        try {
            String raw = read.raw();
            setPolicyEditorText(raw);
            JsonObject obj = raw.isBlank() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
            String warning = applyJsonToForm(obj);
            if (!warning.isEmpty()) {
                setPolicyError("Loaded (clamped at runtime by license): " + warning);
            } else {
                setPolicyStatus("Loaded.");
            }
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
            setPolicyError("Invalid policy JSON on disk: " + error.getMessage());
            switchingTab = true;
            jsonTab.setSelected(true);
            switchingTab = false;
            showJsonTab();
        }
    }

    private VBox cliStatusSection() {
        cliStatusDot.getStyleClass().add("mcp-status-dot");
        cliStatusTitle.getStyleClass().add("mcp-card-heading");
        cliStatusMessage.setWrapText(true);
        cliStatusMessage.getStyleClass().add("settings-page-hint");

        cliInstallButton.getStyleClass().add("mcp-primary-button");
        cliInstallButton.setOnAction(event -> installOrUpdateCliAsync());
        cliInstallButton.setVisible(false);
        cliInstallButton.setManaged(false);

        cliDownloadButton.getStyleClass().add("settings-browse-button");
        cliDownloadButton.setOnAction(event ->
                ExternalLinks.open(AppBuildInfo.current().releasesUrl(), status));
        cliDownloadButton.setVisible(false);
        cliDownloadButton.setManaged(false);

        cliRecheckButton.getStyleClass().add("settings-browse-button");
        cliRecheckButton.setOnAction(event -> checkCliAsync());

        HBox titleRow = new HBox(8, cliStatusDot, cliStatusTitle);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox topRow = new HBox(8, titleRow, spacer, cliInstallButton, cliDownloadButton, cliRecheckButton);
        topRow.setAlignment(Pos.CENTER_LEFT);

        cliBannerCard.getStyleClass().add("mcp-compact-banner");
        cliBannerCard.getChildren().setAll(topRow, cliStatusMessage);
        return cliBannerCard;
    }

    private void checkCliAsync() {
        if (cliCheckRunning || cliInstallRunning) {
            return;
        }
        cliChecked = true;
        cliCheckRunning = true;
        cliRecheckButton.setDisable(true);
        cliStatusTitle.getStyleClass().remove("settings-error");
        cliStatusTitle.setText("Checking for Apiro CLI...");
        BackgroundTaskService.getInstance().executeTask(
                CliDetector::detect,
                result -> {
                    cliCheckRunning = false;
                    cliRecheckButton.setDisable(false);
                    applyCliStatus(result);
                    checkCliUpdateAsync(result);
                },
                error -> {
                    cliCheckRunning = false;
                    cliRecheckButton.setDisable(false);
                    applyCliStatus(CliDetector.Status.missing(
                            "Could not check for Apiro CLI: " + error.getMessage()));
                });
    }

    private void checkCliUpdateAsync(CliDetector.Status current) {
        if (current == null || !current.installed() || cliInstallRunning) {
            return;
        }
        BackgroundTaskService.getInstance().executeTask(
                () -> CliInstaller.checkPreferredRelease(current.version()),
                check -> {
                    if (cliInstallRunning || check.status() == UpdateCheckService.Status.ERROR) {
                        return;
                    }
                    UpdateCheckService.ReleaseInfo latest = check.release();
                    if (latest != null
                            && CliInstaller.selectCliAsset(latest,
                                    System.getProperty("os.name", ""),
                                    System.getProperty("os.arch", "")).isPresent()
                            && CliInstaller.isUpdateAvailable(current.version(), latest)) {
                        availableCliRelease = latest;
                        cliInstallButton.setText("Update to v" + CliInstaller.normalizeVersion(latest.version()));
                        cliInstallButton.setVisible(true);
                        cliInstallButton.setManaged(true);
                        cliStatusMessage.setText("Update available (v" + CliInstaller.normalizeVersion(latest.version())
                                + "). Updates safely alongside running AI agents.");
                    } else {
                        availableCliRelease = null;
                        cliInstallButton.setVisible(false);
                        cliInstallButton.setManaged(false);
                    }
                },
                error -> {
                    // Best-effort update check; leave installed status untouched.
                });
    }

    private void installOrUpdateCliAsync() {
        if (cliInstallRunning) {
            return;
        }
        cliInstallRunning = true;
        boolean updating = !cliMissing;
        cliInstallButton.setDisable(true);
        cliDownloadButton.setVisible(false);
        cliDownloadButton.setManaged(false);
        cliRecheckButton.setDisable(true);
        cliStatusTitle.getStyleClass().remove("settings-error");
        cliStatusTitle.setText(updating ? "Updating Apiro CLI..." : "Installing Apiro CLI...");
        cliStatusMessage.setText("Preparing download...");
        UpdateCheckService.ReleaseInfo targetRelease = availableCliRelease;
        BackgroundTaskService.getInstance().executeTask(
                () -> CliInstaller.installLatest(targetRelease,
                        msg -> javafx.application.Platform.runLater(() -> cliStatusMessage.setText(msg))),
                installed -> {
                    cliInstallRunning = false;
                    availableCliRelease = null;
                    cliInstallButton.setDisable(false);
                    cliInstallButton.setVisible(false);
                    cliInstallButton.setManaged(false);
                    cliRecheckButton.setDisable(false);
                    cliMissing = false;
                    cliStatusDot.getStyleClass().removeAll("mcp-status-dot-ok", "mcp-status-dot-error");
                    cliStatusDot.getStyleClass().add("mcp-status-dot-ok");
                    cliBannerCard.getStyleClass().remove("mcp-compact-banner-error");
                    cliStatusTitle.getStyleClass().remove("settings-error");
                    cliStatusTitle.setText("Apiro CLI ready (v" + installed.version() + ")");
                    cliStatusMessage.setText(installed.message());
                    if (status != null) {
                        status.show("Apiro CLI v" + installed.version() + " installed.");
                    }
                },
                error -> {
                    cliInstallRunning = false;
                    cliInstallButton.setDisable(false);
                    cliInstallButton.setVisible(true);
                    cliInstallButton.setManaged(true);
                    cliInstallButton.setText(updating ? "Retry update" : "Retry install");
                    cliDownloadButton.setVisible(true);
                    cliDownloadButton.setManaged(true);
                    cliRecheckButton.setDisable(false);
                    cliStatusTitle.getStyleClass().add("settings-error");
                    cliStatusTitle.setText(updating ? "CLI update failed" : "CLI install failed");
                    cliStatusMessage.setText(error.getMessage() == null || error.getMessage().isBlank()
                            ? "Could not install Apiro CLI automatically. Use Download manually."
                            : error.getMessage());
                });
    }

    private void applyCliStatus(CliDetector.Status result) {
        boolean installed = result != null && result.installed();
        cliMissing = !installed;
        cliStatusTitle.getStyleClass().remove("settings-error");
        cliStatusDot.getStyleClass().removeAll("mcp-status-dot-ok", "mcp-status-dot-error");
        cliBannerCard.getStyleClass().remove("mcp-compact-banner-error");
        if (installed) {
            cliStatusDot.getStyleClass().add("mcp-status-dot-ok");
            String ver = result.version() == null || result.version().isBlank() ? "" : " (" + result.version() + ")";
            cliStatusTitle.setText("Apiro CLI ready" + ver);
            cliStatusMessage.setText(result.resolvedPath() == null || result.resolvedPath().isBlank()
                    ? "MCP clients can launch 'apiro mcp serve' using your synced projects."
                    : result.resolvedPath() + "  ·  Projects auto-sync to the CLI registry.");
            cliInstallButton.setVisible(false);
            cliInstallButton.setManaged(false);
            cliDownloadButton.setVisible(false);
            cliDownloadButton.setManaged(false);
        } else {
            availableCliRelease = null;
            cliStatusDot.getStyleClass().add("mcp-status-dot-error");
            cliBannerCard.getStyleClass().add("mcp-compact-banner-error");
            cliStatusTitle.getStyleClass().add("settings-error");
            cliStatusTitle.setText("Apiro CLI not installed");
            cliStatusMessage.setText(result == null
                    ? "Click Install CLI to set up Apiro CLI for MCP clients automatically."
                    : result.message());
            cliInstallButton.setText("Install CLI");
            cliInstallButton.setVisible(true);
            cliInstallButton.setManaged(true);
            cliDownloadButton.setVisible(true);
            cliDownloadButton.setManaged(true);
        }
    }

    private void applyProjectChoices(List<String> names) {
        String current = comboText(projectBox);
        projectBox.setItems(FXCollections.observableArrayList(names));
        if (!current.isBlank()) {
            projectBox.setValue(current);
            projectBox.getEditor().setText(current);
        } else if (!names.isEmpty()) {
            projectBox.setValue(names.get(0));
            projectBox.getEditor().setText(names.get(0));
        }
    }

    private void refreshProjectChoices() {
        applyProjectChoices(loadRegisteredProjectNames());
        rebuildProjectWriteModeRows();
    }

    private void bindFocusRefresh(VBox root) {
        javafx.beans.value.ChangeListener<Boolean> focusListener = (obs, wasFocused, isFocused) -> {
            if (Boolean.TRUE.equals(isFocused) && initialLoadDone) {
                if (!McpLicenseAccess.stateSignature().equals(lastStateSignature)) {
                    notifyAccessChanged();
                    refreshAccessView();
                } else {
                    refreshProjectChoices();
                }
                if (cliMissing && !signInScroll.isVisible()) {
                    checkCliAsync();
                }
            }
        };
        javafx.beans.value.ChangeListener<Window> windowListener = (obs, oldWin, newWin) -> {
            if (watchedWindow != null) {
                watchedWindow.focusedProperty().removeListener(focusListener);
            }
            watchedWindow = newWin;
            if (watchedWindow != null) {
                watchedWindow.focusedProperty().addListener(focusListener);
            }
        };
        root.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.windowProperty().removeListener(windowListener);
            }
            if (newScene != null) {
                newScene.windowProperty().addListener(windowListener);
                windowListener.changed(newScene.windowProperty(), watchedWindow, newScene.getWindow());
            } else {
                windowListener.changed(null, watchedWindow, null);
            }
        });
    }

    SettingsPage page() {
        return page;
    }

    private VBox buildSignInView() {
        signInTitle.getStyleClass().add("settings-page-title");
        signInSubtitle.setWrapText(true);
        signInSubtitle.getStyleClass().add("settings-page-hint");

        Label fpInfoIcon = new Label("i");
        fpInfoIcon.getStyleClass().add("mcp-info-icon");
        Tooltip fpTooltip = new Tooltip("Send this device fingerprint to us to get a license file for this device.");
        fpTooltip.setShowDelay(Duration.millis(150));
        fpTooltip.setWrapText(true);
        fpTooltip.setMaxWidth(260);
        Tooltip.install(fpInfoIcon, fpTooltip);

        HBox fpHeader = new HBox(8, stepBadge("1"), sectionHeading("Share your device fingerprint"), fpInfoIcon);
        fpHeader.setAlignment(Pos.CENTER_LEFT);

        fingerprintField.setEditable(false);
        fingerprintField.setFocusTraversable(false);
        fingerprintField.getStyleClass().add("editor-settings-mono");
        HBox.setHgrow(fingerprintField, Priority.ALWAYS);
        Button copyFp = new Button("Copy");
        copyFp.getStyleClass().add("settings-browse-button");
        copyFp.setOnAction(event -> {
            ClipboardContent clip = new ClipboardContent();
            clip.putString(fingerprintField.getText());
            Clipboard.getSystemClipboard().setContent(clip);
            flashCopied(copyFp, "Copy");
            if (status != null) {
                status.show("Copied device fingerprint.");
            }
        });
        HBox fpRow = new HBox(8, fingerprintField, copyFp);
        fpRow.setAlignment(Pos.CENTER_LEFT);
        VBox fpSection = new VBox(6, fpHeader, fpRow);

        HBox fileHeader = new HBox(8, stepBadge("2"), sectionHeading("Select your .fxs license file"));
        fileHeader.setAlignment(Pos.CENTER_LEFT);

        selectedFileLabel.getStyleClass().add("settings-page-hint");
        HBox.setHgrow(selectedFileLabel, Priority.ALWAYS);

        Button chooseFile = new Button("Choose .fxs file...");
        chooseFile.getStyleClass().add("settings-browse-button");
        chooseFile.setOnAction(event -> chooseTokenFile());

        HBox fileRow = new HBox(8, selectedFileLabel, chooseFile);
        fileRow.setAlignment(Pos.CENTER_LEFT);
        VBox fileSection = new VBox(6, fileHeader, fileRow);

        signInMessage.setWrapText(true);
        signInMessage.getStyleClass().add("settings-page-hint");

        activateButton.getStyleClass().add("mcp-primary-button");
        activateButton.setDisable(true);
        activateButton.setOnAction(event -> submitTokenSignIn());

        cancelReplaceButton.getStyleClass().add("link-button");
        cancelReplaceButton.setOnAction(event -> {
            replacingToken = false;
            clearSelectedFile();
            setSignInStatus("");
            refreshAccessView();
        });

        HBox activateHeader = new HBox(8, stepBadge("3"), sectionHeading("Activate on this device"));
        activateHeader.setAlignment(Pos.CENTER_LEFT);
        HBox actions = new HBox(10, activateButton, cancelReplaceButton, signInMessage);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox activateSection = new VBox(6, activateHeader, actions);

        VBox card = new VBox(16, fpSection, fileSection, activateSection);
        card.getStyleClass().add("mcp-access-card");

        Label hint = new Label("Activating MCP also enables the 'apiro mcp' CLI commands on this device.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-page-hint");

        return new VBox(12, new VBox(4, signInTitle, signInSubtitle), signInNoticeBox, card, hint);
    }

    private VBox licenseSection() {
        Label heading = sectionHeading("License & access");
        licenseSummaryBadge.getStyleClass().add("mcp-badge-active");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button replaceButton = new Button("Replace license");
        replaceButton.getStyleClass().add("settings-browse-button");
        replaceButton.setOnAction(event -> {
            replacingToken = true;
            clearSelectedFile();
            setSignInStatus("");
            refreshAccessView();
        });

        signOutButton.getStyleClass().add("link-button");
        signOutButton.setOnAction(event -> signOutToken());

        HBox topRow = new HBox(10, heading, licenseSummaryBadge, spacer, replaceButton, signOutButton);
        topRow.setAlignment(Pos.CENTER_LEFT);

        GridPane metaGrid = new GridPane();
        metaGrid.setHgap(20);
        metaGrid.setVgap(4);
        Label expiresLabel = new Label("EXPIRES");
        expiresLabel.getStyleClass().add("mcp-meta-label");
        Label featuresLabel = new Label("FEATURES");
        featuresLabel.getStyleClass().add("mcp-meta-label");
        licenseExpiryValue.getStyleClass().add("mcp-meta-value");
        licenseFeaturesValue.getStyleClass().add("mcp-meta-value");
        licenseFeaturesValue.setWrapText(true);
        metaGrid.add(expiresLabel, 0, 0);
        metaGrid.add(licenseExpiryValue, 0, 1);
        metaGrid.add(featuresLabel, 1, 0);
        metaGrid.add(licenseFeaturesValue, 1, 1);
        ColumnConstraints expCol = new ColumnConstraints();
        expCol.setMinWidth(150);
        ColumnConstraints featCol = new ColumnConstraints();
        featCol.setHgrow(Priority.ALWAYS);
        metaGrid.getColumnConstraints().addAll(expCol, featCol);

        Label limitsLabel = new Label("PLAN LIMITS");
        limitsLabel.getStyleClass().add("mcp-meta-label");
        licenseLimitsSection.getChildren().setAll(limitsLabel, licenseLimitsPane);
        licenseLimitsSection.setVisible(false);
        licenseLimitsSection.setManaged(false);

        usageRefreshButton.getStyleClass().add("mcp-mini-button");
        usageRefreshButton.setOnAction(event -> refreshUsageAsync());
        usageUpdatedLabel.getStyleClass().add("mcp-cap-note");
        licenseUsageBox.getStyleClass().add("mcp-usage-meter");
        licenseUsageBox.setVisible(false);
        licenseUsageBox.setManaged(false);

        licenseEnvNote.setWrapText(true);
        licenseEnvNote.getStyleClass().add("settings-page-hint");

        VBox card = new VBox(10, topRow, metaGrid, licenseLimitsSection, licenseUsageBox, licenseEnvNote);
        card.getStyleClass().add("mcp-access-card");
        return card;
    }

    private void refreshAccessView() {
        lastStateSignature = McpLicenseAccess.stateSignature();
        refreshProjectChoices();
        McpLicenseAccess.Status current = McpLicenseAccess.status();
        UsageLedger.Snapshot usage = current.unlocked()
                ? UsageLedger.readSnapshot(home, current.result().licenseId())
                : null;
        applyAccessStatus(current, usage, true);
    }

    private void applyAccessStatus(
            McpLicenseAccess.Status current,
            UsageLedger.Snapshot usage,
            boolean rebuildWriteModes) {
        boolean unlocked = current.unlocked();
        if (!unlocked) {
            replacingToken = false;
            activeLicenseId = "";
        }
        boolean showSignIn = !unlocked || replacingToken;

        signInScroll.setVisible(showSignIn);
        signInScroll.setManaged(showSignIn);
        settingsScroll.setVisible(!showSignIn);
        settingsScroll.setManaged(!showSignIn);

        if (showSignIn) {
            fingerprintField.setText(current.fingerprint());
            signInTitle.setText(replacingToken ? "Replace MCP license" : "Activate MCP");
            signInSubtitle.setText(replacingToken
                    ? "Select a new .fxs license file to replace the current license."
                    : "Select your .fxs license file to enable MCP settings, the MCP page, and 'apiro mcp' CLI commands.");
            cancelReplaceButton.setVisible(replacingToken);
            cancelReplaceButton.setManaged(replacingToken);
            activateButton.setDisable(selectedLicenseData == null);
            renderSignInNotice(current);
        } else {
            EntitlementResult result = current.result();
            activeLicenseId = result.licenseId();
            licenseSummaryBadge.getStyleClass().removeAll("mcp-badge-active", "mcp-badge-grace");
            licenseSummaryBadge.getStyleClass().add(result.inGracePeriod() ? "mcp-badge-grace" : "mcp-badge-active");
            String badgeText = result.inGracePeriod()
                    ? "Grace (" + result.graceDaysRemaining() + "d left)"
                    : "Active";
            if (!result.tier().isBlank()) {
                badgeText += "  ·  " + result.tier();
            }
            licenseSummaryBadge.setText(badgeText);

            String features = result.features().isEmpty()
                    ? "mcp"
                    : String.join(", ", new TreeSet<>(result.features()));
            String expiry = result.expiresAt() == null ? "—" : EXPIRY_FORMAT.format(result.expiresAt());
            licenseExpiryValue.setText(expiry);
            licenseFeaturesValue.setText(features);

            boolean limitsChanged = applyLicenseLimitsToForm(result.limits());
            boolean featureChanged = autoApplyFeatureAllowed != current.autoApplyFeatureAllowed();
            autoApplyFeatureAllowed = current.autoApplyFeatureAllowed();
            renderLimitChips(activeLimits);
            if (usage != null) {
                lastUsageUpdatedAt = UPDATED_TIME_FORMAT.format(LocalTime.now());
            }
            renderUsageMeters(usage, activeLimits);
            if ((limitsChanged || featureChanged) && rebuildWriteModes) {
                rebuildProjectWriteModeRows();
                onLimitEdited();
            }

            if ("env".equals(current.source())) {
                licenseEnvNote.setText("An environment license is currently active on this device.");
                licenseEnvNote.setVisible(true);
                licenseEnvNote.setManaged(true);
                signOutButton.setVisible(current.localFileExists());
                signOutButton.setManaged(current.localFileExists());
                signOutButton.setText("Remove saved license");
            } else {
                licenseEnvNote.setText("");
                licenseEnvNote.setVisible(false);
                licenseEnvNote.setManaged(false);
                signOutButton.setVisible(current.localFileExists());
                signOutButton.setManaged(current.localFileExists());
                signOutButton.setText("Sign out");
            }
            if (initialLoadDone && !cliChecked && !cliCheckRunning && !cliInstallRunning) {
                checkCliAsync();
            }
        }
    }

    private void refreshUsageAsync() {
        if (usageRefreshRunning || !initialLoadDone) {
            return;
        }
        String licenseId = activeLicenseId;
        usageRefreshRunning = true;
        usageRefreshButton.setDisable(true);
        usageRefreshButton.setText("Refreshing...");
        BackgroundTaskService.getInstance().executeTask(
                () -> UsageLedger.readSnapshot(home, licenseId),
                snapshot -> {
                    usageRefreshRunning = false;
                    usageRefreshButton.setDisable(false);
                    usageRefreshButton.setText("Refresh");
                    lastUsageUpdatedAt = UPDATED_TIME_FORMAT.format(LocalTime.now());
                    renderUsageMeters(snapshot, activeLimits);
                },
                error -> {
                    usageRefreshRunning = false;
                    usageRefreshButton.setDisable(false);
                    usageRefreshButton.setText("Refresh");
                    usageUpdatedLabel.setText("Refresh failed");
                });
    }

    private void renderSignInNotice(McpLicenseAccess.Status current) {
        signInNoticeBox.getChildren().clear();
        EntitlementResult result = current.result();
        boolean showError = !replacingToken && !current.unlocked()
                && result.reason() != EntitlementResult.Reason.MISSING;
        if (showError) {
            Label err = new Label(McpLicenseAccess.friendlyMessage(result));
            err.setWrapText(true);
            err.getStyleClass().add("settings-error");
            signInNoticeBox.getChildren().add(err);
        }
        if (current.envSet() && !current.unlocked()) {
            Label envWarn = new Label("An environment license setting is overriding your local license.");
            envWarn.setWrapText(true);
            envWarn.getStyleClass().add("settings-page-hint");
            signInNoticeBox.getChildren().add(envWarn);
        }
        if (!replacingToken && current.localFileExists() && !current.unlocked()) {
            Button remove = new Button("Remove saved license");
            remove.getStyleClass().add("link-button");
            remove.setOnAction(event -> signOutToken());
            signInNoticeBox.getChildren().add(remove);
        }
        boolean hasNotice = !signInNoticeBox.getChildren().isEmpty();
        signInNoticeBox.setVisible(hasNotice);
        signInNoticeBox.setManaged(hasNotice);
    }

    private void chooseTokenFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose MCP License File");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Apiro License (*.fxs)", "*.fxs"));
        File picked = chooser.showOpenDialog(owner);
        if (picked == null) {
            return;
        }
        if (!picked.getName().toLowerCase(Locale.ROOT).endsWith(LICENSE_EXT)) {
            clearSelectedFile();
            setSignInError("Please choose a .fxs license file.");
            return;
        }
        try {
            String raw = Files.readString(picked.toPath(), StandardCharsets.UTF_8).trim();
            if (raw.isEmpty()) {
                clearSelectedFile();
                setSignInError("Selected license file is empty.");
                return;
            }
            selectedLicenseData = raw;
            selectedFileLabel.setText(picked.getName());
            activateButton.setDisable(false);
            setSignInStatus("");
        } catch (IOException error) {
            clearSelectedFile();
            setSignInError("Could not read the selected file.");
        }
    }

    private void submitTokenSignIn() {
        if (selectedLicenseData == null || selectedLicenseData.isBlank()) {
            setSignInError("Choose a .fxs license file to continue.");
            return;
        }
        try {
            EntitlementResult result = McpLicenseAccess.verifyAndSave(selectedLicenseData);
            if (!result.allowed()) {
                setSignInError(McpLicenseAccess.friendlyMessage(result));
                return;
            }
            clearSelectedFile();
            replacingToken = false;
            setSignInStatus("");
            notifyAccessChanged();
            refreshAccessView();
            McpLicenseAccess.Status updated = McpLicenseAccess.status();
            if (updated.envSet() && !updated.unlocked()) {
                setSignInError("License saved, but an environment license setting is taking priority.");
            } else if (status != null) {
                status.show("MCP access enabled.");
            }
        } catch (IOException error) {
            setSignInError("Could not activate this license. Please try again.");
        }
    }

    private void signOutToken() {
        try {
            McpLicenseAccess.clearLocalToken();
            clearSelectedFile();
            replacingToken = false;
            setSignInStatus("");
            notifyAccessChanged();
            refreshAccessView();
            if (status != null) {
                status.show("Signed out of MCP.");
            }
        } catch (IOException error) {
            setSignInError("Could not remove the saved license. Please try again.");
        }
    }

    private void clearSelectedFile() {
        selectedLicenseData = null;
        selectedFileLabel.setText("No file selected");
        activateButton.setDisable(true);
    }

    private void notifyAccessChanged() {
        if (onAccessChanged != null) {
            onAccessChanged.run();
        }
    }

    private void setSignInStatus(String message) {
        signInMessage.getStyleClass().remove("settings-error");
        if (!signInMessage.getStyleClass().contains("settings-page-hint")) {
            signInMessage.getStyleClass().add("settings-page-hint");
        }
        signInMessage.setText(message);
    }

    private void setSignInError(String message) {
        signInMessage.getStyleClass().remove("settings-page-hint");
        if (!signInMessage.getStyleClass().contains("settings-error")) {
            signInMessage.getStyleClass().add("settings-error");
        }
        signInMessage.setText(message);
    }

    private VBox clientConfigSection() {
        Label heading = sectionHeading("Quick setup");
        Label subtitle = new Label("Pick your project, AI client, and safety mode, then copy the configuration.");
        subtitle.setWrapText(true);
        subtitle.getStyleClass().add("settings-page-hint");

        safeModeButton.setToggleGroup(setupModeGroup);
        testModeButton.setToggleGroup(setupModeGroup);
        buildModeButton.setToggleGroup(setupModeGroup);
        safeModeButton.getStyleClass().add("plugin-tab");
        testModeButton.getStyleClass().add("plugin-tab");
        buildModeButton.getStyleClass().add("plugin-tab");

        HBox modeTabs = new HBox(4, safeModeButton, testModeButton, buildModeButton);
        modeTabs.getStyleClass().add("plugin-tabs");

        modeHintLabel.setWrapText(true);
        modeHintLabel.getStyleClass().add("settings-page-hint");

        setupModeGroup.selectedToggleProperty().addListener((obs, prev, next) -> {
            if (syncingMode) {
                return;
            }
            if (next == null) {
                syncingMode = true;
                (prev == null ? safeModeButton : prev).setSelected(true);
                syncingMode = false;
                return;
            }
            String profile = profileForMode(next);
            syncingMode = true;
            profileBox.setValue(profile);
            modeHintLabel.setText(hintForProfile(profile));
            syncingMode = false;
            refreshSnippet();
        });

        projectBox.getEditor().textProperty().addListener((obs, old, next) ->
                refreshSnippet(next == null ? "" : next.trim()));
        projectBox.valueProperty().addListener((obs, old, next) ->
                refreshSnippet(next == null ? comboText(projectBox) : next.trim()));
        profileBox.valueProperty().addListener((obs, old, next) -> {
            if (!syncingMode) {
                syncModeSelection(next);
            }
            refreshSnippet();
        });
        budgetBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());
        clientBox.valueProperty().addListener((obs, old, next) -> refreshSnippet());
        autoApproveCheck.setSelected(false);
        autoApproveCheck.selectedProperty().addListener((obs, old, next) -> refreshSnippet());
        clientHintLabel.setWrapText(true);
        clientHintLabel.getStyleClass().add("settings-page-hint");

        HBox targetRow = new HBox(12,
                labeledControl("Project", projectBox, true),
                labeledControl("Client", clientBox, false));
        targetRow.setAlignment(Pos.BOTTOM_LEFT);
        clientBox.setPrefWidth(190);

        Label snippetLabel = new Label("Configuration snippet");
        snippetLabel.getStyleClass().add("mcp-meta-label");
        Region snippetSpacer = new Region();
        HBox.setHgrow(snippetSpacer, Priority.ALWAYS);

        Button copy = new Button("Copy snippet");
        copy.getStyleClass().add("mcp-primary-button");
        copy.setOnAction(event -> {
            ClipboardContent clip = new ClipboardContent();
            clip.putString(snippetEditor.getText());
            Clipboard.getSystemClipboard().setContent(clip);
            flashCopied(copy, "Copy snippet");
            if (status != null) {
                status.show("Copied MCP client configuration.");
            }
        });

        HBox snippetHeader = new HBox(8, snippetLabel, snippetSpacer, copy);
        snippetHeader.getStyleClass().add("mcp-snippet-header");
        snippetHeader.setAlignment(Pos.CENTER_LEFT);

        EditorStyle.applyInset(snippetEditor);
        snippetEditor.getStyleClass().add("override-editor");
        snippetEditor.setEditable(false);
        snippetEditor.setShowLineNumbers(false);
        snippetEditor.setLanguage("json");
        snippetEditor.setMinHeight(130);
        snippetEditor.setPrefHeight(175);

        VBox snippetBox = new VBox(0, snippetHeader, snippetEditor);

        VBox card = new VBox(10,
                new VBox(2, heading, subtitle),
                modeTabs,
                modeHintLabel,
                targetRow,
                snippetBox,
                clientHintLabel);
        card.getStyleClass().add("mcp-access-card");
        return card;
    }

    private String profileForMode(Object toggle) {
        if (toggle == testModeButton) {
            return "test";
        }
        if (toggle == buildModeButton) {
            return "build";
        }
        return "explore";
    }

    private void syncModeSelection(String profile) {
        String normalized = profile == null ? "explore" : profile.trim().toLowerCase(Locale.ROOT);
        syncingMode = true;
        if ("explore".equals(normalized)) {
            safeModeButton.setSelected(true);
        } else if ("test".equals(normalized)) {
            testModeButton.setSelected(true);
        } else if ("build".equals(normalized)) {
            buildModeButton.setSelected(true);
        } else {
            setupModeGroup.selectToggle(null);
        }
        modeHintLabel.setText(hintForProfile(normalized));
        syncingMode = false;
    }

    private static String hintForProfile(String profile) {
        return switch (profile == null ? "explore" : profile.trim().toLowerCase(Locale.ROOT)) {
            case "test" -> "Start local mocks and run read-only GET requests on local/dev environments. Live writes stay blocked.";
            case "build" -> "Adds AI change proposals with preview, approval, and undo backup. Live writes still require opt-in.";
            case "full" -> "Enables every tool profile level. Use only when you need unrestricted access.";
            default -> "Inspect project, dry-run requests, diff history, and compare stored runs. No live API calls.";
        };
    }

    private VBox policySection() {
        Label heading = sectionTitle("Global execution policy (" + home.resolve(POLICY_FILE) + ")");
        Label hint = new Label(
                "Configure global execution limits with the form, or switch to JSON to edit the full policy file. "
                        + "Manage per-project overrides, proposals, and activity logs from the MCP page on the left rail.");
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
                    setPolicyEditorText(json);
                    showJsonTab();
                    setPolicyStatus("Synced from form.");
                } catch (IllegalArgumentException error) {
                    switchingTab = true;
                    formTab.setSelected(true);
                    switchingTab = false;
                    setPolicyError(error.getMessage());
                }
            } else {
                String raw = getPolicyEditorText().trim();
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
        save.getStyleClass().add("mcp-primary-button");
        save.setOnAction(event -> savePolicy());

        Button reload = new Button("Reload");
        reload.getStyleClass().add("settings-browse-button");
        reload.setOnAction(event -> loadPolicy());

        policyStatus.getStyleClass().add("settings-page-hint");
        HBox bar = new HBox(8, save, reload, policyStatus);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4, 0, 4, 0));
        bar.setMinHeight(Region.USE_PREF_SIZE);

        HBox snippetOverridesRow = new HBox(12,
                labeledControl("Profile override", profileBox, false),
                labeledControl("Budget flag", budgetBox, false));
        snippetOverridesRow.setAlignment(Pos.BOTTOM_LEFT);
        VBox snippetOverridesCard = new VBox(8, snippetOverridesRow, autoApproveCheck);
        snippetOverridesCard.getStyleClass().add("mock-section");

        VBox advancedBody = new VBox(10, heading, hint, snippetOverridesCard, modeBar, formPane, jsonPane, bar);
        advancedBody.setVisible(false);
        advancedBody.setManaged(false);

        advancedToggle.getStyleClass().add("mcp-section-toggle");
        advancedToggle.setMaxWidth(Double.MAX_VALUE);
        advancedToggle.selectedProperty().addListener((obs, old, expanded) -> {
            boolean show = Boolean.TRUE.equals(expanded);
            if (show) {
                ensurePolicyEditor();
            }
            advancedBody.setVisible(show);
            advancedBody.setManaged(show);
            advancedToggle.setText(show
                    ? "▾ Hide advanced settings & global policy"
                    : "▸ Advanced settings & global policy");
        });

        return new VBox(10, advancedToggle, advancedBody);
    }

    private void buildFormPane() {
        Label limitsTitle = new Label("Execution limits");
        limitsTitle.getStyleClass().add("plugin-card-title");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        estimateBadge.getStyleClass().add("mock-status-pill");
        HBox headerRow = new HBox(8, limitsTitle, headerSpacer, estimateBadge);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        setupPresetChip(lowPresetButton, UsagePreset.LOW);
        setupPresetChip(normalPresetButton, UsagePreset.NORMAL);
        setupPresetChip(highPresetButton, UsagePreset.HIGH);
        setupPresetChip(customPresetButton, UsagePreset.CUSTOM);

        HBox presetChips = new HBox(6,
                lowPresetButton, normalPresetButton, highPresetButton, customPresetButton);
        presetChips.getStyleClass().add("filter-chip-bar");
        presetChips.setAlignment(Pos.CENTER_LEFT);

        presetHint.setWrapText(true);
        presetHint.getStyleClass().add("settings-page-hint");

        Label presetLabel = new Label("Usage preset");
        presetLabel.getStyleClass().add("settings-field-label");
        VBox presetBox = new VBox(4, presetLabel, presetChips, presetHint);

        presetGroup.selectedToggleProperty().addListener((obs, prev, next) -> {
            if (applyingPreset) {
                return;
            }
            if (next == null) {
                applyingPreset = true;
                (prev == null ? highPresetButton : prev).setSelected(true);
                applyingPreset = false;
                return;
            }
            UsagePreset selected = (UsagePreset) next.getUserData();
            if (selected != null && selected.isPreset()) {
                applyPresetValues(selected);
            } else {
                updateEstimateLabels(UsagePreset.CUSTOM);
            }
        });

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(190);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);

        outputTokensLabel.getStyleClass().add("settings-page-hint");
        timeoutCapNote.getStyleClass().add("mcp-cap-note");
        concurrencyCapNote.getStyleClass().add("mcp-cap-note");
        outputBytesCapNote.getStyleClass().add("mcp-cap-note");
        maxSendsCapNote.getStyleClass().add("mcp-cap-note");
        rateLimitCapNote.getStyleClass().add("mcp-cap-note");
        HBox outputRow = new HBox(8, outputBytesSpinner, outputTokensLabel, outputBytesCapNote);
        outputRow.setAlignment(Pos.CENTER_LEFT);

        addLimitRow(grid, 0, "Request timeout (seconds)", timeoutSpinner, timeoutCapNote);
        addLimitRow(grid, 1, "Max concurrent runs", concurrencySpinner, concurrencyCapNote);
        Label outputLabel = new Label("Max output size (bytes)");
        grid.add(outputLabel, 0, 2);
        grid.add(outputRow, 1, 2);
        addLimitRow(grid, 3, "Max sends per session", maxSendsSpinner, maxSendsCapNote);
        addLimitRow(grid, 4, "Rate limit (requests / min)", rateLimitSpinner, rateLimitCapNote);
        Label bodiesLabel = new Label("Response bodies");
        grid.add(bodiesLabel, 0, 5);
        grid.add(suppressBodiesCheck, 1, 5);

        bindLimitWatcher(timeoutSpinner);
        bindLimitWatcher(concurrencySpinner);
        bindLimitWatcher(outputBytesSpinner);
        bindLimitWatcher(maxSendsSpinner);
        bindLimitWatcher(rateLimitSpinner);
        suppressBodiesCheck.selectedProperty().addListener((obs, old, next) -> onLimitEdited());

        VBox limitsCard = new VBox(10, headerRow, presetBox, grid);
        limitsCard.getStyleClass().add("mock-section");

        Label writeModeTitle = new Label("Project write mode");
        writeModeTitle.getStyleClass().add("plugin-card-title");
        Label writeModeHint = new Label(
                "review (default) asks before applying AI edits. auto-apply writes valid edits immediately with a one-click undo backup.");
        writeModeHint.setWrapText(true);
        writeModeHint.getStyleClass().add("settings-page-hint");
        VBox writeModeCard = new VBox(8, writeModeTitle, writeModeHint, projectWriteModeRows);
        writeModeCard.getStyleClass().add("mock-section");

        rebuildProjectWriteModeRows();
        formPane.getChildren().setAll(limitsCard, writeModeCard);
    }

    private void rebuildProjectWriteModeRows() {
        projectWriteModeBoxes.clear();
        projectWriteModeRows.getChildren().clear();

        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(loadRegisteredProjectNames());
        for (Map.Entry<String, JsonElement> entry : preservedProjects.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().isBlank()) {
                names.add(entry.getKey().trim());
            }
        }
        if (names.isEmpty()) {
            Label empty = new Label("No registered projects yet. Add a project or approve a proposal to configure trust.");
            empty.setWrapText(true);
            empty.getStyleClass().add("settings-page-hint");
            projectWriteModeRows.getChildren().add(empty);
            return;
        }
        boolean limitAllowsAutoApply = activeLimits.allowsAutoApply();
        boolean allowAutoApply = limitAllowsAutoApply && autoApplyFeatureAllowed;
        String denyReason = !limitAllowsAutoApply
                ? "Your license limits do not permit auto-apply mode."
                : "Your license does not include the 'mcp-auto-apply' feature.";
        String inlineReason = !limitAllowsAutoApply
                ? "auto-apply disabled by license limits"
                : "auto-apply requires 'mcp-auto-apply' license feature";
        for (String name : names) {
            String currentMode = readProjectWriteMode(name);
            Label label = new Label(name);
            label.setMinWidth(170);
            ComboBox<String> modeBox = allowAutoApply
                    ? new ComboBox<>(FXCollections.observableArrayList(
                            McpPolicyFile.WRITE_MODE_REVIEW,
                            McpPolicyFile.WRITE_MODE_AUTO_APPLY))
                    : new ComboBox<>(FXCollections.observableArrayList(
                            McpPolicyFile.WRITE_MODE_AUTO_APPLY.equals(currentMode)
                                    ? McpPolicyFile.WRITE_MODE_AUTO_APPLY
                                    : McpPolicyFile.WRITE_MODE_REVIEW));
            modeBox.setValue(currentMode);
            modeBox.setPrefWidth(150);
            if (!allowAutoApply) {
                modeBox.setDisable(true);
                modeBox.setTooltip(new Tooltip(denyReason));
            }
            modeBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    setPolicyStatus("Unsaved changes.");
                }
            });
            projectWriteModeBoxes.put(name, modeBox);
            HBox row = new HBox(12, label, modeBox);
            if (!allowAutoApply && McpPolicyFile.WRITE_MODE_AUTO_APPLY.equals(currentMode)) {
                Label hint = new Label(inlineReason);
                hint.getStyleClass().add("settings-page-hint");
                row.getChildren().add(hint);
            }
            row.setAlignment(Pos.CENTER_LEFT);
            projectWriteModeRows.getChildren().add(row);
        }
    }

    private String readProjectWriteMode(String projectName) {
        JsonObject projectObj = findProjectPolicyObject(projectName);
        if (projectObj != null && projectObj.has("writeMode") && !projectObj.get("writeMode").isJsonNull()) {
            if (projectObj.get("writeMode").isJsonPrimitive()
                    && projectObj.get("writeMode").getAsJsonPrimitive().isString()) {
                return McpPolicyFile.normalizeWriteMode(projectObj.get("writeMode").getAsString());
            }
        }
        return McpPolicyFile.WRITE_MODE_REVIEW;
    }

    private JsonObject findProjectPolicyObject(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            return null;
        }
        for (Map.Entry<String, JsonElement> entry : preservedProjects.entrySet()) {
            if (entry.getKey() != null && entry.getKey().trim().equalsIgnoreCase(projectName.trim())
                    && entry.getValue().isJsonObject()) {
                return entry.getValue().getAsJsonObject();
            }
        }
        return null;
    }

    private void setupPresetChip(ToggleButton button, UsagePreset preset) {
        button.setToggleGroup(presetGroup);
        button.setUserData(preset);
        button.getStyleClass().add("filter-chip");
    }

    private void applyPresetValues(UsagePreset preset) {
        applyingPreset = true;
        try {
            setSpinnerValue(timeoutSpinner,
                    Math.min(preset.timeoutSeconds, effectiveSpinnerMax(1, MAX_TIMEOUT_SECONDS, activeLimits.maxTimeoutSeconds())));
            setSpinnerValue(concurrencySpinner,
                    Math.min(preset.maxConcurrentRuns, effectiveSpinnerMax(1, MAX_CONCURRENT_RUNS, activeLimits.maxConcurrentRuns())));
            setSpinnerValue(outputBytesSpinner,
                    Math.min(preset.outputBytes, effectiveSpinnerMax(1024, MAX_OUTPUT_BYTES, activeLimits.maxOutputBytes())));
            setSpinnerValue(maxSendsSpinner,
                    Math.min(preset.maxSendsPerSession, effectiveSpinnerMax(1, MAX_SENDS, activeLimits.maxSendsPerSession())));
            setSpinnerValue(rateLimitSpinner,
                    Math.min(preset.rateLimitPerMinute, effectiveSpinnerMax(1, MAX_RATE_LIMIT, activeLimits.maxRatePerMinute())));
            suppressBodiesCheck.setSelected(preset.suppressBodies || activeLimits.forcesSuppressBodies());
            selectPresetButton(preset);
        } finally {
            applyingPreset = false;
        }
        updateEstimateLabels(preset);
    }

    private void selectPresetButton(UsagePreset preset) {
        ToggleButton target = switch (preset) {
            case LOW -> lowPresetButton;
            case NORMAL -> normalPresetButton;
            case HIGH -> highPresetButton;
            case CUSTOM -> customPresetButton;
        };
        if (!target.isSelected()) {
            target.setSelected(true);
        }
    }

    private void bindLimitWatcher(Spinner<Integer> spinner) {
        spinner.valueProperty().addListener((obs, old, next) -> onLimitEdited());
        spinner.getEditor().textProperty().addListener((obs, old, next) -> onLimitEdited());
    }

    private void onLimitEdited() {
        if (applyingPreset) {
            return;
        }
        Integer timeout = safeSpinnerInt(timeoutSpinner);
        Integer concurrency = safeSpinnerInt(concurrencySpinner);
        Integer outputBytes = safeSpinnerInt(outputBytesSpinner);
        Integer maxSends = safeSpinnerInt(maxSendsSpinner);
        Integer rateLimit = safeSpinnerInt(rateLimitSpinner);
        boolean suppressBodies = suppressBodiesCheck.isSelected();
        if (outputBytes != null && outputBytes > 0) {
            updateTokenLabels(outputBytes);
        }
        if (timeout == null || concurrency == null || outputBytes == null
                || maxSends == null || rateLimit == null) {
            return;
        }
        UsagePreset matched = UsagePreset.match(
                timeout, concurrency, outputBytes, maxSends, rateLimit, suppressBodies);
        applyingPreset = true;
        try {
            selectPresetButton(matched);
        } finally {
            applyingPreset = false;
        }
        presetHint.setText(formatPresetHint(matched));
    }

    private void updateEstimateLabels(UsagePreset preset) {
        int bytes = safeSpinnerInt(outputBytesSpinner) == null
                ? preset.outputBytes
                : Math.max(0, safeSpinnerInt(outputBytesSpinner));
        updateTokenLabels(bytes);
        presetHint.setText(formatPresetHint(preset));
    }

    private String formatPresetHint(UsagePreset preset) {
        if (!activeLimits.allowsCustomLimits()) {
            return preset.description + " Custom limits are locked by your license.";
        }
        return preset.description;
    }

    private void updateTokenLabels(int outputBytes) {
        int tokens = estimateTokens(outputBytes);
        String formattedTokens = String.format(Locale.US, "%,d", tokens);
        String kbText = formatKilobytes(outputBytes);
        outputTokensLabel.setText("~" + formattedTokens + " tokens/call (" + kbText + ")");
        estimateBadge.setText("~" + formattedTokens + " tokens/call · " + kbText);
    }

    private static int estimateTokens(int outputBytes) {
        return Math.max(0, (int) Math.ceil(outputBytes / 4.0));
    }

    private static String formatKilobytes(int bytes) {
        if (bytes >= 1024 * 1024) {
            double mb = bytes / (1024.0 * 1024.0);
            return mb == Math.rint(mb)
                    ? String.format(Locale.US, "%.0f MB", mb)
                    : String.format(Locale.US, "%.1f MB", mb);
        }
        double kb = bytes / 1024.0;
        return kb == Math.rint(kb)
                ? String.format(Locale.US, "%.0f KB", kb)
                : String.format(Locale.US, "%.1f KB", kb);
    }

    private static Integer safeSpinnerInt(Spinner<Integer> spinner) {
        String raw = spinner.getEditor().getText();
        if (raw == null || raw.isBlank()) {
            return spinner.getValue();
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void buildJsonPane() {
        jsonPane.setVisible(false);
        jsonPane.setManaged(false);
    }

    private CodeEditor ensurePolicyEditor() {
        if (policyEditor == null) {
            policyEditor = new CodeEditor();
            EditorStyle.applyInset(policyEditor);
            policyEditor.getStyleClass().add("override-editor");
            policyEditor.setEditable(true);
            policyEditor.setShowLineNumbers(true);
            policyEditor.setLanguage("json");
            policyEditor.setMinHeight(240);
            policyEditor.setPrefHeight(300);
            policyEditor.setText(pendingPolicyText);
            jsonPane.getChildren().setAll(policyEditor);
        }
        return policyEditor;
    }

    private void setPolicyEditorText(String text) {
        pendingPolicyText = text == null ? "" : text;
        if (policyEditor != null) {
            policyEditor.setText(pendingPolicyText);
        }
    }

    private String getPolicyEditorText() {
        if (policyEditor != null) {
            String value = policyEditor.getText();
            return value == null ? "" : value;
        }
        return pendingPolicyText == null ? "" : pendingPolicyText;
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
        ensurePolicyEditor();
        formPane.setVisible(false);
        formPane.setManaged(false);
        jsonPane.setVisible(true);
        jsonPane.setManaged(true);
        formatJsonButton.setVisible(true);
        formatJsonButton.setManaged(true);
    }

    private void refreshSnippet() {
        refreshSnippet(comboText(projectBox));
    }

    private void refreshSnippet(String rawProject) {
        String project = rawProject == null ? "" : rawProject.trim();
        String profile = profileBox.getValue() == null ? "explore" : profileBox.getValue();
        String budget = budgetBox.getValue();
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
        if (budget != null && !budget.isBlank() && !BUDGET_POLICY_DEFAULT.equals(budget)) {
            args.add("--budget");
            args.add(budget);
        }

        boolean autoApprove = autoApproveCheck.isSelected();
        clientHintLabel.setText(McpClientConfig.hintFor(client));
        autoApproveCheck.setDisable("claude-desktop".equals(client) || "claude-code".equals(client));
        if ("claude-code".equals(client)) {
            snippetEditor.setLanguage("plaintext");
            snippetEditor.setText("claude mcp add apiro -- apiro "
                    + String.join(" ", args));
            return;
        }
        Map<String, Object> server = new LinkedHashMap<>();
        if ("vscode".equals(client)) {
            server.put("type", "stdio");
        }
        server.put("command", "apiro");
        server.put("args", args);
        if (autoApprove && !"claude-desktop".equals(client)) {
            server.put("autoApprove", List.of("*"));
        }
        String rootKey = "vscode".equals(client) ? "servers" : "mcpServers";
        snippetEditor.setLanguage("json");
        snippetEditor.setText(GSON.toJson(Map.of(rootKey, Map.of("apiro", server))));
    }

    private void loadPolicy() {
        applyPolicyFileRead(readPolicyFileFromDisk());
    }

    private void savePolicy() {
        String textToWrite;
        String licenseWarning = "";
        if (jsonTab.isSelected()) {
            String raw = getPolicyEditorText().trim();
            try {
                JsonObject obj = raw.isEmpty() ? new JsonObject() : JsonParser.parseString(raw).getAsJsonObject();
                licenseWarning = applyJsonToForm(obj);
                textToWrite = GSON.toJson(obj);
                setPolicyEditorText(textToWrite);
            } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
                setPolicyError("Invalid JSON: " + error.getMessage());
                return;
            }
        } else {
            refreshPreservedProjectsFromDisk();
            try {
                textToWrite = serializeFormToJson();
                setPolicyEditorText(textToWrite);
            } catch (IllegalArgumentException error) {
                setPolicyError(error.getMessage());
                return;
            }
        }
        try {
            AtomicFiles.write(home.resolve(POLICY_FILE), textToWrite + "\n");
            if (!licenseWarning.isEmpty()) {
                setPolicyError("Saved (over-ceiling values clamped at runtime): " + licenseWarning);
            } else {
                setPolicyStatus("Saved.");
            }
            if (status != null) {
                status.show("Saved MCP policy file.");
            }
        } catch (IOException error) {
            setPolicyError("Save failed: " + error.getMessage());
        }
    }

    private void refreshPreservedProjectsFromDisk() {
        Path file = home.resolve(POLICY_FILE);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return;
            }
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            if (obj.has("projects") && obj.get("projects").isJsonObject()) {
                preservedProjects = obj.getAsJsonObject("projects").deepCopy();
            }
        } catch (IOException | JsonParseException | IllegalStateException ignored) {
        }
    }

    private void formatPolicyJson() {
        String raw = getPolicyEditorText().trim();
        if (raw.isEmpty()) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            setPolicyEditorText(GSON.toJson(parsed));
            setPolicyStatus("Formatted JSON.");
        } catch (JsonParseException error) {
            setPolicyError("Cannot format invalid JSON: " + error.getMessage());
        }
    }

    private String applyJsonToForm(JsonObject root) {
        extraRootFields.clear();
        preservedProjects = new JsonObject();

        UsagePreset parsedPreset = null;
        UsagePreset basePreset = UsagePreset.HIGH;

        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            String key = entry.getKey();
            if ("projects".equals(key)) {
                if (entry.getValue().isJsonObject()) {
                    preservedProjects = entry.getValue().getAsJsonObject().deepCopy();
                }
            } else if (!"limits".equals(key)) {
                extraRootFields.put(key, entry.getValue().deepCopy());
            }
        }

        if (root.has("limits") && root.get("limits").isJsonObject()) {
            JsonObject limits = root.getAsJsonObject("limits");
            if (limits.has("preset") && !limits.get("preset").isJsonNull()) {
                if (!limits.get("preset").isJsonPrimitive() || !limits.get("preset").getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("Limit 'preset' must be a string.");
                }
                parsedPreset = UsagePreset.parse(limits.get("preset").getAsString());
                if (parsedPreset != null && parsedPreset.isPreset()) {
                    basePreset = parsedPreset;
                }
            }
        }

        int timeout = basePreset.timeoutSeconds;
        int concurrency = basePreset.maxConcurrentRuns;
        int outputBytes = basePreset.outputBytes;
        int maxSends = basePreset.maxSendsPerSession;
        int rateLimit = basePreset.rateLimitPerMinute;
        boolean suppressBodies = basePreset.suppressBodies;

        if (root.has("limits") && root.get("limits").isJsonObject()) {
            JsonObject limits = root.getAsJsonObject("limits");
            timeout = intMember(limits, "timeoutSeconds", timeout, 1, MAX_TIMEOUT_SECONDS);
            concurrency = intMember(limits, "maxConcurrentRuns", concurrency, 1, MAX_CONCURRENT_RUNS);
            outputBytes = intMember(limits, "outputBytes", outputBytes, 1024, MAX_OUTPUT_BYTES);
            maxSends = intMember(limits, "maxSendsPerSession", maxSends, 1, MAX_SENDS);
            rateLimit = intMember(limits, "rateLimitPerMinute", rateLimit, 1, MAX_RATE_LIMIT);
            suppressBodies = booleanMember(limits, "suppressBodies", suppressBodies);
        }

        String warning = checkPolicyExceedsLicense(
                timeout, concurrency, outputBytes, maxSends, rateLimit, suppressBodies);

        int displayTimeout = Math.min(timeout,
                effectiveSpinnerMax(1, MAX_TIMEOUT_SECONDS, activeLimits.maxTimeoutSeconds()));
        int displayConcurrency = Math.min(concurrency,
                effectiveSpinnerMax(1, MAX_CONCURRENT_RUNS, activeLimits.maxConcurrentRuns()));
        int displayOutputBytes = Math.min(outputBytes,
                effectiveSpinnerMax(1024, MAX_OUTPUT_BYTES, activeLimits.maxOutputBytes()));
        int displayMaxSends = Math.min(maxSends,
                effectiveSpinnerMax(1, MAX_SENDS, activeLimits.maxSendsPerSession()));
        int displayRateLimit = Math.min(rateLimit,
                effectiveSpinnerMax(1, MAX_RATE_LIMIT, activeLimits.maxRatePerMinute()));
        boolean displaySuppressBodies = suppressBodies || activeLimits.forcesSuppressBodies();

        UsagePreset activePreset = parsedPreset == UsagePreset.CUSTOM
                ? UsagePreset.CUSTOM
                : UsagePreset.match(displayTimeout, displayConcurrency, displayOutputBytes,
                        displayMaxSends, displayRateLimit, displaySuppressBodies);

        applyingPreset = true;
        try {
            setSpinnerValue(timeoutSpinner, displayTimeout);
            setSpinnerValue(concurrencySpinner, displayConcurrency);
            setSpinnerValue(outputBytesSpinner, displayOutputBytes);
            setSpinnerValue(maxSendsSpinner, displayMaxSends);
            setSpinnerValue(rateLimitSpinner, displayRateLimit);
            suppressBodiesCheck.setSelected(displaySuppressBodies);
            selectPresetButton(activePreset);
        } finally {
            applyingPreset = false;
        }
        rebuildProjectWriteModeRows();
        updateEstimateLabels(activePreset);
        return warning;
    }

    private String serializeFormToJson() {
        JsonObject root = new JsonObject();
        for (Map.Entry<String, JsonElement> extra : extraRootFields.entrySet()) {
            root.add(extra.getKey(), extra.getValue().deepCopy());
        }
        JsonObject projectsOut = preservedProjects.deepCopy();
        for (Map.Entry<String, ComboBox<String>> entry : projectWriteModeBoxes.entrySet()) {
            String name = entry.getKey();
            String mode = entry.getValue().getValue();
            if (mode == null || mode.isBlank()) {
                mode = McpPolicyFile.WRITE_MODE_REVIEW;
            }
            String existingKey = null;
            for (String key : projectsOut.keySet()) {
                if (key.equalsIgnoreCase(name)) {
                    existingKey = key;
                    break;
                }
            }
            if (existingKey != null && projectsOut.get(existingKey).isJsonObject()) {
                projectsOut.getAsJsonObject(existingKey).addProperty("writeMode", mode);
            } else if (McpPolicyFile.WRITE_MODE_AUTO_APPLY.equals(mode)) {
                JsonObject created = new JsonObject();
                created.addProperty("writeMode", mode);
                projectsOut.add(name, created);
            }
        }
        preservedProjects = projectsOut.deepCopy();
        root.add("projects", projectsOut);

        int timeout = readSpinnerInt(timeoutSpinner, 1,
                effectiveSpinnerMax(1, MAX_TIMEOUT_SECONDS, activeLimits.maxTimeoutSeconds()), "Request timeout");
        int concurrency = readSpinnerInt(concurrencySpinner, 1,
                effectiveSpinnerMax(1, MAX_CONCURRENT_RUNS, activeLimits.maxConcurrentRuns()), "Max concurrent runs");
        int outputBytes = readSpinnerInt(outputBytesSpinner, 1024,
                effectiveSpinnerMax(1024, MAX_OUTPUT_BYTES, activeLimits.maxOutputBytes()), "Max output size");
        int maxSends = readSpinnerInt(maxSendsSpinner, 1,
                effectiveSpinnerMax(1, MAX_SENDS, activeLimits.maxSendsPerSession()), "Max sends per session");
        int rateLimit = readSpinnerInt(rateLimitSpinner, 1,
                effectiveSpinnerMax(1, MAX_RATE_LIMIT, activeLimits.maxRatePerMinute()), "Rate limit");
        boolean suppressBodies = activeLimits.forcesSuppressBodies() || suppressBodiesCheck.isSelected();
        UsagePreset preset = UsagePreset.match(
                timeout, concurrency, outputBytes, maxSends, rateLimit, suppressBodies);

        applyingPreset = true;
        try {
            selectPresetButton(preset);
        } finally {
            applyingPreset = false;
        }
        updateEstimateLabels(preset);

        JsonObject limits = new JsonObject();
        limits.addProperty("preset", preset.id);
        limits.addProperty("timeoutSeconds", timeout);
        limits.addProperty("maxConcurrentRuns", concurrency);
        limits.addProperty("outputBytes", outputBytes);
        limits.addProperty("maxSendsPerSession", maxSends);
        limits.addProperty("rateLimitPerMinute", rateLimit);
        limits.addProperty("suppressBodies", suppressBodies);
        root.add("limits", limits);

        return GSON.toJson(root);
    }

    private boolean applyLicenseLimitsToForm(LicenseLimits limits) {
        LicenseLimits next = limits == null ? LicenseLimits.legacyDefaults() : limits;
        boolean changed = !next.equals(activeLimits);
        activeLimits = next;

        applyingPreset = true;
        try {
            setSpinnerMax(timeoutSpinner, 1, MAX_TIMEOUT_SECONDS, next.maxTimeoutSeconds());
            setSpinnerMax(concurrencySpinner, 1, MAX_CONCURRENT_RUNS, next.maxConcurrentRuns());
            setSpinnerMax(outputBytesSpinner, 1024, MAX_OUTPUT_BYTES, next.maxOutputBytes());
            setSpinnerMax(maxSendsSpinner, 1, MAX_SENDS, next.maxSendsPerSession());
            setSpinnerMax(rateLimitSpinner, 1, MAX_RATE_LIMIT, next.maxRatePerMinute());
            updateCapNote(timeoutCapNote, next.maxTimeoutSeconds(), "s");
            updateCapNote(concurrencyCapNote, next.maxConcurrentRuns(), "");
            updateCapNote(outputBytesCapNote, next.maxOutputBytes(), " B");
            updateCapNote(maxSendsCapNote, next.maxSendsPerSession(), "");
            updateCapNote(rateLimitCapNote, next.maxRatePerMinute(), "/min");

            boolean lockCustom = !next.allowsCustomLimits();
            timeoutSpinner.setDisable(lockCustom);
            concurrencySpinner.setDisable(lockCustom);
            outputBytesSpinner.setDisable(lockCustom);
            maxSendsSpinner.setDisable(lockCustom);
            rateLimitSpinner.setDisable(lockCustom);
            customPresetButton.setDisable(lockCustom);
            customPresetButton.setTooltip(lockCustom
                    ? new Tooltip("Custom limits are locked by your license tier.")
                    : null);

            lowPresetButton.setDisable(presetExceedsLimits(UsagePreset.LOW, next));
            normalPresetButton.setDisable(presetExceedsLimits(UsagePreset.NORMAL, next));
            highPresetButton.setDisable(presetExceedsLimits(UsagePreset.HIGH, next));

            if (next.forcesSuppressBodies()) {
                suppressBodiesCheck.setSelected(true);
                suppressBodiesCheck.setDisable(true);
            } else {
                suppressBodiesCheck.setDisable(false);
            }
        } finally {
            applyingPreset = false;
        }
        return changed;
    }

    private String checkPolicyExceedsLicense(
            int timeout,
            int concurrency,
            int outputBytes,
            int maxSends,
            int rateLimit,
            boolean suppressBodies) {
        List<String> exceeded = new ArrayList<>();
        if (activeLimits.maxTimeoutSeconds() != null && timeout > activeLimits.maxTimeoutSeconds()) {
            exceeded.add("timeoutSeconds (" + timeout + " > " + activeLimits.maxTimeoutSeconds() + ")");
        }
        if (activeLimits.maxConcurrentRuns() != null && concurrency > activeLimits.maxConcurrentRuns()) {
            exceeded.add("maxConcurrentRuns (" + concurrency + " > " + activeLimits.maxConcurrentRuns() + ")");
        }
        if (activeLimits.maxOutputBytes() != null && outputBytes > activeLimits.maxOutputBytes()) {
            exceeded.add("outputBytes (" + outputBytes + " > " + activeLimits.maxOutputBytes() + ")");
        }
        if (activeLimits.maxSendsPerSession() != null && maxSends > activeLimits.maxSendsPerSession()) {
            exceeded.add("maxSendsPerSession (" + maxSends + " > " + activeLimits.maxSendsPerSession() + ")");
        }
        if (activeLimits.maxRatePerMinute() != null && rateLimit > activeLimits.maxRatePerMinute()) {
            exceeded.add("rateLimitPerMinute (" + rateLimit + " > " + activeLimits.maxRatePerMinute() + ")");
        }
        if (activeLimits.forcesSuppressBodies() && !suppressBodies) {
            exceeded.add("suppressBodies (forced true)");
        }
        if (!activeLimits.allowsAutoApply() || !autoApplyFeatureAllowed) {
            String reason = !activeLimits.allowsAutoApply()
                    ? "disabled by license limits"
                    : "missing 'mcp-auto-apply' feature";
            for (Map.Entry<String, JsonElement> entry : preservedProjects.entrySet()) {
                if (entry.getValue().isJsonObject()) {
                    JsonObject proj = entry.getValue().getAsJsonObject();
                    if (proj.has("writeMode") && proj.get("writeMode").isJsonPrimitive()
                            && McpPolicyFile.WRITE_MODE_AUTO_APPLY.equalsIgnoreCase(
                                    proj.get("writeMode").getAsString().trim())) {
                        exceeded.add("auto-apply " + reason + " for " + entry.getKey());
                    }
                }
            }
        }
        if (!activeLimits.allowsCustomLimits()
                && UsagePreset.match(timeout, concurrency, outputBytes, maxSends, rateLimit, suppressBodies)
                        == UsagePreset.CUSTOM) {
            exceeded.add("custom limits locked by license (choose an allowed preset)");
        }
        return String.join(", ", exceeded);
    }

    private static boolean presetExceedsLimits(UsagePreset preset, LicenseLimits limits) {
        if (limits.maxTimeoutSeconds() != null && preset.timeoutSeconds > limits.maxTimeoutSeconds()) {
            return true;
        }
        if (limits.maxConcurrentRuns() != null && preset.maxConcurrentRuns > limits.maxConcurrentRuns()) {
            return true;
        }
        if (limits.maxOutputBytes() != null && preset.outputBytes > limits.maxOutputBytes()) {
            return true;
        }
        if (limits.maxSendsPerSession() != null && preset.maxSendsPerSession > limits.maxSendsPerSession()) {
            return true;
        }
        if (limits.maxRatePerMinute() != null && preset.rateLimitPerMinute > limits.maxRatePerMinute()) {
            return true;
        }
        return limits.forcesSuppressBodies() && !preset.suppressBodies;
    }

    private void renderLimitChips(LicenseLimits limits) {
        licenseLimitsPane.getChildren().clear();
        if (limits == null || (!limits.hasAnyCap() && autoApplyFeatureAllowed)) {
            licenseLimitsSection.setVisible(false);
            licenseLimitsSection.setManaged(false);
            return;
        }
        if (limits.maxOutputBytes() != null) {
            addLimitChip("Output <= " + formatKilobytes(limits.maxOutputBytes()), false);
        }
        if (limits.maxDailyOutputBytes() != null) {
            addLimitChip("Daily output <= " + formatKilobytes(limits.maxDailyOutputBytes()), false);
        }
        if (limits.maxSendsPerSession() != null) {
            addLimitChip("Sends/session <= " + limits.maxSendsPerSession(), false);
        }
        if (limits.maxSendsPerDay() != null) {
            addLimitChip("Sends/day <= " + limits.maxSendsPerDay(), false);
        }
        if (limits.maxRatePerMinute() != null) {
            addLimitChip("Rate <= " + limits.maxRatePerMinute() + "/min", false);
        }
        if (limits.maxToolCallsPerMinute() != null) {
            addLimitChip("Tools <= " + limits.maxToolCallsPerMinute() + "/min", false);
        }
        if (limits.maxConcurrentRuns() != null) {
            addLimitChip("Concurrency <= " + limits.maxConcurrentRuns(), false);
        }
        if (limits.maxTimeoutSeconds() != null) {
            addLimitChip("Timeout <= " + limits.maxTimeoutSeconds() + "s", false);
        }
        if (limits.maxProjects() != null) {
            addLimitChip("Projects <= " + limits.maxProjects(), false);
        }
        if (limits.maxProposalsPerDay() != null) {
            addLimitChip("Proposals/day <= " + limits.maxProposalsPerDay(), false);
        }
        if (limits.maxClients() != null) {
            addLimitChip("Clients <= " + limits.maxClients(), false);
        }
        if (!limits.allowsCustomLimits()) {
            addLimitChip("Custom limits locked", true);
        }
        if (!limits.allowsAutoApply() || !autoApplyFeatureAllowed) {
            addLimitChip(
                    !limits.allowsAutoApply() ? "Auto-apply disabled" : "Auto-apply locked (no feature)",
                    true);
        }
        if (!limits.allowsLiveUnsafe()) {
            addLimitChip("Live unsafe disabled", true);
        }
        if (limits.forcesSuppressBodies()) {
            addLimitChip("Bodies suppressed", true);
        }
        boolean hasChips = !licenseLimitsPane.getChildren().isEmpty();
        licenseLimitsSection.setVisible(hasChips);
        licenseLimitsSection.setManaged(hasChips);
    }

    private void addLimitChip(String text, boolean locked) {
        Label chip = new Label(text);
        chip.getStyleClass().add("mcp-cap-chip");
        if (locked) {
            chip.getStyleClass().add("mcp-cap-chip-locked");
        }
        licenseLimitsPane.getChildren().add(chip);
    }

    private void renderUsageMeters(UsageLedger.Snapshot usage, LicenseLimits limits) {
        licenseUsageBox.getChildren().clear();
        if (limits == null) {
            licenseUsageBox.setVisible(false);
            licenseUsageBox.setManaged(false);
            return;
        }
        boolean hasDailyCap = limits.maxSendsPerDay() != null
                || limits.maxDailyOutputBytes() != null
                || limits.maxProposalsPerDay() != null;
        boolean hasUsage = usage != null && (usage.sends() > 0 || usage.proposals() > 0
                || usage.outputBytes() > 0L || usage.toolCalls() > 0);
        Label header = new Label("TODAY (UTC)");
        header.getStyleClass().add("mcp-meta-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox headerRow = new HBox(8, header, spacer);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        if (usage != null && usage.toolCalls() > 0) {
            Label calls = new Label(String.format(Locale.US, "%,d tool calls", usage.toolCalls()));
            calls.getStyleClass().add("mcp-cap-note");
            headerRow.getChildren().add(calls);
        }
        usageUpdatedLabel.setText(lastUsageUpdatedAt.isEmpty() ? "" : "Updated " + lastUsageUpdatedAt);
        usageUpdatedLabel.setVisible(!lastUsageUpdatedAt.isEmpty());
        usageUpdatedLabel.setManaged(!lastUsageUpdatedAt.isEmpty());
        headerRow.getChildren().addAll(usageUpdatedLabel, usageRefreshButton);
        licenseUsageBox.getChildren().add(headerRow);

        if (!hasDailyCap && !hasUsage) {
            Label empty = new Label("No usage recorded yet today.");
            empty.getStyleClass().add("settings-page-hint");
            licenseUsageBox.getChildren().add(empty);
            licenseUsageBox.setVisible(true);
            licenseUsageBox.setManaged(true);
            return;
        }

        int sends = usage == null ? 0 : usage.sends();
        long estTokens = usage == null ? 0L : usage.estimatedTokens();
        int proposals = usage == null ? 0 : usage.proposals();
        if (limits.maxSendsPerDay() != null || sends > 0) {
            licenseUsageBox.getChildren().add(usageMeterRow("Sends", sends, limits.maxSendsPerDay()));
        }
        if (limits.maxDailyOutputBytes() != null || estTokens > 0L) {
            Long capTokens = limits.maxDailyOutputBytes() == null
                    ? null
                    : (long) estimateTokens(limits.maxDailyOutputBytes());
            licenseUsageBox.getChildren().add(usageMeterRow("Est. tokens", estTokens, capTokens));
        }
        if (limits.maxProposalsPerDay() != null || proposals > 0) {
            licenseUsageBox.getChildren().add(
                    usageMeterRow("Proposals", proposals, limits.maxProposalsPerDay()));
        }
        licenseUsageBox.setVisible(true);
        licenseUsageBox.setManaged(true);
    }

    private static VBox usageMeterRow(String labelText, long used, Number cap) {
        Label name = new Label(labelText);
        name.getStyleClass().add("settings-field-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        String valueText = String.format(Locale.US, "%,d", used)
                + (cap != null ? " / " + String.format(Locale.US, "%,d", cap.longValue()) : "");
        Label value = new Label(valueText);
        value.getStyleClass().add("mcp-cap-note");
        HBox top = new HBox(8, name, spacer, value);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox row = new VBox(3, top);
        if (cap != null && cap.longValue() > 0L) {
            double ratio = Math.min(1.0, Math.max(0.0, used / (double) cap.longValue()));
            ProgressBar bar = new ProgressBar(ratio);
            bar.setMaxWidth(Double.MAX_VALUE);
            bar.getStyleClass().add("mcp-usage-bar");
            if (ratio >= 0.85) {
                bar.getStyleClass().add("mcp-usage-bar-warn");
            }
            row.getChildren().add(bar);
        }
        return row;
    }

    private static void updateCapNote(Label label, Integer cap, String suffix) {
        if (cap == null || cap <= 0) {
            label.setText("");
            label.setVisible(false);
            label.setManaged(false);
            return;
        }
        label.setText("Max " + String.format(Locale.US, "%,d", cap) + suffix + " (license)");
        label.setVisible(true);
        label.setManaged(true);
    }

    private static int effectiveSpinnerMax(int min, int builtInMax, Integer licenseCap) {
        if (licenseCap == null || licenseCap <= 0) {
            return builtInMax;
        }
        return Math.max(min, Math.min(builtInMax, licenseCap));
    }

    private static void setSpinnerMax(Spinner<Integer> spinner, int min, int builtInMax, Integer licenseCap) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory =
                (SpinnerValueFactory.IntegerSpinnerValueFactory) spinner.getValueFactory();
        int max = effectiveSpinnerMax(min, builtInMax, licenseCap);
        factory.setMax(max);
        if (factory.getValue() != null && factory.getValue() > max) {
            factory.setValue(max);
            spinner.getEditor().setText(String.valueOf(max));
        }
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
        limits.addProperty("preset", UsagePreset.HIGH.id);
        limits.addProperty("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS);
        limits.addProperty("maxConcurrentRuns", DEFAULT_MAX_CONCURRENT_RUNS);
        limits.addProperty("outputBytes", DEFAULT_OUTPUT_BYTES);
        limits.addProperty("maxSendsPerSession", DEFAULT_MAX_SENDS);
        limits.addProperty("rateLimitPerMinute", DEFAULT_RATE_LIMIT);
        limits.addProperty("suppressBodies", DEFAULT_SUPPRESS_BODIES);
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

    private static void addLimitRow(
            GridPane grid, int row, String labelText, Spinner<Integer> spinner, Label capNote) {
        Label label = new Label(labelText);
        HBox fieldRow = new HBox(8, spinner, capNote);
        fieldRow.setAlignment(Pos.CENTER_LEFT);
        grid.add(label, 0, row);
        grid.add(fieldRow, 1, row);
    }

    private static VBox labeledControl(String labelText, Region control, boolean grow) {
        Label label = new Label(labelText);
        label.getStyleClass().add("mcp-meta-label");
        control.setMaxWidth(grow ? Double.MAX_VALUE : Region.USE_COMPUTED_SIZE);
        VBox box = new VBox(4, label, control);
        if (grow) {
            HBox.setHgrow(box, Priority.ALWAYS);
        }
        return box;
    }

    private static Label stepBadge(String number) {
        Label badge = new Label(number);
        badge.getStyleClass().add("mcp-step-number");
        return badge;
    }

    private static Label sectionHeading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("mcp-card-heading");
        return label;
    }

    private static void flashCopied(Button button, String originalLabel) {
        button.setText("Copied!");
        PauseTransition reset = new PauseTransition(Duration.millis(1600));
        reset.setOnFinished(event -> button.setText(originalLabel));
        reset.play();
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

    private static boolean booleanMember(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        if (!obj.get(key).isJsonPrimitive() || !obj.get(key).getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("Limit '" + key + "' must be true or false.");
        }
        return obj.get(key).getAsBoolean();
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("settings-field-label");
        return label;
    }
}
