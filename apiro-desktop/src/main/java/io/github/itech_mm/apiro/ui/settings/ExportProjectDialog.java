package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.project.ProjectExportOptions;
import io.github.itech_mm.apiro.service.project.ProjectExporter;
import io.github.itech_mm.apiro.service.project.ProjectExporter.ExportSummary;
import io.github.itech_mm.apiro.service.project.ProjectTransferFormat;
import io.github.itech_mm.apiro.session.OpenProject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Modal dialog for exporting an open Apiro project to native {@code .apiro.json},
 * Postman Collection v2.1, or OpenAPI 3.0 JSON with filtering, secret safety controls,
 * and background progress reporting.
 */
public final class ExportProjectDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private final Window owner;
    private final Path defaultDirectory;
    private final BiConsumer<Project, Path> onExported;

    private final Label headerSubtitle = new Label();
    private final ComboBox<OpenProject> projectCombo = new ComboBox<>();
    private final ComboBox<ProjectTransferFormat> formatCombo = new ComboBox<>();
    private final Label formatHint = new Label();
    private final CheckBox includeScenarios = new CheckBox("Scenarios");
    private final CheckBox includeMocks = new CheckBox("Mocks & mock profile");
    private final CheckBox includeEnvironments = new CheckBox("Environments");
    private final VBox envChecklistBox = new VBox(4);
    private final ScrollPane envScroll = new ScrollPane(envChecklistBox);
    private final Map<String, CheckBox> envCheckboxes = new LinkedHashMap<>();
    private final CheckBox includeSecrets = new CheckBox("Include secret variable & auth values (plaintext)");
    private final Label secretNote = new Label();
    private final TextField destinationField = new TextField();
    private final Button browseButton = new Button("Browse...");
    private final Label summaryLabel = new Label();
    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label progressLabel = new Label();
    private final Label errorLabel = new Label();
    private final Button exportButton = new Button("Export");
    private final Button closeButton = new Button("Cancel");

    private final AtomicBoolean exporting = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private boolean customPathPicked;
    private double dragOffsetX;
    private double dragOffsetY;

    private ExportProjectDialog(Stage owner, List<OpenProject> projects, OpenProject initialProject,
                                Path defaultDirectory, BiConsumer<Project, Path> onExported) {
        super(owner, 0);
        this.owner = owner;
        this.defaultDirectory = defaultDirectory;
        this.onExported = onExported;
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        projectCombo.getItems().setAll(projects);
        projectCombo.setMaxWidth(Double.MAX_VALUE);
        projectCombo.setCellFactory(list -> projectCell());
        projectCombo.setButtonCell(projectCell());
        OpenProject initial = initialProject != null && projects.contains(initialProject)
                ? initialProject
                : (projects.isEmpty() ? null : projects.get(0));
        projectCombo.getSelectionModel().select(initial);

        headerSubtitle.setText(initial == null ? "" : initial.project().name());
        HBox header = buildHeader();

        Label hint = new Label("Choose format, included sections, and secret handling before writing the file.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        formatCombo.getItems().setAll(ProjectTransferFormat.values());
        formatCombo.setMaxWidth(Double.MAX_VALUE);
        formatCombo.getSelectionModel().select(ProjectTransferFormat.APIRO_JSON);
        formatHint.getStyleClass().add("settings-page-hint");
        formatHint.setWrapText(true);

        includeScenarios.setSelected(true);
        includeMocks.setSelected(true);
        includeEnvironments.setSelected(true);
        includeSecrets.setSelected(false);

        envChecklistBox.setPadding(new Insets(4, 6, 4, 6));
        envScroll.setFitToWidth(true);
        envScroll.setMaxHeight(96);
        envScroll.getStyleClass().addAll("settings-scroll", "export-env-list");

        secretNote.setWrapText(true);
        secretNote.getStyleClass().add("settings-page-hint");

        destinationField.setPromptText("Choose destination file...");
        HBox.setHgrow(destinationField, Priority.ALWAYS);
        browseButton.getStyleClass().add("settings-browse-button");
        browseButton.setOnAction(event -> chooseDestination());
        HBox destRow = new HBox(8, destinationField, browseButton);
        destRow.setAlignment(Pos.CENTER_LEFT);

        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(10);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(118);
        c0.setPrefWidth(118);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().addAll(c0, c1);

        addRow(form, 0, "Project", projectCombo);
        addRow(form, 1, "Format", new VBox(4, formatCombo, formatHint));
        VBox includeBox = new VBox(6, includeScenarios, includeMocks, includeEnvironments, envScroll);
        addRow(form, 2, "Include", includeBox);
        VBox securityBox = new VBox(4, includeSecrets, secretNote);
        addRow(form, 3, "Secrets", securityBox);
        addRow(form, 4, "Export to", destRow);

        summaryLabel.getStyleClass().add("transfer-summary-chip");
        summaryLabel.setWrapText(true);
        summaryLabel.setMaxWidth(Double.MAX_VALUE);

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(8);
        progressBar.getStyleClass().add("transfer-progress-bar");
        progressBar.setVisible(false);
        progressBar.setManaged(false);
        progressLabel.getStyleClass().add("settings-page-hint");
        progressLabel.setVisible(false);
        progressLabel.setManaged(false);

        errorLabel.getStyleClass().add("settings-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        VBox body = new VBox(12, hint, form, summaryLabel, progressBar, progressLabel, errorLabel);
        body.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(600);
        shell.setMaxWidth(640);

        exportButton.getStyleClass().add("dialog-action-button");
        exportButton.setOnAction(event -> startExport());
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> cancelAndClose());

        HBox buttons = new HBox(8, exportButton, closeButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                cancelAndClose();
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        projectCombo.valueProperty().addListener((obs, oldVal, next) -> {
            headerSubtitle.setText(next == null ? "" : next.project().name());
            rebuildEnvironmentCheckboxes();
            if (!customPathPicked) {
                refreshSuggestedDestination();
            }
            refreshSummaryAndState();
        });
        formatCombo.valueProperty().addListener((obs, oldVal, next) -> {
            if (!customPathPicked) {
                refreshSuggestedDestination();
            } else {
                rewriteExtension(next);
            }
            refreshSummaryAndState();
        });
        includeScenarios.selectedProperty().addListener((obs, oldVal, next) -> refreshSummaryAndState());
        includeMocks.selectedProperty().addListener((obs, oldVal, next) -> refreshSummaryAndState());
        includeEnvironments.selectedProperty().addListener((obs, oldVal, next) -> refreshSummaryAndState());
        includeSecrets.selectedProperty().addListener((obs, oldVal, next) -> refreshSummaryAndState());
        destinationField.textProperty().addListener((obs, oldVal, next) -> validateOnly());

        rebuildEnvironmentCheckboxes();
        refreshSuggestedDestination();
        refreshSummaryAndState();

        applyStylesheets(List.of(
                ExportProjectDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                ExportProjectDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                ExportProjectDialog.class.getResource(STYLESHEET).toExternalForm()));
    }

    public static void open(Window owner, List<OpenProject> projects, OpenProject initialProject,
                            Path defaultDirectory, BiConsumer<Project, Path> onExported) {
        if (projects == null || projects.isEmpty()) {
            return;
        }
        Stage stageOwner = owner instanceof Stage stage ? stage : null;
        ExportProjectDialog dialog = FxThread.call(
                () -> new ExportProjectDialog(stageOwner, projects, initialProject, defaultDirectory, onExported));
        dialog.showAndWait();
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-save");
        Label title = new Label("Export Project");
        title.getStyleClass().add("settings-header-title");
        headerSubtitle.getStyleClass().add("settings-header-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setTooltip(new Tooltip("Close (Esc)"));
        close.setFocusTraversable(false);
        close.setOnAction(event -> cancelAndClose());

        HBox header = new HBox(8, icon, title, headerSubtitle, spacer, close);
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

    private void cancelAndClose() {
        cancelled.set(true);
        close();
    }

    private void rebuildEnvironmentCheckboxes() {
        envCheckboxes.clear();
        envChecklistBox.getChildren().clear();
        OpenProject selected = projectCombo.getValue();
        if (selected == null) {
            return;
        }
        for (Environment env : selected.project().environments()) {
            String label = env.mock() ? env.name() + " (Mock)" : env.name();
            CheckBox cb = new CheckBox(label);
            cb.setSelected(true);
            cb.selectedProperty().addListener((obs, oldVal, next) -> refreshSummaryAndState());
            envCheckboxes.put(env.id(), cb);
            envChecklistBox.getChildren().add(cb);
        }
    }

    private void refreshSuggestedDestination() {
        OpenProject selected = projectCombo.getValue();
        ProjectTransferFormat format = selectedFormat();
        if (selected == null) {
            destinationField.setText("");
            return;
        }
        Path baseDir = defaultDirectory;
        if (baseDir == null || !Files.isDirectory(baseDir)) {
            Path parent = selected.file() == null ? null : selected.file().getParent();
            baseDir = parent != null && Files.isDirectory(parent)
                    ? parent
                    : Path.of(System.getProperty("user.home"));
        }
        String fileName = ProjectExporter.suggestedFileName(selected.project(), format);
        destinationField.setText(baseDir.resolve(fileName).toString());
    }

    private void rewriteExtension(ProjectTransferFormat next) {
        if (next == null) {
            return;
        }
        String text = destinationField.getText();
        if (text == null || text.isBlank()) {
            refreshSuggestedDestination();
            return;
        }
        String updated = text.trim();
        for (ProjectTransferFormat fmt : ProjectTransferFormat.values()) {
            if (updated.toLowerCase().endsWith(fmt.extension())) {
                updated = updated.substring(0, updated.length() - fmt.extension().length()) + next.extension();
                destinationField.setText(updated);
                return;
            }
        }
    }

    private void refreshSummaryAndState() {
        ProjectTransferFormat format = selectedFormat();
        formatHint.setText(format.description());

        boolean nativeFormat = format == ProjectTransferFormat.APIRO_JSON;
        boolean supportsSecrets = format != ProjectTransferFormat.OPENAPI_30;
        includeScenarios.setDisable(!nativeFormat || exporting.get());
        includeMocks.setDisable(!nativeFormat || exporting.get());
        includeEnvironments.setDisable(!nativeFormat || exporting.get());

        boolean showEnvPicker = nativeFormat && includeEnvironments.isSelected() && !envCheckboxes.isEmpty();
        envScroll.setVisible(showEnvPicker);
        envScroll.setManaged(showEnvPicker);
        envScroll.setDisable(exporting.get());

        includeSecrets.setDisable(!supportsSecrets || exporting.get());
        if (!supportsSecrets) {
            includeSecrets.setSelected(false);
        }

        OpenProject selected = projectCombo.getValue();
        if (selected == null) {
            summaryLabel.setText("No open project selected.");
            exportButton.setDisable(true);
            return;
        }

        ProjectExportOptions options = buildOptions();
        ExportSummary summary = ProjectExporter.summarize(selected.project(), options);
        summaryLabel.setText("Will export: " + summary.describe(options));

        secretNote.getStyleClass().removeAll("settings-error", "settings-page-hint");
        if (!supportsSecrets) {
            secretNote.getStyleClass().add("settings-page-hint");
            secretNote.setText("OpenAPI 3.0 exports API structure only; secrets are never included.");
        } else if (includeSecrets.isSelected()) {
            secretNote.getStyleClass().add("settings-error");
            secretNote.setText(summary.secretCount() > 0
                    ? "Warning: " + summary.secretCount() + " secret value(s) will be written in plaintext."
                    : "Warning: any secret variables or hardcoded auth tokens will be written in plaintext.");
        } else {
            secretNote.getStyleClass().add("settings-page-hint");
            secretNote.setText(summary.secretCount() > 0
                    ? summary.secretCount() + " secret environment value(s) will be stripped (safe to share)."
                    : "Secret values are stripped by default (safe to commit or share).");
        }
        validateOnly();
    }

    private void validateOnly() {
        if (exporting.get()) {
            exportButton.setDisable(true);
            return;
        }
        String problem = destinationProblem();
        showError(problem);
        exportButton.setDisable(!problem.isEmpty() || projectCombo.getValue() == null);
    }

    private String destinationProblem() {
        String text = destinationField.getText() == null ? "" : destinationField.getText().trim();
        if (text.isEmpty()) {
            return "Choose a destination file path.";
        }
        try {
            Path path = Path.of(text);
            if (Files.isDirectory(path)) {
                return "Destination must be a file path, not a folder.";
            }
            if (path.getParent() == null) {
                return "Choose a valid folder for the exported file.";
            }
        } catch (InvalidPathException error) {
            return "Destination path is not valid.";
        }
        return "";
    }

    private void chooseDestination() {
        OpenProject selected = projectCombo.getValue();
        ProjectTransferFormat format = selectedFormat();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export project as " + format.displayName());
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter(format.displayName(), "*" + format.extension()),
                new FileChooser.ExtensionFilter("JSON files (*.json)", "*.json"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        try {
            Path current = Path.of(destinationField.getText().trim());
            if (current.getParent() != null && Files.isDirectory(current.getParent())) {
                chooser.setInitialDirectory(current.getParent().toFile());
            }
            if (current.getFileName() != null) {
                chooser.setInitialFileName(current.getFileName().toString());
            }
        } catch (InvalidPathException ignored) {
            if (selected != null) {
                chooser.setInitialFileName(ProjectExporter.suggestedFileName(selected.project(), format));
            }
        }
        File picked = chooser.showSaveDialog(owner);
        if (picked != null) {
            customPathPicked = true;
            destinationField.setText(picked.toPath().toAbsolutePath().normalize().toString());
        }
    }

    private void startExport() {
        OpenProject openProject = projectCombo.getValue();
        if (openProject == null || exporting.get()) {
            return;
        }
        String problem = destinationProblem();
        if (!problem.isEmpty()) {
            showError(problem);
            return;
        }
        Path destination = Path.of(destinationField.getText().trim());
        Project snapshot = openProject.project();
        ProjectExportOptions options = buildOptions();

        exporting.set(true);
        cancelled.set(false);
        setControlsDisabled(true);
        showError("");
        progressBar.setProgress(0.05);
        progressBar.setVisible(true);
        progressBar.setManaged(true);
        progressLabel.setText("Starting export...");
        progressLabel.setVisible(true);
        progressLabel.setManaged(true);

        Thread worker = new Thread(() -> {
            try {
                ProjectExporter.exportToFile(
                        snapshot,
                        options,
                        destination,
                        (fraction, message) -> Platform.runLater(() -> {
                            if (!cancelled.get()) {
                                progressBar.setProgress(Math.max(0.0, Math.min(1.0, fraction)));
                                progressLabel.setText(message);
                            }
                        }),
                        cancelled::get);
                if (cancelled.get()) {
                    return;
                }
                Platform.runLater(() -> {
                    exporting.set(false);
                    close();
                    if (onExported != null) {
                        onExported.accept(snapshot, destination);
                    }
                });
            } catch (CancellationException ignored) {
                Platform.runLater(() -> {
                    exporting.set(false);
                    close();
                });
            } catch (IOException | RuntimeException error) {
                String msg = error.getMessage();
                String display = (msg == null || msg.isBlank()) ? error.getClass().getSimpleName() : msg;
                Platform.runLater(() -> {
                    exporting.set(false);
                    setControlsDisabled(false);
                    progressBar.setVisible(false);
                    progressBar.setManaged(false);
                    progressLabel.setVisible(false);
                    progressLabel.setManaged(false);
                    showError("Could not export project: " + display);
                });
            }
        }, "apiro-project-export");
        worker.setDaemon(true);
        worker.start();
    }

    private void setControlsDisabled(boolean disabled) {
        projectCombo.setDisable(disabled);
        formatCombo.setDisable(disabled);
        destinationField.setDisable(disabled);
        browseButton.setDisable(disabled);
        exportButton.setDisable(disabled);
        if (!disabled) {
            refreshSummaryAndState();
        }
    }

    private ProjectExportOptions buildOptions() {
        ProjectTransferFormat format = selectedFormat();
        boolean nativeFormat = format == ProjectTransferFormat.APIRO_JSON;
        boolean wantEnvs = nativeFormat && includeEnvironments.isSelected();
        Set<String> selectedEnvIds = new LinkedHashSet<>();
        if (wantEnvs && !envCheckboxes.isEmpty()) {
            for (Map.Entry<String, CheckBox> entry : envCheckboxes.entrySet()) {
                if (entry.getValue().isSelected()) {
                    selectedEnvIds.add(entry.getKey());
                }
            }
            if (selectedEnvIds.isEmpty()) {
                wantEnvs = false;
            }
        }
        return new ProjectExportOptions(
                format,
                nativeFormat && includeScenarios.isSelected(),
                nativeFormat && includeMocks.isSelected(),
                wantEnvs,
                selectedEnvIds,
                format != ProjectTransferFormat.OPENAPI_30 && includeSecrets.isSelected());
    }

    private ProjectTransferFormat selectedFormat() {
        ProjectTransferFormat fmt = formatCombo.getValue();
        return fmt == null ? ProjectTransferFormat.APIRO_JSON : fmt;
    }

    private void showError(String message) {
        boolean show = message != null && !message.isBlank();
        errorLabel.setText(show ? message : "");
        errorLabel.setVisible(show);
        errorLabel.setManaged(show);
    }

    private static void addRow(GridPane form, int row, String labelText, Node control) {
        Label label = new Label(labelText);
        label.getStyleClass().add("settings-field-label");
        GridPane.setHgrow(control, Priority.ALWAYS);
        form.add(label, 0, row);
        form.add(control, 1, row);
    }

    private static ListCell<OpenProject> projectCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(OpenProject item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.project().name());
            }
        };
    }
}
