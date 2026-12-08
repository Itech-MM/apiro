package io.github.itech_mm.apiro.ui.page.mocks;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.ui.EditorStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

final class MockProfileDialog extends AbstractFxDialog {

    record Result(MockProfile profile, boolean applyToUnedited) {
    }

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private final Map<MockProfile.Slot, SlotState> states = new EnumMap<>(MockProfile.Slot.class);
    private final ToggleGroup slotGroup = new ToggleGroup();
    private final HBox slotTabs = new HBox(6);

    private final TextField statusField = new TextField();
    private final TextField contentTypeField = new TextField();
    private final CodeEditor bodyEditor = new CodeEditor();
    private final VBox patchesBox = new VBox(6);
    private final List<PatchRow> patchRows = new ArrayList<>();
    private final CodeEditor previewEditor = new CodeEditor();
    private final CheckBox applyToUneditedCheck = new CheckBox(
            "Update unedited generated unauthenticated rules using this profile");

    private MockProfile.Slot activeSlot = MockProfile.Slot.UNAUTHENTICATED;
    private boolean loading;
    private double dragOffsetX;
    private double dragOffsetY;

    private MockProfileDialog(Stage owner, MockProfile initial, AtomicReference<Result> outcome) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        MockProfile safe = initial == null ? MockProfile.defaults() : initial;
        for (MockProfile.Slot slot : MockProfile.Slot.values()) {
            MockProfile.Template template = safe.template(slot);
            states.put(slot, new SlotState(template.status(), template.contentType(),
                    template.body(), new LinkedHashMap<>(template.patches())));
        }

        HBox header = buildHeader();

        Label hint = new Label(
                "Configure project-wide templates and JSON-path envelope patches (e.g. $.code = UNAUTHORIZED, $.success = false) applied to generated auth and error cases.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        slotTabs.setAlignment(Pos.CENTER_LEFT);
        for (MockProfile.Slot slot : MockProfile.Slot.values()) {
            ToggleButton tab = new ToggleButton(slotLabel(slot));
            tab.getStyleClass().add("mock-case-tab");
            tab.setToggleGroup(slotGroup);
            tab.setSelected(slot == activeSlot);
            tab.setOnAction(event -> {
                if (!tab.isSelected()) {
                    tab.setSelected(true);
                    return;
                }
                if (activeSlot != slot) {
                    storeActiveSlot();
                    activeSlot = slot;
                    loadActiveSlot();
                }
            });
            slotTabs.getChildren().add(tab);
        }

        statusField.setPrefWidth(88);
        statusField.setPromptText("401");
        statusField.getStyleClass().add("kv-field");

        contentTypeField.setPromptText("application/json");
        contentTypeField.getStyleClass().add("kv-field");
        HBox.setHgrow(contentTypeField, Priority.ALWAYS);

        Button resetTemplateBtn = new Button("Reset template");
        resetTemplateBtn.getStyleClass().add("link-button");
        resetTemplateBtn.setMinWidth(Region.USE_PREF_SIZE);
        resetTemplateBtn.setOnAction(event -> resetActiveSlot());

        HBox metaRow = new HBox(10,
                labeled("Status", statusField),
                labeledGrow("Content-Type", contentTypeField),
                resetTemplateBtn);
        metaRow.setAlignment(Pos.BOTTOM_LEFT);

        Label bodyLabel = new Label("Base body template (JSON)");
        bodyLabel.getStyleClass().add("settings-field-label");
        EditorStyle.applyInset(bodyEditor);
        bodyEditor.getStyleClass().add("override-editor");
        bodyEditor.setLanguage("json");
        bodyEditor.setPrefHeight(110);
        bodyEditor.setMinHeight(95);

        Label patchesLabel = new Label("Body patches (JSON path = value)");
        patchesLabel.getStyleClass().add("settings-field-label");
        Button addPatchButton = new Button("+ Add patch");
        addPatchButton.getStyleClass().add("link-button");
        addPatchButton.setMinWidth(Region.USE_PREF_SIZE);
        addPatchButton.setOnAction(event -> {
            addPatchRow("$.code", "");
            onFieldChanged();
        });
        Region patchSpacer = new Region();
        HBox.setHgrow(patchSpacer, Priority.ALWAYS);
        HBox patchesHeader = new HBox(8, patchesLabel, patchSpacer, addPatchButton);
        patchesHeader.setAlignment(Pos.CENTER_LEFT);

        Label previewLabel = new Label("Rendered preview");
        previewLabel.getStyleClass().add("settings-field-label");
        EditorStyle.applyInset(previewEditor);
        previewEditor.getStyleClass().add("override-editor");
        previewEditor.setLanguage("json");
        previewEditor.setEditable(false);
        previewEditor.setPrefHeight(105);
        previewEditor.setMinHeight(90);

        applyToUneditedCheck.setSelected(true);

        statusField.textProperty().addListener((obs, oldV, newV) -> onFieldChanged());
        contentTypeField.textProperty().addListener((obs, oldV, newV) -> onFieldChanged());
        bodyEditor.textProperty().addListener((obs, oldV, newV) -> onFieldChanged());

        loadActiveSlot();

        Button cancelButton = new Button("Cancel");
        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> close());

        Button saveButton = new Button("Save profile");
        saveButton.getStyleClass().add("dialog-action-button");
        saveButton.setOnAction(event -> {
            storeActiveSlot();
            outcome.set(new Result(buildProfile(), applyToUneditedCheck.isSelected()));
            close();
        });

