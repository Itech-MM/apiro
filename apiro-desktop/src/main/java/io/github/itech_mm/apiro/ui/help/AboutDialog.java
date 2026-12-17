package io.github.itech_mm.apiro.ui.help;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import io.github.itech_mm.apiro.ui.AppStatus;
import java.io.InputStream;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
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

/**
 * Displays Apiro branding, version, build info, environment summary, and quick links.
 */
public final class AboutDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private AboutDialog(Stage owner, AppStatus status, Runnable onCheckUpdates) {
        super(owner, 0);

        AppBuildInfo info = AppBuildInfo.current();
        HBox header = buildHeader(info);

        HBox hero = new HBox(14);
        hero.setAlignment(Pos.CENTER_LEFT);
        InputStream logoStream = AboutDialog.class.getResourceAsStream("/static/logo/logo-80.png");
        if (logoStream != null) {
            ImageView logo = new ImageView(new Image(logoStream));
            logo.setFitWidth(56);
            logo.setFitHeight(56);
            logo.setPreserveRatio(true);
            hero.getChildren().add(logo);
        }

        Label appTitle = new Label("Apiro Desktop " + info.displayVersion());
        appTitle.getStyleClass().add("settings-page-title");
        Label tagline = new Label("Local-first API workspace for requests, scenarios, and mocks.");
        tagline.getStyleClass().add("settings-page-hint");
        tagline.setWrapText(true);
        Label vendor = new Label("Published by Flexitech MM");
        vendor.getStyleClass().add("settings-field-label");
        Label poweredLabel = new Label("Powered by");
        poweredLabel.getStyleClass().add("settings-field-label");
        Hyperlink frameworkLink = link("F3 framework", "https://github.com/itech-framework/core", status);
        frameworkLink.setPadding(Insets.EMPTY);
        frameworkLink.setFocusTraversable(false);
        HBox poweredBy = new HBox(4, poweredLabel, frameworkLink);
        poweredBy.setAlignment(Pos.CENTER_LEFT);
        hero.getChildren().add(new VBox(3, appTitle, tagline, vendor, poweredBy));

        TextArea summaryArea = new TextArea(info.systemSummary());
        summaryArea.setEditable(false);
        summaryArea.setFocusTraversable(false);
        summaryArea.setPrefRowCount(6);
        summaryArea.getStyleClass().add("log-viewer-area");

        Hyperlink docsLink = link("Documentation", info.docsUrl(), status);
        Hyperlink releasesLink = link("Releases", info.releasesUrl(), status);
        Hyperlink issuesLink = link("Report Issue", info.issuesUrl(), status);
        HBox linksRow = new HBox(14, docsLink, releasesLink, issuesLink);
        linksRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(12, hero, summaryArea, linksRow);
        body.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(520);
        shell.setMaxWidth(560);

        Button copyBtn = new Button("Copy System Info");
        copyBtn.getStyleClass().add("dialog-close-button");
        copyBtn.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(info.systemSummary());
            Clipboard.getSystemClipboard().setContent(content);
            if (status != null) {
                status.show("Copied system info to clipboard");
            }
        });

        Button updatesBtn = new Button("Check for Updates...");
        updatesBtn.getStyleClass().add("dialog-action-button");
        updatesBtn.setOnAction(event -> {
            close();
            if (onCheckUpdates != null) {
                onCheckUpdates.run();
            }
        });

        Button closeBtn = new Button("Close");
        closeBtn.getStyleClass().add("dialog-close-button");
        closeBtn.setOnAction(event -> close());

        HBox buttons = new HBox(8, copyBtn, updatesBtn, closeBtn);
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

        applyStylesheets(List.of(
                AboutDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                AboutDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                AboutDialog.class.getResource(STYLESHEET).toExternalForm()));
        dialogStage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> Platform.runLater(rootPane::requestFocus));
    }

    public static void open(Window owner, AppStatus status, Runnable onCheckUpdates) {
        Stage stage = owner instanceof Stage s ? s : null;
        AboutDialog dialog = FxThread.call(() -> new AboutDialog(stage, status, onCheckUpdates));
        dialog.showAndWait();
    }

    private HBox buildHeader(AppBuildInfo info) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-settings");
        Label title = new Label("About Apiro");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label(info.displayVersion());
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

    private static Hyperlink link(String label, String url, AppStatus status) {
        Hyperlink link = new Hyperlink(label);
        link.setOnAction(event -> ExternalLinks.open(url, status));
        return link;
    }
}
