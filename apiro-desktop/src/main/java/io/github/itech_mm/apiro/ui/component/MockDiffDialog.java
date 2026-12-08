package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.ui.EditorStyle;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class MockDiffDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private MockDiffDialog(Stage owner, MockRule rule, AtomicBoolean regenerate) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        MockRule.ManifestSnapshot latest = rule.latestManifest();
        HBox header = buildHeader(rule.name());

        Label hint = new Label(
                "Compare your edited rule against the latest manifest output. Regenerating replaces the edited match and responses with the latest generated case.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        VBox currentPane = buildSide("Current (edited)", rule.name(),
                rule.match().method() + " " + rule.match().path(), rule.responses());
        VBox latestPane = buildSide("Latest manifest", latest == null ? "" : latest.name(),
                latest == null ? "" : latest.match().method() + " " + latest.match().path(),
                latest == null ? List.of() : latest.responses());
        HBox.setHgrow(currentPane, Priority.ALWAYS);
        HBox.setHgrow(latestPane, Priority.ALWAYS);
        HBox split = new HBox(12, currentPane, latestPane);

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> close());

        Button regenerateButton = new Button("Regenerate");
        regenerateButton.getStyleClass().add("dialog-action-button");
        regenerateButton.setDisable(latest == null);
        regenerateButton.setOnAction(event -> {
            regenerate.set(true);
            close();
        });

        HBox buttons = new HBox(8, closeButton, regenerateButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(10, hint, split);
        content.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(780);
        shell.setMaxWidth(840);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                MockDiffDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                MockDiffDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                MockDiffDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
    }

    public static void show(Stage owner, MockRule rule, Runnable onRegenerate) {
        if (rule == null || rule.latestManifest() == null) {
            return;
        }
        AtomicBoolean regenerate = new AtomicBoolean(false);
        FxThread.call(() -> {
            MockDiffDialog dialog = new MockDiffDialog(owner, rule, regenerate);
            dialog.showAndWait();
            return null;
        });
        if (regenerate.get() && onRegenerate != null) {
            onRegenerate.run();
        }
    }

    private HBox buildHeader(String ruleName) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-mock");
        Label title = new Label("Manifest Rule Diff");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label(ruleName == null || ruleName.isBlank() ? "Out-of-date rule" : ruleName);
        subtitle.getStyleClass().add("settings-header-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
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

    private static VBox buildSide(String title, String ruleName, String route, List<MockResponse> responses) {
        Label heading = new Label(title);
        heading.getStyleClass().add("section-title");

        MockResponse first = responses == null || responses.isEmpty() ? null : responses.get(0);
        String statusText = first == null ? "No responses"
                : "Status: " + first.status() + (responses.size() > 1 ? " (+" + (responses.size() - 1) + " more)" : "");
        Label meta = new Label((ruleName == null ? "" : ruleName) + "\n" + route + "  •  " + statusText);
        meta.getStyleClass().add("settings-page-hint");
        meta.setWrapText(true);

        CodeEditor body = new CodeEditor();
        EditorStyle.applyInset(body);
        body.getStyleClass().add("override-editor");
        body.setLanguage("json");
        body.setEditable(false);
        body.setPrefHeight(240);
        body.setMinHeight(200);
        body.setText(formatSummary(first));

        VBox box = new VBox(8, heading, meta, body);
        box.getStyleClass().add("mock-section");
        box.setMinWidth(0);
        return box;
    }

    private static String formatSummary(MockResponse response) {
        if (response == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (KeyValue header : response.headers()) {
            if (header.enabled() && !header.key().isBlank()) {
                out.append("// ").append(header.key()).append(": ").append(header.value()).append('\n');
            }
        }
        out.append(response.body() == null ? "" : response.body());
        return out.toString();
    }
}
