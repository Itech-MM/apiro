package io.github.itech_mm.apiro.ui.layout;

import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Compact, narrow-friendly variable editor for the quick settings panel. Each variable takes two lines: the name with
 * its toggles on top and the value below, so it fits a sidebar.
 */
final class QuickVariableList extends VBox {

    private final boolean allowSecret;

    private final VBox rowBox = new VBox(10);

    private final List<Row> rows = new ArrayList<>();

    private Runnable onChange = () -> {
    };

    private boolean quiet;

    QuickVariableList(boolean allowSecret) {
        this.allowSecret = allowSecret;
        setSpacing(8);
        Button addButton = new Button("Add variable");
        addButton.getStyleClass().add("link-button");
        addButton.setOnAction(event -> add(Variable.of("", ""), true));
        getChildren().addAll(rowBox, addButton);
    }

    void setOnChange(Runnable next) {
        onChange = next == null ? () -> {
        } : next;
    }

    void setItems(List<Variable> variables) {
        quiet = true;
        try {
            rows.clear();
            rowBox.getChildren().clear();
            variables.forEach(variable -> add(variable, false));
        } finally {
            quiet = false;
        }
    }

    /** The named variables as currently typed. Rows without a name are left out, as in the settings dialog. */
    List<Variable> getItems() {
        return rows.stream()
                .map(Row::toVariable)
                .filter(variable -> !variable.key().isBlank())
                .toList();
    }

    private void add(Variable variable, boolean focus) {
        Row row = new Row(variable);
        rows.add(row);
        rowBox.getChildren().add(row.box);
        if (focus) {
            Platform.runLater(row.key::requestFocus);
        }
        changed();
    }

    private void remove(Row row) {
        rows.remove(row);
        rowBox.getChildren().remove(row.box);
        changed();
    }

    private void changed() {
        if (!quiet) {
            onChange.run();
        }
    }

    private final class Row {

        private final GridPane box = new GridPane();

        private final CheckBox enabled = new CheckBox();

        private final TextField key = new TextField();

        private final VariableField plain = new VariableField();

        private final PasswordField hidden = new PasswordField();

        private final CheckBox secret = new CheckBox("Secret");

        Row(Variable variable) {
            box.getStyleClass().add("quick-var-row");
            enabled.setSelected(variable.enabled());
            enabled.setMinWidth(Region.USE_PREF_SIZE);
            key.setText(variable.key());
            key.setPromptText("name");
            key.setMinWidth(0);
            key.getStyleClass().add("kv-field");
            HBox.setHgrow(key, Priority.ALWAYS);

            plain.setText(variable.value() == null ? "" : variable.value());
            plain.getStyleClass().add("kv-field");
            hidden.setPromptText("value");
            hidden.getStyleClass().add("kv-field");
            hidden.setText(plain.getText());
            hidden.textProperty().bindBidirectional(plain.valueProperty());
            secret.setSelected(allowSecret && variable.secret());
            secret.setMinWidth(Region.USE_PREF_SIZE);
            plain.visibleProperty().bind(secret.selectedProperty().not());
            plain.managedProperty().bind(plain.visibleProperty());
            hidden.visibleProperty().bind(secret.selectedProperty());
            hidden.managedProperty().bind(hidden.visibleProperty());
            StackPane value = new StackPane(plain, hidden);
            value.setMinWidth(0);

            Button removeButton = new Button();
            removeButton.getStyleClass().addAll("icon-button", "icon-button-sm");
            removeButton.setMinWidth(Region.USE_PREF_SIZE);
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            removeButton.setGraphic(icon);
            removeButton.setOnAction(event -> remove(this));

            // Three columns: toggle | content | remove. The value sits in the middle column, so it lines up with
            // the name field on the left and stops where the remove button starts on the right.
            box.setHgap(6);
            box.setVgap(4);
            ColumnConstraints left = new ColumnConstraints();
            left.setMinWidth(Region.USE_PREF_SIZE);
            ColumnConstraints middle = new ColumnConstraints();
            middle.setMinWidth(0);
            middle.setHgrow(Priority.ALWAYS);
            ColumnConstraints right = new ColumnConstraints();
            right.setMinWidth(Region.USE_PREF_SIZE);
            box.getColumnConstraints().addAll(left, middle, right);
            HBox name = new HBox(6, key);
            name.setAlignment(Pos.CENTER_LEFT);
            if (allowSecret) {
                name.getChildren().add(secret);
            }
            GridPane.setValignment(enabled, VPos.CENTER);
            GridPane.setValignment(name, VPos.CENTER);
            GridPane.setValignment(removeButton, VPos.CENTER);
            box.add(enabled, 0, 0);
            box.add(name, 1, 0);
            box.add(removeButton, 2, 0);
            box.add(value, 1, 1);

            enabled.selectedProperty().addListener((obs, was, now) -> markDisabled(!now));
            markDisabled(!enabled.isSelected());
            key.textProperty().addListener((obs, was, now) -> changed());
            plain.valueProperty().addListener((obs, was, now) -> changed());
            enabled.selectedProperty().addListener((obs, was, now) -> changed());
            secret.selectedProperty().addListener((obs, was, now) -> changed());
        }

        private void markDisabled(boolean disabled) {
            if (disabled) {
                if (!box.getStyleClass().contains("kv-disabled")) {
                    box.getStyleClass().add("kv-disabled");
                }
            } else {
                box.getStyleClass().remove("kv-disabled");
            }
        }

        private Variable toVariable() {
            return new Variable(key.getText().trim(), plain.getText(), enabled.isSelected(),
                    allowSecret && secret.isSelected());
        }
    }
}
