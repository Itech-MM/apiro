package io.github.itech_mm.apiro.ui.page.history;

import java.util.List;
import java.util.Optional;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.history.RequestHistories;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.component.HistoryRowView;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

@FxController
public class HistoryController implements Routable {

    @FXML
    private VBox content;

    @FXML
    private VBox emptyState;

    @FXML
    private Label projectLabel;

    @FXML
    private TextField filterField;

    @FXML
    private Button clearButton;

    @FXML
    private ListView<RequestHistoryEntry> list;

    @Use
    private ProjectSession session;

    @Use
    private RequestHistory history;

    @Use
    private Navigation navigation;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<HistoryRowView> rows;

    private final Subscriptions subscriptions = new Subscriptions();

    private final Label placeholder = new Label();

    private OpenProject target;

    private List<RequestHistoryEntry> all = List.of();

    @OnInit
    private void init() {
        content.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());
        placeholder.getStyleClass().add("settings-page-hint");
        list.setPlaceholder(placeholder);
        list.setCellFactory(view -> new HistoryCell());
        list.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                open(list.getSelectionModel().getSelectedItem());
            }
        });
        subscriptions.on(filterField.textProperty(), (obs, oldValue, newValue) -> applyFilter());
        subscriptions.on(session.activeProperty(), (obs, oldValue, newValue) -> select(fallback()));
        subscriptions.on(session.projects(), change -> onProjectsChanged());
        subscriptions.on(history.versionProperty(), (obs, oldValue, newValue) -> reload());
        select(fallback());
    }

    @Override
    public void dispose() {
        subscriptions.close();
        rows.releaseAll();
    }

    @FXML
    private void onOpenProject() {
        commands.run(Command.OPEN_PROJECT);
    }

    @FXML
    private void onClear() {
        OpenProject cleared = target;
        if (cleared == null || all.isEmpty()) {
            return;
        }
        AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Clear history")
                .message("Remove all " + all.size() + " entries from the history of this project?")
                .addOwner(owner()).addButton("Clear", () -> history.clear(cleared)).addButton("Cancel", null)
                .build().showAsync();
    }

    private void onProjectsChanged() {
        if (target == null || !session.projects().contains(target)) {
            select(fallback());
        }
    }

    private OpenProject fallback() {
        OpenProject active = session.activeProperty().get();
        if (active != null && session.projects().contains(active)) {
            return active;
        }
        return session.projects().isEmpty() ? null : session.projects().get(0);
    }

    private void select(OpenProject next) {
        if (next == target && next != null) {
            return;
        }
        target = next;
        boolean open = next != null;
        content.setVisible(open);
        content.setManaged(open);
        emptyState.setVisible(!open);
        emptyState.setManaged(!open);
        projectLabel.setText(open ? displayName(next) : "");
        reload();
    }

    private static String displayName(OpenProject project) {
        String name = project.project().name();
        return name.isBlank() ? project.file().getFileName().toString() : name;
    }

    private void reload() {
        all = target == null ? List.of() : history.entries(target);
        clearButton.setDisable(all.isEmpty());
        applyFilter();
    }

    private void applyFilter() {
        List<RequestHistoryEntry> shown = RequestHistories.matching(all, filterField.getText());
        list.getItems().setAll(shown);
        placeholder.setText(all.isEmpty() ? "No requests sent yet." : "No matching requests.");
    }

    private void open(RequestHistoryEntry entry) {
        if (entry == null || target == null) {
            return;
        }
        Optional<RequestItem> request = target.project().findItem(entry.requestId())
                .filter(RequestItem.class::isInstance).map(RequestItem.class::cast);
        if (request.isEmpty()) {
            status.show("That request no longer exists");
            return;
        }
        session.selectRequest(target.id(), entry.requestId());
        navigation.go(Pages.WORKSPACE);
    }

    private Stage owner() {
        return content.getScene() != null && content.getScene().getWindow() instanceof Stage stage ? stage : null;
    }

    private final class HistoryCell extends ListCell<RequestHistoryEntry> {

        private final HistoryRowView row = rows.create();

        private HistoryCell() {
            setOnMouseClicked(event -> {
                if (!isEmpty() && event.getButton() == MouseButton.PRIMARY) {
                    open(getItem());
                }
            });
        }

        @Override
        protected void updateItem(RequestHistoryEntry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setGraphic(null);
                return;
            }
            row.setEntry(entry);
            setGraphic(row.getRoot());
        }
    }
}
