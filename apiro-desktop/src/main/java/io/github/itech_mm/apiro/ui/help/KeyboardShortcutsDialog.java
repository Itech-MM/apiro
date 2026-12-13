package io.github.itech_mm.apiro.ui.help;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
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

/**
 * Searchable keyboard shortcuts reference derived directly from {@link Command} bindings
 * so shortcut hints stay aligned with active accelerators.
 */
public final class KeyboardShortcutsDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private record Entry(String category, String action, String shortcut) {
    }

    private final TextField filterField = new TextField();
    private final VBox listBox = new VBox(12);
    private final List<Entry> allEntries;
    private double dragOffsetX;
    private double dragOffsetY;

    private KeyboardShortcutsDialog(Stage owner) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        this.allEntries = buildEntries();

        HBox header = buildHeader();

        filterField.setPromptText("Search shortcuts (e.g. save, run, palette, split)...");
        filterField.textProperty().addListener((obs, oldVal, next) -> render(next));

        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(360);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        VBox body = new VBox(12, filterField, scroll);
        body.getStyleClass().add("settings-content");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(560);
        shell.setMaxWidth(620);

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> close());

        HBox buttons = new HBox(8, closeButton);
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
                KeyboardShortcutsDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                KeyboardShortcutsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                KeyboardShortcutsDialog.class.getResource(STYLESHEET).toExternalForm()));

        render("");
    }

    public static void open(Window owner) {
        Stage stage = owner instanceof Stage s ? s : null;
        KeyboardShortcutsDialog dialog = FxThread.call(() -> new KeyboardShortcutsDialog(stage));
        dialog.showAndWait();
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-tune");
        Label title = new Label("Keyboard Shortcuts");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("Quick reference");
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

    private void render(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        Map<String, List<Entry>> grouped = new LinkedHashMap<>();
        for (Entry entry : allEntries) {
            if (!query.isEmpty()
                    && !entry.action().toLowerCase(Locale.ROOT).contains(query)
                    && !entry.category().toLowerCase(Locale.ROOT).contains(query)
                    && !entry.shortcut().toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            grouped.computeIfAbsent(entry.category(), k -> new ArrayList<>()).add(entry);
        }

        listBox.getChildren().clear();
        if (grouped.isEmpty()) {
            Label empty = new Label("No matching shortcuts.");
            empty.getStyleClass().add("settings-page-hint");
            listBox.getChildren().add(empty);
            return;
        }

        for (Map.Entry<String, List<Entry>> group : grouped.entrySet()) {
            Label heading = new Label(group.getKey());
            heading.getStyleClass().add("settings-review-section");
            VBox section = new VBox(6, heading);
            for (Entry entry : group.getValue()) {
                Label name = new Label(entry.action());
                name.getStyleClass().add("shortcut-row-label");
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                Label kbd = new Label(entry.shortcut());
                kbd.getStyleClass().add("welcome-shortcut");
                HBox row = new HBox(10, name, spacer, kbd);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("shortcut-row");
                section.getChildren().add(row);
            }
            listBox.getChildren().add(section);
        }
    }

    private static List<Entry> buildEntries() {
        return List.of(
                new Entry("Projects & Files", "New Project", shortcutOr(Command.NEW_PROJECT, "Ctrl+Shift+N")),
                new Entry("Projects & Files", "Open Project", shortcutOr(Command.OPEN_PROJECT, "Ctrl+O")),
                new Entry("Projects & Files", "New Request", shortcutOr(Command.NEW_REQUEST, "Ctrl+N")),
                new Entry("Projects & Files", "Save Active Tab / Project", shortcutOr(Command.SAVE, "Ctrl+S")),
                new Entry("Projects & Files", "Exit Application", "Ctrl+Q"),
                new Entry("Navigation & Search", "Quick Search (Requests, Variables, Envs)", shortcutOr(Command.SEARCH, "Ctrl+K")),
                new Entry("Navigation & Search", "Command Palette", shortcutOr(Command.COMMAND_PALETTE, "Ctrl+Shift+P")),
                new Entry("Navigation & Search", "Toggle Requests Sidebar", shortcutOr(Command.TOGGLE_SIDEBAR, "Ctrl+\\")),
                new Entry("Navigation & Search", "Toggle Split Layout (Vertical / Side-by-Side)", shortcutOr(Command.TOGGLE_SPLIT, "Ctrl+Alt+L")),
                new Entry("Requests & Tree", "Send / Run Active Request", "Ctrl+Enter"),
                new Entry("Requests & Tree", "Insert Variable Suggestion", "${"),
                new Entry("Requests & Tree", "Rename Selected Tree Item", "F2"),
                new Entry("Requests & Tree", "Delete Selected Tree Item", "Delete"),
                new Entry("Help & Dialogs", "Keyboard Shortcuts", shortcutOr(Command.KEYBOARD_SHORTCUTS, "Ctrl+/")),
                new Entry("Help & Dialogs", "Close Active Dialog / Overlay", "Esc"));
    }

    private static String shortcutOr(Command command, String fallback) {
        String text = command == null ? "" : command.shortcutText();
        return text.isBlank() ? fallback : text;
    }
}
