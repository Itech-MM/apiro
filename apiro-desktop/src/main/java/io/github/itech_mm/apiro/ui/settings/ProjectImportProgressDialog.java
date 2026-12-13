package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.service.project.ProjectImporter;
import io.github.itech_mm.apiro.service.project.ProjectImporter.ImportedProject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Modal progress dialog that reads and parses an imported project file on a background thread,
 * then hands the parsed {@link ImportedProject} off to open the New Project modal.
 */
public final class ProjectImportProgressDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean finished = new AtomicBoolean(false);
    private final AtomicReference<ImportedProject> resultRef = new AtomicReference<>();

    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label statusLabel = new Label("Starting import...");
    private final Label errorLabel = new Label();
    private final Button cancelButton = new Button("Cancel");
    private double dragOffsetX;
    private double dragOffsetY;

    private ProjectImportProgressDialog(Stage owner, Path file) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        HBox header = buildHeader(file);

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(10);
        progressBar.getStyleClass().add("transfer-progress-bar");

        statusLabel.getStyleClass().add("settings-page-hint");
        statusLabel.setWrapText(true);

        errorLabel.getStyleClass().add("settings-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        VBox body = new VBox(10, progressBar, statusLabel, errorLabel);
        body.getStyleClass().add("settings-content");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(480);
        shell.setMaxWidth(520);

        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> cancelAndClose());

        HBox buttons = new HBox(8, cancelButton);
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

        applyStylesheets(List.of(
                ProjectImportProgressDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                ProjectImportProgressDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                ProjectImportProgressDialog.class.getResource(STYLESHEET).toExternalForm()));
    }

    public static void run(Window owner, Path file, Consumer<ImportedProject> onImported) {
        if (file == null) {
            return;
        }
        Stage stageOwner = owner instanceof Stage stage ? stage : null;
        ProjectImportProgressDialog dialog = FxThread.call(() -> new ProjectImportProgressDialog(stageOwner, file));
        dialog.startImport(file);
        dialog.showAndWait();
        ImportedProject imported = dialog.resultRef.get();
        if (imported != null && !dialog.cancelled.get() && onImported != null) {
            Platform.runLater(() -> onImported.accept(imported));
        }
    }

    private HBox buildHeader(Path file) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-folder-open");
        Label title = new Label("Importing Project");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label(describeFile(file));
        subtitle.getStyleClass().add("settings-header-subtitle");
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

        HBox header = new HBox(8, icon, title, subtitle, spacer, close);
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

    private void startImport(Path file) {
        Thread worker = new Thread(() -> {
            try {
                ImportedProject imported = ProjectImporter.importFile(
                        file,
                        (fraction, message) -> Platform.runLater(() -> {
                            if (!cancelled.get() && !finished.get()) {
                                progressBar.setProgress(Math.max(0.0, Math.min(1.0, fraction)));
                                statusLabel.setText(message);
                            }
                        }),
                        cancelled::get);
                if (cancelled.get()) {
                    return;
                }
                resultRef.set(imported);
                finished.set(true);
                Platform.runLater(() -> {
                    progressBar.setProgress(1.0);
                    statusLabel.setText(imported.summaryLine());
                    close();
                });
            } catch (CancellationException ignored) {
                finished.set(true);
                Platform.runLater(this::close);
            } catch (IOException | RuntimeException error) {
                finished.set(true);
                String msg = error.getMessage();
                String display = (msg == null || msg.isBlank())
                        ? error.getClass().getSimpleName()
                        : msg;
                Platform.runLater(() -> showFailure(display));
            }
        }, "apiro-project-import");
        worker.setDaemon(true);
        worker.start();
    }

    private void showFailure(String message) {
        progressBar.setProgress(0);
        statusLabel.setText("Import failed.");
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
        cancelButton.setText("Close");
    }

    private static String describeFile(Path file) {
        String name = file.getFileName() == null ? file.toString() : file.getFileName().toString();
        try {
            long bytes = Files.size(file);
            return name + " (" + formatBytes(bytes) + ")";
        } catch (IOException ignored) {
            return name;
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
