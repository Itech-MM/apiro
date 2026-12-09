package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.http.CurlCodec;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class CurlImportDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private CurlImportDialog(Stage owner, AtomicReference<RequestItem> outcome) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        HBox header = buildHeader();

        Label hint = new Label("Paste a curl command (bash multiline \\ or cmd ^ supported). "
                + "Method, URL, query params, headers, auth and body are imported cleanly.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        Label nameLabel = new Label("Request name (optional)");
        nameLabel.getStyleClass().add("settings-field-label");
        TextField nameField = new TextField();
        nameField.getStyleClass().add("mock-field");
        nameField.setPromptText("Leave empty to derive from method & path");

        Label commandLabel = new Label("cURL command");
        commandLabel.getStyleClass().add("settings-field-label");
        TextArea commandArea = new TextArea();
        commandArea.getStyleClass().add("curl-command-area");
        commandArea.setPromptText("curl -X POST https://api.example.com/v1/users \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"name\":\"Ada\"}'");
        commandArea.setPrefRowCount(9);
        commandArea.setPrefColumnCount(52);
        commandArea.setWrapText(true);
        VBox.setVgrow(commandArea, Priority.ALWAYS);

        Label error = new Label();
        error.getStyleClass().add("settings-error");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        Runnable accept = () -> {
            String raw = commandArea.getText() == null ? "" : commandArea.getText().trim();
            if (raw.isEmpty()) {
                showError(error, "Paste a curl command first.");
                return;
            }
            try {
                RequestItem parsed = CurlCodec.parse(raw);
                String customName = nameField.getText() == null ? "" : nameField.getText().trim();
                outcome.set(customName.isEmpty() ? parsed : parsed.withName(customName));
                close();
            } catch (IllegalArgumentException ex) {
                showError(error, ex.getMessage());
            }
        };

        commandArea.textProperty().addListener((obs, oldV, newV) -> hideError(error));

        VBox body = new VBox(12,
                hint,
                new VBox(4, nameLabel, nameField),
                new VBox(4, commandLabel, commandArea),
                error);
        body.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(600);
        shell.setMaxWidth(640);

        Button cancelButton = new Button("Cancel");
        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> close());

        Button importButton = new Button("Import");
        importButton.getStyleClass().add("dialog-action-button");
        importButton.setOnAction(event -> accept.run());

        HBox buttons = new HBox(8, cancelButton, importButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        container.setOnMouseClicked(Event::consume);
        rootPane.setOnMouseClicked(event -> close());
        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && (event.isControlDown() || event.isMetaDown())) {
                accept.run();
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                CurlImportDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                CurlImportDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                CurlImportDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));

        Platform.runLater(commandArea::requestFocus);
    }

    public static Optional<RequestItem> open(Window owner) {
        AtomicReference<RequestItem> outcome = new AtomicReference<>();
        Stage stage = owner instanceof Stage s ? s : null;
        FxThread.call(() -> {
            CurlImportDialog dialog = new CurlImportDialog(stage, outcome);
            dialog.showAndWait();
            return null;
        });
        return Optional.ofNullable(outcome.get());
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-globe");
        Label title = new Label("Import from cURL");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("bash / cmd");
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

    private static void showError(Label label, String message) {
        label.setText(message == null || message.isBlank() ? "Invalid cURL command." : message);
        label.setVisible(true);
        label.setManaged(true);
    }

    private static void hideError(Label label) {
        if (label.isVisible()) {
            label.setText("");
            label.setVisible(false);
            label.setManaged(false);
        }
    }
}
