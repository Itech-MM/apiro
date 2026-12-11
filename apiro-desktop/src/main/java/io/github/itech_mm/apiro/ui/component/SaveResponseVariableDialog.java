package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Compact modal dialog for saving a JSON response value into an Environment or Project variable.
 */
public final class SaveResponseVariableDialog extends AbstractFxDialog {
    public enum TargetScope {
        ENVIRONMENT,
        PROJECT
    }

    public record Outcome(String key, String value, TargetScope scope, boolean secret) {
    }

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private SaveResponseVariableDialog(
            Stage owner,
            String suggestedKey,
            String value,
            String jsonPath,
            String activeEnvName,
            AtomicReference<Outcome> outcome) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        HBox header = buildHeader();

        Label pathHint = new Label("Source: " + (jsonPath == null ? "$" : jsonPath));
        pathHint.getStyleClass().add("settings-page-hint");
        pathHint.setWrapText(true);

        Label keyLabel = new Label("Variable name");
        keyLabel.getStyleClass().add("settings-field-label");
        TextField keyField = new TextField(suggestedKey == null ? "" : suggestedKey);
        keyField.getStyleClass().add("mock-field");
        keyField.setPromptText("e.g. auth_token");

        Label valLabel = new Label("Value");
        valLabel.getStyleClass().add("settings-field-label");
        TextField valField = new TextField(value == null ? "" : value);
        valField.getStyleClass().add("mock-field");

        Label scopeLabel = new Label("Save to");
        scopeLabel.getStyleClass().add("settings-field-label");
        ToggleGroup scopeGroup = new ToggleGroup();
        boolean hasEnv = activeEnvName != null && !activeEnvName.isBlank();
        RadioButton envRadio = new RadioButton(hasEnv
                ? "Active environment (" + activeEnvName + ")"
                : "Active environment (none selected)");
        envRadio.setToggleGroup(scopeGroup);
        envRadio.setDisable(!hasEnv);
        RadioButton projectRadio = new RadioButton("Project variables");
        projectRadio.setToggleGroup(scopeGroup);
        if (hasEnv) {
            envRadio.setSelected(true);
        } else {
            projectRadio.setSelected(true);
        }
        HBox scopeRow = new HBox(14, envRadio, projectRadio);
        scopeRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox secretCheck = new CheckBox("Store as secret");

        Label error = new Label();
        error.getStyleClass().add("settings-error");
        error.setVisible(false);
        error.setManaged(false);

        Runnable submit = () -> {
            String key = keyField.getText() == null ? "" : keyField.getText().trim();
            if (key.isEmpty()) {
                error.setText("Enter a variable name.");
                error.setVisible(true);
                error.setManaged(true);
                return;
            }
            TargetScope scope = envRadio.isSelected() ? TargetScope.ENVIRONMENT : TargetScope.PROJECT;
            outcome.set(new Outcome(key, valField.getText() == null ? "" : valField.getText(), scope,
                    secretCheck.isSelected()));
            close();
        };
        keyField.textProperty().addListener((obs, oldV, newV) -> {
            error.setVisible(false);
            error.setManaged(false);
        });

        Button cancelButton = new Button("Cancel");
        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> close());

        Button saveButton = new Button("Save Variable");
        saveButton.getStyleClass().add("dialog-action-button");
        saveButton.setOnAction(event -> submit.run());

        HBox buttons = new HBox(8, cancelButton, saveButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(8, pathHint, keyLabel, keyField, valLabel, valField, scopeLabel, scopeRow, secretCheck,
                error);
        content.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(460);
        shell.setMaxWidth(520);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                close();
            } else if (event.getCode() == KeyCode.ENTER) {
                event.consume();
                submit.run();
            }
        });

        applyStylesheets(List.of(
                SaveResponseVariableDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                SaveResponseVariableDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                SaveResponseVariableDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
        Platform.runLater(() -> {
            keyField.requestFocus();
            keyField.selectAll();
        });
    }

    public static Optional<Outcome> show(Stage owner, String suggestedKey, String value, String jsonPath,
                                         String activeEnvName) {
        AtomicReference<Outcome> outcome = new AtomicReference<>();
        FxThread.call(() -> {
            SaveResponseVariableDialog dialog = new SaveResponseVariableDialog(
                    owner, suggestedKey, value, jsonPath, activeEnvName, outcome);
            dialog.showAndWait();
            return null;
        });
        return Optional.ofNullable(outcome.get());
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-tune");
        Label title = new Label("Save to Variable");
        title.getStyleClass().add("settings-header-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setFocusTraversable(false);
        close.setOnAction(event -> close());

        HBox header = new HBox(8, icon, title, spacer, close);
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
}
