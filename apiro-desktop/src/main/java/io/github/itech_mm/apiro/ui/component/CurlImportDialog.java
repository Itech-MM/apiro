package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.ModalDialog;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.http.CurlCodec;
import java.util.Optional;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class CurlImportDialog {

    private static final String APP_STYLESHEET = CurlImportDialog.class.getResource("/static/css/app.css")
            .toExternalForm();
    private static final String DIALOG_STYLESHEET = CurlImportDialog.class.getResource("/static/css/dialog.css")
            .toExternalForm();

    private CurlImportDialog() {
    }

    public static Optional<RequestItem> open(Window owner) {
        Label title = new Label("Import from cURL");
        title.getStyleClass().add("alert-title");

        Label hint = new Label("Paste a curl command (bash multiline \\ or cmd ^ supported). "
                + "Method, URL, query params, headers, auth and body are imported cleanly.");
        hint.getStyleClass().add("alert-message");
        hint.setWrapText(true);

        Label nameLabel = new Label("Request name (optional)");
        nameLabel.getStyleClass().add("settings-field-label");
        TextField nameField = new TextField();
        nameField.setPromptText("Leave empty to derive from method & path");

        Label commandLabel = new Label("cURL command");
        commandLabel.getStyleClass().add("settings-field-label");
        TextArea commandArea = new TextArea();
        commandArea.setPromptText("curl -X POST https://api.example.com/v1/users \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"name\":\"Ada\"}'");
        commandArea.setPrefRowCount(8);
        commandArea.setPrefColumnCount(48);
        commandArea.setWrapText(true);

        Label error = new Label();
        error.getStyleClass().add("settings-error");
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);

        RequestItem[] result = new RequestItem[1];
        Runnable accept = () -> {
            String raw = commandArea.getText() == null ? "" : commandArea.getText().trim();
            if (raw.isEmpty()) {
                showError(error, "Paste a curl command first.");
                return;
            }
            try {
                RequestItem parsed = CurlCodec.parse(raw);
                String customName = nameField.getText() == null ? "" : nameField.getText().trim();
                result[0] = customName.isEmpty() ? parsed : parsed.withName(customName);
                ModalDialog current = ModalDialog.getCurrentDialog();
                if (current != null) {
                    current.close();
                }
            } catch (IllegalArgumentException ex) {
                showError(error, ex.getMessage());
            }
        };

        VBox content = new VBox(10, title, hint, nameLabel, nameField, commandLabel, commandArea, error);
        content.setAlignment(Pos.TOP_LEFT);
        content.setPrefWidth(540);

        Platform.runLater(commandArea::requestFocus);

        ModalDialog.builder()
                .addOwner(owner instanceof Stage stage ? stage : null)
                .stylesheets(APP_STYLESHEET, DIALOG_STYLESHEET)
                .addContent(content)
                .addActionButton("Import", accept)
                .addCloseButton("Cancel")
                .build()
                .show();

        return Optional.ofNullable(result[0]);
    }

    private static void showError(Label label, String message) {
        label.setText(message == null || message.isBlank() ? "Invalid cURL command." : message);
        label.setVisible(true);
        label.setManaged(true);
    }
}
