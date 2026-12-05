package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.Condition;
import io.github.itech_mm.apiro.model.Prerequisite;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

public final class PrerequisitesView {

    private final VBox rowBox = new VBox(6);
    private final VBox root;
    private final List<Row> rows = new ArrayList<>();
    private Map<String, String> choices = new LinkedHashMap<>();
    private Runnable onChanged = () -> {
    };

    public PrerequisitesView() {
        Button add = new Button("+ Add request to run first");
        add.getStyleClass().add("link-button");
        add.setOnAction(event -> addRow(new Prerequisite("", Condition.always(), true)));
        root = new VBox(8, rowBox, add);
    }

    public VBox getRoot() {
        return root;
    }

    public void setOnChanged(Runnable handler) {
        onChanged = handler;
    }

    public void setChoices(Map<String, String> next) {
        if (choices.equals(next)) {
            return;
        }
        List<Prerequisite> kept = getItems();
        choices = new LinkedHashMap<>(next);
        setItems(kept);
    }

    public void setItems(List<Prerequisite> items) {
        rows.clear();
        rowBox.getChildren().clear();
        items.forEach(this::addRow);
    }

    public List<Prerequisite> getItems() {
        return rows.stream().map(Row::value).filter(row -> !row.requestId().isEmpty()).toList();
    }

    private void addRow(Prerequisite item) {
        Row row = new Row(item);
        rows.add(row);
        rowBox.getChildren().add(row.root);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static <T> StringConverter<T> labels(Function<T, String> label) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : label.apply(value);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        };
    }

    private static String conditionLabel(Condition.Kind kind) {
        return switch (kind) {
            case ALWAYS -> "Always";
            case IF_EMPTY -> "If a variable is empty";
            case IF_EXPIRED -> "If a variable is empty or expired";
            case IF_MATCHES -> "If a variable equals a value";
        };
    }

    private static VBox field(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        return new VBox(3, label, control);
    }

    private final class Row {

        private final CheckBox enabled = new CheckBox("Enabled");
        private final ComboBox<String> request = new ComboBox<>();
        private final ComboBox<Condition.Kind> kind = new ComboBox<>();
        private final TextField variable = new TextField();
        private final TextField expected = new TextField();
        private final VBox variableField;
        private final VBox expectedField;
        private final VBox root;

        private Row(Prerequisite item) {
            enabled.setSelected(item.enabled());
            request.getItems().setAll(choices.keySet());
            if (!item.requestId().isEmpty() && !choices.containsKey(item.requestId())) {
                request.getItems().add(item.requestId());
            }
            request.setConverter(labels(id -> choices.getOrDefault(id, "(missing request)")));
            request.setPromptText("Choose a request");
            request.setMaxWidth(Double.MAX_VALUE);
            request.setValue(item.requestId().isEmpty() ? null : item.requestId());
            kind.getItems().setAll(Condition.Kind.values());
            kind.setConverter(labels(PrerequisitesView::conditionLabel));
            kind.setMaxWidth(Double.MAX_VALUE);
            kind.setValue(item.when().kind());
            variable.setText(item.when().variable());
            variable.setPromptText("token");
            expected.setText(item.when().value());

            Button remove = new Button();
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            remove.setGraphic(icon);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox header = new HBox(8, enabled, spacer, remove);
            header.setAlignment(Pos.CENTER_LEFT);

            variableField = field("Variable name", variable);
            expectedField = field("Equals", expected);
            root = new VBox(8, header, field("Request", request), field("When", kind), variableField,
                    expectedField);
            root.getStyleClass().add("computed-row");
            refresh();

            enabled.selectedProperty().addListener((observable, old, now) -> onChanged.run());
            request.valueProperty().addListener((observable, old, now) -> onChanged.run());
            kind.valueProperty().addListener((observable, old, now) -> {
                refresh();
                onChanged.run();
            });
            variable.textProperty().addListener((observable, old, now) -> onChanged.run());
            expected.textProperty().addListener((observable, old, now) -> onChanged.run());
            remove.setOnAction(event -> {
                rows.remove(this);
                rowBox.getChildren().remove(this.root);
                onChanged.run();
            });
        }

        private void refresh() {
            show(variableField, kind.getValue() != Condition.Kind.ALWAYS);
            show(expectedField, kind.getValue() == Condition.Kind.IF_MATCHES);
        }

        private Prerequisite value() {
            Condition.Kind chosen = kind.getValue();
            Condition when = new Condition(chosen, chosen == Condition.Kind.ALWAYS ? "" : variable.getText(),
                    chosen == Condition.Kind.IF_MATCHES ? expected.getText() : "");
            return new Prerequisite(request.getValue(), when, enabled.isSelected());
        }
    }
}
