package io.github.itech_mm.apiro.ui.component;

import java.util.List;

import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.EnvironmentAccess;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.ui.settings.VariableTable;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

@FxComponent("/views/components/environment-editor.fxml")
public class EnvironmentEditorView {

    private static final String ACCESS_DEFAULT = "Default (auto)";
    private static final String ACCESS_EXECUTE = "Execute";
    private static final String ACCESS_READ = "Read-only";
    private static final String ACCESS_NONE = "Blocked";

    @FXML
    @Root
    private HBox root;

    @FXML
    private ListView<Entry> list;

    @FXML
    private VBox editor;

    @FXML
    private TextField nameField;

    @FXML
    private CheckBox mockCheck;

    @FXML
    private ComboBox<String> accessBox;

    @FXML
    private ScrollPane scroll;

    @FXML
    private Button duplicateButton;

    @FXML
    private Button deleteButton;

    private final ObservableList<Entry> entries = FXCollections.observableArrayList();

    private final VariableTable table = new VariableTable(true);

    private final ReadOnlyStringWrapper selectedId = new ReadOnlyStringWrapper("");

    private Entry current;

    private boolean loading;

    private String activeId = "";

    private Runnable onChange = () -> {
    };

    @OnInit
    private void init() {
        root.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());
        list.setItems(entries);
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(Entry item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.toString() + (item.mock ? "  [mock]" : "")
                        + (item.access != null ? "  [" + item.access.name().toLowerCase() + "]" : "")
                        + (item.id.equals(activeId) ? "  (active)" : ""));
            }
        });
        accessBox.setItems(FXCollections.observableArrayList(
                ACCESS_DEFAULT, ACCESS_EXECUTE, ACCESS_READ, ACCESS_NONE));
        accessBox.valueProperty().addListener((obs, old, next) -> {
            if (!loading && current != null) {
                current.access = fromLabel(next);
                list.refresh();
                onChange.run();
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, next) -> select(next));
        duplicateButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        deleteButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        nameField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                current.name = text;
                list.refresh();
                onChange.run();
            }
        });
        mockCheck.selectedProperty().addListener((obs, old, selected) -> {
            if (!loading && current != null) {
                current.mock = selected;
                accessBox.setDisable(selected);
                list.refresh();
                onChange.run();
            }
        });
        table.setOnChange(() -> {
            if (!loading) {
                onChange.run();
            }
        });
        scroll.setContent(table);
        editor.setDisable(true);
    }

    public HBox getRoot() {
        return root;
    }

    public void setOnChange(Runnable next) {
        onChange = next == null ? () -> {
        } : next;
    }

    public ReadOnlyStringProperty selectedIdProperty() {
        return selectedId.getReadOnlyProperty();
    }

    public String selectedId() {
        return selectedId.get();
    }

    public void setActiveId(String id) {
        activeId = id == null ? "" : id;
        list.refresh();
    }

    public void selectEnvironment(String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        for (Entry entry : entries) {
            if (entry.id.equals(id)) {
                list.getSelectionModel().select(entry);
                list.scrollTo(entry);
                return;
            }
        }
    }

    public void setEnvironments(List<Environment> environments) {
        current = null;
        entries.clear();
        environments.forEach(environment -> entries.add(new Entry(
                environment.id(), environment.name(), environment.variables(),
                environment.mock(), environment.access())));
        if (entries.isEmpty()) {
            select(null);
        } else {
            list.getSelectionModel().select(0);
        }
    }

    public List<Environment> getEnvironments() {
        store();
        return entries.stream()
                .map(entry -> new Environment(entry.id, entry.name.isBlank() ? "Environment" : entry.name.trim(),
                        entry.variables, entry.mock, entry.access))
                .toList();
    }

    @FXML
    private void onAdd() {
        Environment created = Environment.of("New environment", List.of());
        Entry entry = new Entry(created.id(), created.name(), created.variables(), created.mock(), created.access());
        entries.add(entry);
        list.getSelectionModel().select(entry);
        nameField.requestFocus();
        nameField.selectAll();
        onChange.run();
    }

    @FXML
    private void onDuplicate() {
        if (current == null) {
            return;
        }
        store();
        Environment copy = Environment.of(current.name + " copy", current.variables);
        Entry entry = new Entry(copy.id(), copy.name(), copy.variables(), current.mock, current.access);
        entries.add(entries.indexOf(current) + 1, entry);
        list.getSelectionModel().select(entry);
        onChange.run();
    }

    @FXML
    private void onDelete() {
        Entry target = current;
        if (target == null) {
            return;
        }
        int index = entries.indexOf(target);
        current = null;
        entries.remove(target);
        if (entries.isEmpty()) {
            select(null);
        } else {
            list.getSelectionModel().select(Math.min(index, entries.size() - 1));
        }
        onChange.run();
    }

    private void select(Entry next) {
        store();
        current = next;
        loading = true;
        try {
            editor.setDisable(next == null);
            nameField.setText(next == null ? "" : next.name);
            mockCheck.setSelected(next != null && next.mock);
            accessBox.setValue(toLabel(next == null ? null : next.access));
            accessBox.setDisable(next == null || next.mock);
            table.setItems(next == null ? List.of() : next.variables);
        } finally {
            loading = false;
        }
        selectedId.set(next == null ? "" : next.id);
    }

    private void store() {
        if (current != null) {
            current.variables = table.getItems();
        }
    }

    private static String toLabel(EnvironmentAccess access) {
        if (access == null) {
            return ACCESS_DEFAULT;
        }
        return switch (access) {
            case EXECUTE -> ACCESS_EXECUTE;
            case READ -> ACCESS_READ;
            case NONE -> ACCESS_NONE;
        };
    }

    private static EnvironmentAccess fromLabel(String label) {
        if (label == null || label.equals(ACCESS_DEFAULT)) {
            return null;
        }
        return switch (label) {
            case ACCESS_EXECUTE -> EnvironmentAccess.EXECUTE;
            case ACCESS_READ -> EnvironmentAccess.READ;
            case ACCESS_NONE -> EnvironmentAccess.NONE;
            default -> null;
        };
    }

    private static final class Entry {

        private final String id;

        private String name;

        private List<Variable> variables;

        private boolean mock;

        private EnvironmentAccess access;

        private Entry(String id, String name, List<Variable> variables, boolean mock, EnvironmentAccess access) {
            this.id = id;
            this.name = name;
            this.variables = variables;
            this.mock = mock;
            this.access = access;
        }

        @Override
        public String toString() {
            return name.isBlank() ? "(unnamed)" : name;
        }
    }
}
