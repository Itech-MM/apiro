package io.github.itech_mm.apiro.ui.help;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.service.logging.DiagnosticsExporter;
import io.github.itech_mm.apiro.service.logging.DiagnosticsExporter.ExportResult;
import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.ui.AppStatus;
import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Live rolling log viewer with severity filtering, search, runtime log-level switch,
 * folder opening, and sanitized diagnostics zip export.
 */
public final class LogViewerDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";
    private static final int TAIL_LINES = 1500;

    private final Window owner;
    private final AppSettings appSettings;
    private final AppStatus status;
    private final Supplier<Map<String, String>> diagnosticsMetadata;

    private final Label headerSubtitle = new Label();
    private final ComboBox<Path> fileCombo = new ComboBox<>();
    private final ComboBox<String> severityFilter = new ComboBox<>();
    private final TextField searchField = new TextField();
    private final ComboBox<String> levelCombo = new ComboBox<>();
    private final CheckBox autoRefresh = new CheckBox("Live tail");
    private final TextArea logArea = new TextArea();
    private final Label countLabel = new Label();
    private final Timeline tailTimer;

    private List<String> loadedLines = List.of();
    private double dragOffsetX;
    private double dragOffsetY;

    private LogViewerDialog(Stage owner, AppSettings appSettings, AppStatus status,
                            Supplier<Map<String, String>> diagnosticsMetadata) {
        super(owner, 0);
        this.owner = owner;
        this.appSettings = appSettings;
        this.status = status;
        this.diagnosticsMetadata = diagnosticsMetadata;
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        headerSubtitle.setText(LoggingBootstrap.logsDirectory().toString());
        HBox header = buildHeader();

        fileCombo.setCellFactory(list -> fileCell());
        fileCombo.setButtonCell(fileCell());
        fileCombo.setPrefWidth(220);

        severityFilter.getItems().setAll("ALL", "INFO", "WARN", "ERROR", "DEBUG");
        severityFilter.getSelectionModel().select("ALL");
        severityFilter.setPrefWidth(92);

        searchField.setPromptText("Filter log lines...");
        searchField.setMinWidth(140);
        HBox.setHgrow(searchField, Priority.ALWAYS);

        Label levelLabel = new Label("Level:");
        levelLabel.getStyleClass().add("settings-field-label");
        levelLabel.setMinWidth(Region.USE_PREF_SIZE);
        levelCombo.getItems().setAll(LoggingBootstrap.supportedLevels());
        levelCombo.getSelectionModel().select(appSettings != null ? appSettings.logLevel() : LoggingBootstrap.currentLevel());
        levelCombo.setPrefWidth(88);
        levelCombo.setMinWidth(Region.USE_PREF_SIZE);
        levelCombo.valueProperty().addListener((obs, oldVal, next) -> {
            if (next != null) {
                if (appSettings != null) {
                    appSettings.setLogLevel(next);
                } else {
                    LoggingBootstrap.applyLevel(next);
                }
            }
        });

        autoRefresh.setSelected(true);
        autoRefresh.setMinWidth(Region.USE_PREF_SIZE);

        Button refreshButton = iconAction("icon-refresh", "Refresh logs", () -> reloadFileListAndContents(false));
        Button copyButton = iconAction("icon-copy", "Copy visible logs", this::copyVisible);

        HBox toolbar = new HBox(8, fileCombo, severityFilter, searchField, levelLabel, levelCombo,
                autoRefresh, refreshButton, copyButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        logArea.setEditable(false);
        logArea.setWrapText(false);
        logArea.getStyleClass().add("log-viewer-area");
        logArea.setPrefRowCount(22);
        VBox.setVgrow(logArea, Priority.ALWAYS);

        countLabel.getStyleClass().add("settings-page-hint");

        VBox body = new VBox(10, toolbar, logArea, countLabel);
        body.getStyleClass().add("settings-content");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefSize(860, 540);
        shell.setMaxSize(960, 620);

        Button openFolderBtn = new Button("Open Logs Folder");
        openFolderBtn.getStyleClass().add("dialog-close-button");
        openFolderBtn.setMinWidth(Region.USE_PREF_SIZE);
        openFolderBtn.setOnAction(event -> openLogsFolder());

        Button exportDiagBtn = new Button("Export Diagnostics...");
        exportDiagBtn.getStyleClass().add("dialog-action-button");
        exportDiagBtn.setMinWidth(Region.USE_PREF_SIZE);
        exportDiagBtn.setOnAction(event -> exportDiagnostics(owner, diagnosticsMetadata, status));

        Button closeBtn = new Button("Close");
        closeBtn.getStyleClass().add("dialog-close-button");
        closeBtn.setMinWidth(Region.USE_PREF_SIZE);
        closeBtn.setOnAction(event -> close());

        HBox buttons = new HBox(8, openFolderBtn, exportDiagBtn, closeBtn);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        fileCombo.valueProperty().addListener((obs, oldVal, next) -> loadSelectedFile(true));
        severityFilter.valueProperty().addListener((obs, oldVal, next) -> applyFilter(false));
        searchField.textProperty().addListener((obs, oldVal, next) -> applyFilter(false));

        tailTimer = new Timeline(new KeyFrame(Duration.seconds(2), event -> {
            if (autoRefresh.isSelected() && isViewingActiveLog()) {
                loadSelectedFile(false);
            }
        }));
        tailTimer.setCycleCount(Timeline.INDEFINITE);

        applyStylesheets(List.of(
                LogViewerDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                LogViewerDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                LogViewerDialog.class.getResource(STYLESHEET).toExternalForm()));

        reloadFileListAndContents(true);
    }

    public static void open(Window owner, AppSettings appSettings, AppStatus status,
                            Supplier<Map<String, String>> diagnosticsMetadata) {
        Stage stage = owner instanceof Stage s ? s : null;
        LogViewerDialog dialog = FxThread.call(
                () -> new LogViewerDialog(stage, appSettings, status, diagnosticsMetadata));
        dialog.showAndWait();
    }

    public static void openLogsFolder() {
        Path dir = LoggingBootstrap.logsDirectory();
        try {
            Files.createDirectories(dir);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
            }
        } catch (IOException | UnsupportedOperationException ignored) {
        }
    }

    public static void exportDiagnostics(Window owner, Supplier<Map<String, String>> metadataSupplier, AppStatus status) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Apiro Diagnostics");
        chooser.setInitialFileName(DiagnosticsExporter.suggestedFileName());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP archive (*.zip)", "*.zip"));
        File chosen = chooser.showSaveDialog(owner);
        if (chosen == null) {
            return;
        }
        Path target = chosen.toPath();
        Map<String, String> metadata = metadataSupplier == null ? Map.of() : metadataSupplier.get();
        if (status != null) {
            status.show("Exporting diagnostics...");
        }
        Thread worker = new Thread(() -> {
            try {
                ExportResult result = DiagnosticsExporter.export(target, LoggingBootstrap.logsDirectory(), metadata);
                Platform.runLater(() -> {
                    if (status != null) {
                        status.show("Saved diagnostics (" + result.logFileCount() + " log file(s)) to "
                                + target.getFileName());
                    }
                });
            } catch (IOException error) {
                Platform.runLater(() -> {
                    if (status != null) {
                        status.show("Could not export diagnostics: " + error.getMessage());
                    }
                });
            }
        }, "apiro-diagnostics-export");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    protected void beforeShow() {
        tailTimer.play();
    }

    @Override
    protected void afterClosed() {
        tailTimer.stop();
    }

    private static Button iconAction(String iconClass, String tooltip, Runnable action) {
        Button button = new Button();
        button.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-sm", iconClass);
        button.setGraphic(icon);
        button.setTooltip(new Tooltip(tooltip));
        button.setFocusTraversable(false);
        button.setOnAction(event -> action.run());
        return button;
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-history");
        Label title = new Label("Application Logs");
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
        close.setOnAction(event -> close());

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

    private void reloadFileListAndContents(boolean scrollToBottom) {
        Path current = fileCombo.getValue();
        List<Path> files = LoggingBootstrap.listLogFiles();
        fileCombo.getItems().setAll(files);
        if (current != null && files.contains(current)) {
            fileCombo.getSelectionModel().select(current);
        } else if (!files.isEmpty()) {
            fileCombo.getSelectionModel().select(0);
        } else {
            loadedLines = List.of();
            logArea.setText("No log files created yet in " + LoggingBootstrap.logsDirectory());
            countLabel.setText("0 lines");
            return;
        }
        loadSelectedFile(scrollToBottom);
    }

    private void loadSelectedFile(boolean scrollToBottom) {
        Path selected = fileCombo.getValue();
        if (selected == null) {
            return;
        }
        Thread worker = new Thread(() -> {
            try {
                List<String> lines = LoggingBootstrap.readTailLines(selected, TAIL_LINES);
                Platform.runLater(() -> {
                    loadedLines = lines;
                    applyFilter(scrollToBottom || autoRefresh.isSelected());
                });
            } catch (IOException error) {
                Platform.runLater(() -> {
                    loadedLines = List.of();
                    logArea.setText("Could not read log file: " + error.getMessage());
                    countLabel.setText("Read error");
                });
            }
        }, "apiro-log-reader");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyFilter(boolean scrollToBottom) {
        String level = severityFilter.getValue();
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<String> filtered = loadedLines.stream()
                .filter(line -> matchesSeverity(line, level))
                .filter(line -> query.isEmpty() || line.toLowerCase(Locale.ROOT).contains(query))
                .collect(Collectors.toList());
        String joined = String.join("\n", filtered);
        if (!joined.equals(logArea.getText())) {
            logArea.setText(joined);
            if (scrollToBottom) {
                logArea.positionCaret(joined.length());
                logArea.setScrollTop(Double.MAX_VALUE);
            }
        }
        countLabel.setText(filtered.size() + " of " + loadedLines.size()
                + " recent line(s) shown (sensitive headers & secrets redacted)");
    }

    private static boolean matchesSeverity(String line, String level) {
        if (level == null || "ALL".equals(level)) {
            return true;
        }
        return line.contains("[" + level) || line.contains(" " + level + " ");
    }

    private boolean isViewingActiveLog() {
        Path selected = fileCombo.getValue();
        return selected != null
                && LoggingBootstrap.ACTIVE_LOG_NAME.equalsIgnoreCase(selected.getFileName().toString());
    }

    private void copyVisible() {
        String text = logArea.getText();
        if (text == null || text.isEmpty()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        if (status != null) {
            status.show("Copied visible logs to clipboard");
        }
    }

    private static ListCell<Path> fileCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Path item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    String name = item.getFileName().toString();
                    setText(LoggingBootstrap.ACTIVE_LOG_NAME.equalsIgnoreCase(name)
                            ? name + " (current)"
                            : name);
                }
            }
        };
    }
}
