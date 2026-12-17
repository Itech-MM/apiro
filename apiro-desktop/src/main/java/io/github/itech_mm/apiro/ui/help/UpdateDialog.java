package io.github.itech_mm.apiro.ui.help;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.update.UpdateCheckService;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.CheckResult;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseAsset;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseInfo;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.Status;
import io.github.itech_mm.apiro.ui.AppStatus;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

/**
 * Displays GitHub Release update status, version badges, release notes, and an OS-matched
 * download action matching Apiro's standard dialog chrome.
 */
public final class UpdateDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private final AppSettings appSettings;
    private final AppStatus status;

    private final Label headlineLabel = new Label("Checking for updates...");
    private final Label detailLabel = new Label();
    private final HBox versionRow = new HBox(8);
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final TextArea notesArea = new TextArea();

    private final Button primaryButton = new Button("Download Update");
    private final Button secondaryButton = new Button("Skip This Version");
    private final Button closeButton = new Button("Close");

    private ReleaseInfo currentRelease;
    private double dragOffsetX;
    private double dragOffsetY;

    private UpdateDialog(Stage owner, AppSettings appSettings, AppStatus status, CheckResult initialResult) {
        super(owner, 0);
        this.appSettings = appSettings;
        this.status = status;

        HBox header = buildHeader();

        headlineLabel.getStyleClass().add("settings-page-title");
        headlineLabel.setWrapText(true);
        detailLabel.getStyleClass().add("settings-page-hint");
        detailLabel.setWrapText(true);

        spinner.setPrefSize(22, 22);
        spinner.setMaxSize(22, 22);
        VBox statusText = new VBox(2, headlineLabel, detailLabel);
        HBox.setHgrow(statusText, Priority.ALWAYS);
        HBox statusRow = new HBox(10, spinner, statusText);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        versionRow.setAlignment(Pos.CENTER_LEFT);
        versionRow.setVisible(false);
        versionRow.setManaged(false);

        notesArea.setEditable(false);
        notesArea.setWrapText(true);
        notesArea.setPrefRowCount(10);
        notesArea.setMinHeight(120);
        notesArea.setPrefHeight(190);
        notesArea.setMaxHeight(260);
        notesArea.getStyleClass().add("log-viewer-area");
        notesArea.setVisible(false);
        notesArea.setManaged(false);
        VBox.setVgrow(notesArea, Priority.ALWAYS);

        VBox body = new VBox(12, statusRow, versionRow, notesArea);
        body.getStyleClass().add("settings-content");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setMinWidth(520);
        shell.setPrefWidth(560);
        shell.setMaxWidth(620);

        primaryButton.getStyleClass().add("dialog-action-button");
        secondaryButton.getStyleClass().add("dialog-close-button");
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> close());

        HBox buttons = new HBox(8, secondaryButton, primaryButton, closeButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(shell, buttons);
        container.setMinHeight(Region.USE_PREF_SIZE);
        container.getStyleClass().add("alert-container");

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                UpdateDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                UpdateDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                UpdateDialog.class.getResource(STYLESHEET).toExternalForm()));

        dialogStage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> resizeToContent());
        if (initialResult != null) {
            renderResult(initialResult);
        } else {
            runCheck();
        }
    }

    public static void checkAndOpen(Window owner, AppSettings appSettings, AppStatus status) {
        Stage stage = owner instanceof Stage s ? s : null;
        UpdateDialog dialog = FxThread.call(() -> new UpdateDialog(stage, appSettings, status, null));
        dialog.showAndWait();
    }

    public static void openWithResult(Window owner, AppSettings appSettings, AppStatus status, CheckResult result) {
        Stage stage = owner instanceof Stage s ? s : null;
        UpdateDialog dialog = FxThread.call(() -> new UpdateDialog(stage, appSettings, status, result));
        dialog.showAndWait();
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-globe");
        Label title = new Label("Software Update");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("Current " + AppBuildInfo.current().displayVersion());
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
        close.setOnAction(event -> close());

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

    private void runCheck() {
        spinner.setVisible(true);
        spinner.setManaged(true);
        headlineLabel.setText("Checking GitHub Releases...");
        detailLabel.setText("Contacting " + AppBuildInfo.current().repository() + " for the latest version.");
        versionRow.setVisible(false);
        versionRow.setManaged(false);
        notesArea.setVisible(false);
        notesArea.setManaged(false);
        setButtonVisible(primaryButton, false);
        setButtonVisible(secondaryButton, false);
        closeButton.setText("Cancel");

        Thread worker = new Thread(() -> {
            CheckResult result = UpdateCheckService.checkLatest();
            if (appSettings != null && result.status() != Status.ERROR) {
                appSettings.setLastUpdateCheckEpochMs(System.currentTimeMillis());
            }
            Platform.runLater(() -> renderResult(result));
        }, "apiro-update-check");
        worker.setDaemon(true);
        worker.start();
    }

    private void renderResult(CheckResult result) {
        spinner.setVisible(false);
        spinner.setManaged(false);
        currentRelease = result.release();

        if (result.status() == Status.UPDATE_AVAILABLE && currentRelease != null) {
            headlineLabel.setText("Apiro " + currentRelease.tagName() + " is available");
            Optional<ReleaseAsset> asset = currentRelease.bestAsset();
            detailLabel.setText(asset.isPresent()
                    ? "Recommended installer for your OS: " + asset.get().name()
                            + (asset.get().sizeBytes() > 0 ? " (" + formatSize(asset.get().sizeBytes()) + ")" : "")
                    : "A newer release is ready to download from GitHub Releases.");

            versionRow.getChildren().setAll(
                    chip("Installed: v" + result.currentVersion()),
                    new Label("->"),
                    chip("Latest: " + currentRelease.tagName()));
            versionRow.setVisible(true);
            versionRow.setManaged(true);

            String notes = currentRelease.releaseNotes().isBlank()
                    ? "No release notes provided for " + currentRelease.tagName() + "."
                    : currentRelease.releaseNotes();
            notesArea.setText(notes);
            notesArea.setVisible(true);
            notesArea.setManaged(true);

            primaryButton.setText("Download Update");
            primaryButton.setOnAction(event -> {
                ExternalLinks.open(currentRelease.bestDownloadUrl(), status);
                close();
            });
            setButtonVisible(primaryButton, true);

            secondaryButton.setText("Skip This Version");
            secondaryButton.setOnAction(event -> {
                if (appSettings != null) {
                    appSettings.setSkippedUpdateVersion(currentRelease.version());
                }
                if (status != null) {
                    status.show("Skipped update reminder for " + currentRelease.tagName());
                }
                close();
            });
            setButtonVisible(secondaryButton, true);
            closeButton.setText("Remind Me Later");
            Platform.runLater(this::resizeToContent);
            return;
        }

        if (result.status() == Status.UP_TO_DATE) {
            headlineLabel.setText("You're up to date");
            detailLabel.setText("Apiro " + AppBuildInfo.current().displayVersion() + " is the latest release.");
            versionRow.setVisible(false);
            versionRow.setManaged(false);
            notesArea.setVisible(false);
            notesArea.setManaged(false);

            primaryButton.setText("View Releases");
            primaryButton.setOnAction(event -> {
                ExternalLinks.open(AppBuildInfo.current().releasesUrl(), status);
                close();
            });
            setButtonVisible(primaryButton, true);
            setButtonVisible(secondaryButton, false);
            closeButton.setText("Close");
            Platform.runLater(this::resizeToContent);
            return;
        }

        headlineLabel.setText("Could not check for updates");
        detailLabel.setText(result.errorMessage());
        versionRow.setVisible(false);
        versionRow.setManaged(false);
        notesArea.setVisible(false);
        notesArea.setManaged(false);

        primaryButton.setText("Retry");
        primaryButton.setOnAction(event -> runCheck());
        setButtonVisible(primaryButton, true);

        secondaryButton.setText("Open Releases Page");
        secondaryButton.setOnAction(event -> ExternalLinks.open(AppBuildInfo.current().releasesUrl(), status));
        setButtonVisible(secondaryButton, true);
        closeButton.setText("Close");
        Platform.runLater(this::resizeToContent);
    }

    private void resizeToContent() {
        if (!dialogStage.isShowing()) {
            return;
        }
        rootPane.applyCss();
        rootPane.layout();
        dialogStage.sizeToScene();
        Window ownerWindow = dialogStage.getOwner();
        if (ownerWindow != null && ownerWindow.isShowing()) {
            double x = ownerWindow.getX() + (ownerWindow.getWidth() - dialogStage.getWidth()) / 2.0;
            double y = ownerWindow.getY() + (ownerWindow.getHeight() - dialogStage.getHeight()) / 2.0;
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            for (Screen screen : Screen.getScreensForRectangle(ownerWindow.getX(), ownerWindow.getY(), Math.max(1, ownerWindow.getWidth()), Math.max(1, ownerWindow.getHeight()))) {
                bounds = screen.getVisualBounds();
                break;
            }
            if (dialogStage.getWidth() > 0 && bounds.getWidth() >= dialogStage.getWidth()) {
                x = Math.max(bounds.getMinX(), Math.min(x, bounds.getMaxX() - dialogStage.getWidth()));
            }
            if (dialogStage.getHeight() > 0 && bounds.getHeight() >= dialogStage.getHeight()) {
                y = Math.max(bounds.getMinY(), Math.min(y, bounds.getMaxY() - dialogStage.getHeight()));
            }
            dialogStage.setX(x);
            dialogStage.setY(y);
        } else {
            dialogStage.centerOnScreen();
        }
    }

    private static Label chip(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("transfer-summary-chip");
        return label;
    }

    private static void setButtonVisible(Button button, boolean visible) {
        button.setVisible(visible);
        button.setManaged(visible);
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
