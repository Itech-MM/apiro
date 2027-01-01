package io.github.itech_mm.apiro.ui.page.mcp;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_framework.java_fx.utils.concurrent.BackgroundTaskService;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.model.Project;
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
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.settings.McpLicenseAccess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.fxmisc.richtext.CodeArea;

/**
 * Modal review dialog shown when MCP produces a new proposal. Matches Apiro's
 * AbstractFxDialog chrome and lets the user approve selected changes, reject,
 * or dismiss to review later in the MCP page.
 */
public final class ProposalReviewDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private final FileProposalStore proposalStore;
    private final ProjectSession session;
    private final AppStatus status;
    private final Runnable onChanged;
    private final Runnable onClosed;

    private final OpenProject openTarget;
    private final Path projectFile;
    private final ProposalSet proposal;

    private final Map<String, CheckBox> changeBoxes = new LinkedHashMap<>();
    private final CodeEditor diffEditor = new CodeEditor();
    private final ToggleButton wrapToggle = new ToggleButton();
    private final Label statusLabel = new Label();
    private final CheckBox trustProjectCheck = new CheckBox("Trust this project (auto-apply future valid edits)");
    private final Button undoButton = new Button("Undo AI change");
    private final Button acceptButton = new Button("Accept selected");
    private final Button rejectButton = new Button("Reject");

    private String currentDiff = "";
    private int diffRenderSeq;
    private boolean closed;
    private double dragOffsetX;
    private double dragOffsetY;

    private ProposalReviewDialog(
            Stage owner,
            ProposalSet rawProposal,
            FileProposalStore proposalStore,
            ProjectSession session,
            AppStatus status,
            Runnable onChanged,
            Runnable onClosed) {
        super(owner, 0);
        this.proposalStore = proposalStore;
        this.session = session;
        this.status = status;
        this.onChanged = onChanged;
        this.onClosed = onClosed;

        TargetProject resolved = resolveTarget(session, rawProposal.project());
        this.openTarget = resolved.openProject();
        this.projectFile = resolved.file();
        this.proposal = effectiveProposal(rawProposal, resolved);

        HBox header = buildHeader();

        Label titleLabel = new Label(proposal.title().isBlank() ? "Untitled proposal" : proposal.title());
        titleLabel.getStyleClass().add("mcp-card-title");
        titleLabel.setWrapText(true);
        HBox.setHgrow(titleLabel, Priority.ALWAYS);

        Label statusPill = new Label();
        statusPill.getStyleClass().add("mock-status-pill");
        statusPill.setMinWidth(Region.USE_PREF_SIZE);
        applyStatusPill(statusPill, proposal.status());

        HBox titleRow = new HBox(8, titleLabel, statusPill);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label metaLabel = new Label(buildMetaText(proposal));
        metaLabel.getStyleClass().add("settings-page-hint");
        metaLabel.setWrapText(true);
        show(metaLabel, !metaLabel.getText().isBlank());

        Label changesLabel = new Label("Changes (" + proposal.changes().size() + ")");
        changesLabel.getStyleClass().add("settings-field-label");

        Region checksSpacer = new Region();
        HBox.setHgrow(checksSpacer, Priority.ALWAYS);

        Button selectAllButton = new Button("Select all");
        selectAllButton.getStyleClass().add("filter-chip");
        selectAllButton.setFocusTraversable(false);
        selectAllButton.setOnAction(event -> setAllChecks(true));

        Button selectNoneButton = new Button("Select none");
        selectNoneButton.getStyleClass().add("filter-chip");
        selectNoneButton.setFocusTraversable(false);
        selectNoneButton.setOnAction(event -> setAllChecks(false));

        boolean canDecide = proposal.status() == ProposalSet.Status.PENDING;
        selectAllButton.setDisable(!canDecide || proposal.changes().isEmpty());
        selectNoneButton.setDisable(!canDecide || proposal.changes().isEmpty());

        HBox checksHeader = new HBox(6, changesLabel, checksSpacer, selectAllButton, selectNoneButton);
        checksHeader.setAlignment(Pos.CENTER_LEFT);

        VBox checksBox = new VBox(5);
        for (ProposedChange change : proposal.changes()) {
            String summary = change.summary().isBlank() ? change.targetId() : change.summary();
            CheckBox box = new CheckBox(change.type() + ": " + summary);
            box.setWrapText(true);
            box.setSelected(canDecide ? proposal.validation().valid() : proposal.acceptedChangeIds().contains(change.id()));
            box.setDisable(!canDecide);
            box.selectedProperty().addListener((obs, oldV, newV) -> updateDiff());
            changeBoxes.put(change.id(), box);
            checksBox.getChildren().add(box);
        }

        ScrollPane checksScroll = new ScrollPane(checksBox);
        checksScroll.setFitToWidth(true);
        checksScroll.setPrefHeight(Math.min(130, Math.max(44, proposal.changes().size() * 28.0 + 12.0)));
        checksScroll.setMaxHeight(160);
        checksScroll.getStyleClass().add("mcp-checks-scroll");

        VBox metaCard = new VBox(6, titleRow, metaLabel, checksHeader, checksScroll);
        metaCard.getStyleClass().add("mcp-detail-card");

        Label diffLabel = new Label("Diff preview");
        diffLabel.getStyleClass().add("settings-field-label");

        wrapToggle.setGraphic(icon("icon-wrap", true));
        wrapToggle.getStyleClass().add("filter-chip");
        wrapToggle.setTooltip(new Tooltip("Soft-wrap JSON diff"));
        wrapToggle.setFocusTraversable(false);
        wrapToggle.selectedProperty().addListener((obs, oldV, newV) ->
                applyEditorWrap(diffEditor, Boolean.TRUE.equals(newV)));

        Button copyDiffButton = new Button();
        copyDiffButton.setGraphic(icon("icon-copy", true));
        copyDiffButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        copyDiffButton.setTooltip(new Tooltip("Copy proposal diff JSON"));
        copyDiffButton.setFocusTraversable(false);
        copyDiffButton.setOnAction(event -> copyDiff());

        Region diffSpacer = new Region();
        HBox.setHgrow(diffSpacer, Priority.ALWAYS);
        HBox diffToolbar = new HBox(6, diffLabel, diffSpacer, wrapToggle, copyDiffButton);
        diffToolbar.setAlignment(Pos.CENTER_LEFT);
        diffToolbar.getStyleClass().add("mcp-editor-toolbar");

        EditorStyle.applyInset(diffEditor);
        diffEditor.getStyleClass().addAll("override-editor", "mcp-code-editor");
        diffEditor.setEditable(false);
        diffEditor.setShowLineNumbers(true);
        diffEditor.setLanguage("json");
        diffEditor.setMinHeight(200);
        diffEditor.setPrefHeight(260);
        VBox.setVgrow(diffEditor, Priority.ALWAYS);

        statusLabel.setWrapText(true);
        statusLabel.getStyleClass().add("settings-page-hint");
        HBox.setHgrow(statusLabel, Priority.ALWAYS);

        boolean hasTargetFile = projectFile != null && Files.isRegularFile(projectFile);
        if (proposal.status() == ProposalSet.Status.STALE) {
            statusLabel.setText("Project changed since this proposal was created. Re-propose from MCP.");
        } else if (!hasTargetFile && canDecide) {
            statusLabel.setText("Project '" + proposal.project()
                    + "' was not found on this device. You can reject or review later.");
        }

        VBox body = new VBox(10, metaCard, diffToolbar, diffEditor);
        body.getStyleClass().add("settings-content");
        body.setPadding(new Insets(14, 16, 14, 16));
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(740);
        shell.setMaxWidth(860);
        shell.setPrefHeight(580);
        shell.setMaxHeight(700);

        Button laterButton = new Button("Later");
        laterButton.getStyleClass().add("dialog-close-button");
        laterButton.setMinWidth(Region.USE_PREF_SIZE);
        laterButton.setOnAction(event -> close());

        boolean isAutoApplied = proposal.status() == ProposalSet.Status.AUTO_APPLIED;
        boolean hasBackup = isAutoApplied && backupStore().exists(proposal.project(), proposal.id());
        undoButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        undoButton.setMinWidth(Region.USE_PREF_SIZE);
        undoButton.setDisable(!hasBackup || !hasTargetFile);
        undoButton.setOnAction(event -> undoProposal());
        show(undoButton, isAutoApplied);

        trustProjectCheck.getStyleClass().add("settings-page-hint");
        trustProjectCheck.setWrapText(true);
        trustProjectCheck.setDisable(true);
        boolean showTrust = canDecide && hasTargetFile;
        show(trustProjectCheck, showTrust);
        if (showTrust) {
            BackgroundTaskService.getInstance().executeTask(
                    McpLicenseAccess::status,
                    licenseStatus -> {
                        if (licenseStatus.autoApplyAllowed()) {
                            trustProjectCheck.setDisable(false);
                            trustProjectCheck.setTooltip(null);
                        } else {
                            trustProjectCheck.setSelected(false);
                            trustProjectCheck.setDisable(true);
                            String reason = !licenseStatus.unlocked()
                                    ? "An active MCP license is required for auto-apply."
                                    : !licenseStatus.result().limits().allowsAutoApply()
                                            ? "Your license limits do not permit auto-apply mode."
                                            : "Your license does not include the 'mcp-auto-apply' feature.";
                            trustProjectCheck.setTooltip(new Tooltip(reason));
                        }
                    },
                    error -> trustProjectCheck.setDisable(true));
        }

        rejectButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
        rejectButton.setMinWidth(Region.USE_PREF_SIZE);
        rejectButton.setDisable(!canDecide);
        rejectButton.setOnAction(event -> rejectProposal());
        show(rejectButton, !isAutoApplied);

        acceptButton.getStyleClass().add("mcp-primary-button");
        acceptButton.setMinWidth(Region.USE_PREF_SIZE);
        acceptButton.setDisable(!canDecide || !proposal.validation().valid()
                || proposal.changes().isEmpty() || !hasTargetFile);
        acceptButton.setOnAction(event -> acceptProposal());
        show(acceptButton, !isAutoApplied);

        if (isAutoApplied && !hasBackup) {
            statusLabel.setText("Undo backup not found for this proposal.");
        }

        HBox buttons = new HBox(8, statusLabel, laterButton, undoButton, rejectButton, acceptButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(6, shell, trustProjectCheck, buttons);
        container.getStyleClass().add("alert-container");

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                ProposalReviewDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                ProposalReviewDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                ProposalReviewDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));

        updateDiff();

        dialogStage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> Platform.runLater(() -> {
            scheduleDiffRefresh(currentDiff);
            rootPane.requestFocus();
        }));
    }

    public static ProposalReviewDialog openAsync(
            Window owner,
            ProposalSet proposal,
            FileProposalStore proposalStore,
            ProjectSession session,
            AppStatus status,
            Runnable onChanged,
            Runnable onClosed) {
        Stage stage = owner instanceof Stage s ? s : null;
        ProposalReviewDialog dialog = FxThread.call(() -> new ProposalReviewDialog(
                stage, proposal, proposalStore, session, status, onChanged, onClosed));
        dialog.showAsync();
        return dialog;
    }

    public ProposalSet proposal() {
        return proposal;
    }

    @Override
    protected void afterClosed() {
        closed = true;
        if (onClosed != null) {
            Platform.runLater(onClosed);
        }
    }

    private HBox buildHeader() {
        Region headerIcon = icon("icon-mcp", false);
        Label title = new Label("MCP Proposal");
        title.getStyleClass().add("settings-header-title");

        String projectText = proposal.project().isBlank() ? "Review changes" : proposal.project();
        Label subtitle = new Label(projectText);
        subtitle.getStyleClass().add("settings-header-subtitle");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button closeButton = new Button();
        closeButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        closeButton.setGraphic(icon("icon-close", true));
        closeButton.setTooltip(new Tooltip("Close (Esc)"));
        closeButton.setFocusTraversable(false);
        closeButton.setOnAction(event -> close());

        HBox header = new HBox(8, headerIcon, title, subtitle, spacer, closeButton);
        header.getStyleClass().add("settings-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setOnMousePressed(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                dragOffsetX = event.getScreenX() - window.getX();
                dragOffsetY = event.getScreenY() - window.getY();
            }
        });
        header.setOnMouseDragged(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                window.setX(event.getScreenX() - dragOffsetX);
                window.setY(event.getScreenY() - dragOffsetY);
            }
        });
        return header;
    }

    private void setAllChecks(boolean selected) {
        for (CheckBox box : changeBoxes.values()) {
            if (!box.isDisable()) {
                box.setSelected(selected);
            }
        }
        updateDiff();
    }

    private void updateDiff() {
        Set<String> checked = selectedChangeIds();
        currentDiff = ProposalApplier.previewDiffJson(proposal, checked);
        scheduleDiffRefresh(currentDiff);
    }

    private void scheduleDiffRefresh(String json) {
        String safe = json == null ? "" : json;
        diffEditor.setLanguage("json");
        diffEditor.setText(safe);
        int token = ++diffRenderSeq;
        Platform.runLater(() -> {
            if (closed || token != diffRenderSeq) {
                return;
            }
            EditorStyle.reapply(diffEditor, true);
            diffEditor.setLanguage("json");
            if (safe.isEmpty()) {
                diffEditor.setText("");
            } else {
                diffEditor.setText("");
                diffEditor.setText(safe);
            }
            applyEditorWrap(diffEditor, wrapToggle.isSelected());
            diffEditor.requestLayout();
        });
    }

    private void acceptProposal() {
        if (projectFile == null || !Files.isRegularFile(projectFile)) {
            statusLabel.setText("Project file not found.");
            return;
        }
        Set<String> acceptedIds = selectedChangeIds();
        if (acceptedIds.isEmpty()) {
            statusLabel.setText("Select at least one change to accept.");
            return;
        }
        try {
            ProjectStore.Opened opened = ProjectStore.open(projectFile);
            if (ProposalValidator.isStale(proposal, opened.project())) {
                proposalStore.save(proposal.withStatus(ProposalSet.Status.STALE));
                statusLabel.setText("Proposal is stale because the project changed.");
                acceptButton.setDisable(true);
                rejectButton.setDisable(true);
                notifyChanged();
                return;
            }
            Project updated = ProposalApplier.applySelected(
                    opened.project(), proposal.changes(), acceptedIds);
            ProjectStore.save(updated, opened.state(), projectFile);
            if (openTarget != null && session != null && session.projects().contains(openTarget)) {
                openTarget.updateProject(current -> updated);
            }
            ProposalSet.Status nextStatus = acceptedIds.size() == proposal.changes().size()
                    ? ProposalSet.Status.ACCEPTED
                    : ProposalSet.Status.PARTIAL;
            proposalStore.save(proposal.withStatus(
                    nextStatus, List.copyOf(acceptedIds), Instant.now().toString()));
            String trustMessage = "";
            if (trustProjectCheck.isSelected() && !proposal.project().isBlank()) {
                try {
                    McpPolicyFile.setProjectWriteMode(
                            workspaceHome(), proposal.project(), McpPolicyFile.WRITE_MODE_AUTO_APPLY);
                    trustMessage = " Trusted '" + proposal.project() + "' for auto-apply.";
                } catch (IOException | RuntimeException trustError) {
                    trustMessage = " (Could not save trust policy: " + trustError.getMessage() + ")";
                }
            }
            if (status != null) {
                status.show("Applied " + acceptedIds.size() + " proposed change(s) to "
                        + proposal.project() + "." + trustMessage);
            }
            notifyChanged();
            close();
        } catch (IOException | RuntimeException error) {
            statusLabel.setText("Failed to apply proposal: " + error.getMessage());
        }
    }

    private void undoProposal() {
        if (proposal.status() != ProposalSet.Status.AUTO_APPLIED || projectFile == null || !Files.isRegularFile(projectFile)) {
            return;
        }
        try {
            ProjectStore.Opened opened = ProjectStore.open(projectFile);
            Optional<Project> snapshot = backupStore().load(proposal.project(), proposal.id(), opened.state());
            if (snapshot.isEmpty()) {
                statusLabel.setText("Undo backup not found.");
                undoButton.setDisable(true);
                return;
            }
            Project restored = snapshot.get();
            ProjectStore.save(restored, opened.state(), projectFile);
            if (openTarget != null && session != null && session.projects().contains(openTarget)) {
                openTarget.updateProject(current -> restored);
            }
            proposalStore.save(proposal.withStatus(
                    ProposalSet.Status.UNDONE, List.of(), Instant.now().toString()));
            if (status != null) {
                status.show("Undid AI change '" + proposal.title() + "' on " + proposal.project() + ".");
            }
            notifyChanged();
            close();
        } catch (IOException | RuntimeException error) {
            statusLabel.setText("Failed to undo change: " + error.getMessage());
        }
    }

    private Path workspaceHome() {
        Path root = proposalStore == null ? null : proposalStore.rootDir();
        return root != null && root.getParent() != null ? root.getParent() : ProjectRegistry.standard().home();
    }

    private ProposalBackupStore backupStore() {
        return ProposalBackupStore.at(workspaceHome());
    }

    private void rejectProposal() {
        ProposalSet rejected = proposal.withStatus(
                ProposalSet.Status.REJECTED, List.of(), Instant.now().toString());
        proposalStore.save(rejected);
        if (status != null) {
            status.show("Rejected proposal '" + rejected.title() + "'.");
        }
        notifyChanged();
        close();
    }

    private void copyDiff() {
        ClipboardContent content = new ClipboardContent();
        content.putString(currentDiff == null ? "" : currentDiff);
        Clipboard.getSystemClipboard().setContent(content);
        if (status != null) {
            status.show("Copied proposal diff JSON.");
        }
    }

    private void notifyChanged() {
        if (onChanged != null) {
            onChanged.run();
        }
    }

    private Set<String> selectedChangeIds() {
        Set<String> checked = new LinkedHashSet<>();
        for (Map.Entry<String, CheckBox> entry : changeBoxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                checked.add(entry.getKey());
            }
        }
        return checked;
    }

    static TargetProject resolveTarget(ProjectSession session, String proposalProject) {
        if (proposalProject == null || proposalProject.isBlank()) {
            return new TargetProject(null, null);
        }
        String wanted = proposalProject.trim();
        ProjectRegistry registry = ProjectRegistry.standard();
        if (session != null) {
            for (OpenProject open : session.projects()) {
                if (matchesOpenProject(open, wanted, registry)) {
                    return new TargetProject(open, open.file());
                }
            }
        }
        try {
            Optional<ProjectRegistry.Entry> entry = registry.find(wanted);
            if (entry.isPresent() && entry.get().file() != null && !entry.get().file().isBlank()) {
                Path file = Path.of(entry.get().file()).toAbsolutePath().normalize();
                if (Files.isRegularFile(file)) {
                    return new TargetProject(null, file);
                }
            }
        } catch (RuntimeException ignored) {
        }
        return new TargetProject(null, null);
    }

    private static boolean matchesOpenProject(OpenProject open, String wanted, ProjectRegistry registry) {
        if (open == null) {
            return false;
        }
        String name = open.project() == null ? "" : open.project().name();
        if (!name.isBlank() && name.trim().equalsIgnoreCase(wanted)) {
            return true;
        }
        if (open.file() != null) {
            String fileName = open.file().getFileName().toString();
            String stem = fileName.endsWith(".apiro.json")
                    ? fileName.substring(0, fileName.length() - ".apiro.json".length())
                    : fileName.endsWith(".json")
                    ? fileName.substring(0, fileName.length() - ".json".length())
                    : fileName;
            if (stem.equalsIgnoreCase(wanted)) {
                return true;
            }
            Path normalized = open.file().toAbsolutePath().normalize();
            try {
                for (ProjectRegistry.Entry entry : registry.entries()) {
                    if (entry.file() != null && !entry.file().isBlank()) {
                        Path entryPath = Path.of(entry.file()).toAbsolutePath().normalize();
                        if (entryPath.equals(normalized) && entry.name().equalsIgnoreCase(wanted)) {
                            return true;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return false;
    }

    private static ProposalSet effectiveProposal(ProposalSet raw, TargetProject resolved) {
        if (raw.status() != ProposalSet.Status.PENDING) {
            return raw;
        }
        try {
            Project project = null;
            if (resolved.openProject() != null) {
                project = resolved.openProject().project();
            } else if (resolved.file() != null && Files.isRegularFile(resolved.file())) {
                project = ProjectStore.open(resolved.file()).project();
            }
            if (project != null && ProposalValidator.isStale(raw, project)) {
                return raw.withStatus(ProposalSet.Status.STALE);
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return raw;
    }

    private static String buildMetaText(ProposalSet set) {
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
        return meta.toString();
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

    record TargetProject(OpenProject openProject, Path file) {
    }
}