        HBox buttons = new HBox(8, cancelButton, saveButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(10,
                hint,
                slotTabs,
                metaRow,
                new VBox(4, bodyLabel, bodyEditor),
                new VBox(4, patchesHeader, patchesBox),
                new VBox(4, previewLabel, previewEditor),
                applyToUneditedCheck);
        content.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(680);
        shell.setMaxWidth(740);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                MockProfileDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                MockProfileDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                MockProfileDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
    }

    static Optional<Result> show(Stage owner, MockProfile current) {
        AtomicReference<Result> outcome = new AtomicReference<>();
        FxThread.call(() -> {
            MockProfileDialog dialog = new MockProfileDialog(owner, current, outcome);
            dialog.showAndWait();
            return null;
        });
        return Optional.ofNullable(outcome.get());
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-mock");
        Label title = new Label("Mock Profile");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("Default error & auth response templates");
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

    private void loadActiveSlot() {
        loading = true;
        try {
            SlotState state = states.get(activeSlot);
            statusField.setText(Integer.toString(state.status));
            contentTypeField.setText(state.contentType);
            bodyEditor.setText(state.body);
            patchesBox.getChildren().clear();
            patchRows.clear();
            state.patches.forEach(this::addPatchRow);
            refreshPreview();
        } finally {
            loading = false;
        }
    }

    private void resetActiveSlot() {
        MockProfile.Template def = MockProfile.defaults().template(activeSlot);
        states.put(activeSlot, new SlotState(def.status(), def.contentType(), def.body(), new LinkedHashMap<>()));
        loadActiveSlot();
    }

    private void storeActiveSlot() {
        SlotState state = states.get(activeSlot);
        if (state == null) {
            return;
        }
        state.status = parseStatus(statusField.getText(), state.status);
        String ct = contentTypeField.getText() == null ? "" : contentTypeField.getText().trim();
        state.contentType = ct.isEmpty() ? "application/json" : ct;
        state.body = bodyEditor.getText() == null ? "" : bodyEditor.getText();
        Map<String, String> patches = new LinkedHashMap<>();
        for (PatchRow row : patchRows) {
            String key = row.path.getText() == null ? "" : row.path.getText().trim();
            if (!key.isEmpty()) {
                patches.put(key, row.value.getText() == null ? "" : row.value.getText());
            }
        }
        state.patches = patches;
    }

    private void onFieldChanged() {
        if (loading) {
            return;
        }
        storeActiveSlot();
        refreshPreview();
    }

    private void refreshPreview() {
        SlotState state = states.get(activeSlot);
        if (state == null) {
            previewEditor.setText("");
            return;
        }
        MockProfile.Template template = new MockProfile.Template(state.status, state.body, state.contentType,
                MockProfile.normalizePatches(state.patches));
        previewEditor.setText(template.renderedBody());
    }

    private MockProfile buildProfile() {
        MockProfile result = MockProfile.defaults();
        for (MockProfile.Slot slot : MockProfile.Slot.values()) {
            SlotState state = states.get(slot);
            MockProfile.Template template = new MockProfile.Template(
                    state.status, state.body, state.contentType, MockProfile.normalizePatches(state.patches));
            result = result.withTemplate(slot, template);
        }
        return result;
    }

    private void addPatchRow(String path, String value) {
        PatchRow row = new PatchRow(path, value);
        patchRows.add(row);
        patchesBox.getChildren().add(row.box);
    }

    private static VBox labeled(String title, TextField field) {
        Label label = new Label(title);
        label.getStyleClass().add("settings-field-label");
        return new VBox(4, label, field);
    }

    private static VBox labeledGrow(String title, TextField field) {
        VBox box = labeled(title, field);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static int parseStatus(String text, int fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(text.trim());
            return value >= 100 && value <= 599 ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String slotLabel(MockProfile.Slot slot) {
        return switch (slot) {
            case UNAUTHENTICATED -> "401 Auth";
            case FORBIDDEN -> "403 Forbidden";
            case NOT_FOUND -> "404 Not Found";
            case VALIDATION_FAILED -> "422 Validation";
            case SERVER_ERROR -> "500 Error";
        };
    }

    private static final class SlotState {
        int status;
        String contentType;
        String body;
        Map<String, String> patches;

        SlotState(int status, String contentType, String body, Map<String, String> patches) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
            this.patches = patches;
        }
    }

    private final class PatchRow {
        final TextField path = new TextField();
        final TextField value = new TextField();
        final Button remove = new Button();
        final HBox box;

        PatchRow(String initialPath, String initialValue) {
            path.setText(initialPath == null ? "" : initialPath);
            path.setPromptText("$.code");
            path.getStyleClass().add("kv-field");
            path.setPrefWidth(220);

            value.setText(initialValue == null ? "" : initialValue);
            value.setPromptText("UNAUTHORIZED");
            value.getStyleClass().add("kv-field");
            HBox.setHgrow(value, Priority.ALWAYS);

            Region closeIcon = new Region();
            closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            remove.setGraphic(closeIcon);
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");

            box = new HBox(8, path, value, remove);
            box.setAlignment(Pos.CENTER_LEFT);

            path.textProperty().addListener((obs, oldV, newV) -> onFieldChanged());
            value.textProperty().addListener((obs, oldV, newV) -> onFieldChanged());
            remove.setOnAction(event -> {
                patchRows.remove(this);
                patchesBox.getChildren().remove(box);
                onFieldChanged();
            });
        }
    }
}
