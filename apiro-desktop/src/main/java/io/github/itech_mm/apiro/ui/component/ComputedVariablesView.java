package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.service.compute.FunctionDescriptor;
import io.github.itech_mm.apiro.service.compute.FunctionRegistry;
import io.github.itech_mm.apiro.service.compute.Parameter;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.geometry.Pos;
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

public final class ComputedVariablesView {

    private final FunctionRegistry registry = FunctionRegistry.builtIn();
    private final VBox rowBox = new VBox(6);
    private final Label message = new Label();
    private final Button previewButton = new Button("Preview values");
    private final VBox root;
    private final List<Row> rows = new ArrayList<>();
    private Runnable onChanged = () -> {
    };

    public ComputedVariablesView() {
        Button add = new Button("+ Add");
        add.getStyleClass().add("link-button");
        add.setOnAction(event -> {
            Row row = addRow(new ComputedVariable("", "template", Map.of(), true));
            expand(row);
            onChanged.run();
            row.name.requestFocus();
        });
        previewButton.getStyleClass().add("link-button");
        HBox actions = new HBox(16, add, previewButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        message.setWrapText(true);
        message.getStyleClass().add("computed-error");
        showError("");
        root = new VBox(8, rowBox, actions, message);
    }

    public VBox getRoot() {
        return root;
    }

    public void setOnChanged(Runnable handler) {
        onChanged = handler;
    }

    public void setPreviewVisible(boolean visible) {
        previewButton.setVisible(visible);
        previewButton.setManaged(visible);
    }

    public void setOnPreview(Runnable handler) {
        previewButton.setOnAction(event -> handler.run());
    }

    public void setItems(List<ComputedVariable> items) {
        rows.clear();
        rowBox.getChildren().clear();
        showError("");
        items.forEach(this::addRow);
    }

    public List<ComputedVariable> getItems() {
        return rows.stream()
                .map(Row::value)
                .filter(row -> !row.name().isEmpty() || !row.inputs().isEmpty())
                .toList();
    }

    public void showValues(Map<String, String> values) {
        showError("");
        rows.forEach(row -> row.showResult(row.enabled.isSelected() ? values.get(row.value().name()) : null));
    }

    public void showError(String text) {
        message.setText(text);
        message.setVisible(!text.isEmpty());
        message.setManaged(!text.isEmpty());
        if (!text.isEmpty()) {
            rows.forEach(row -> row.showResult(null));
        }
    }

    private Row addRow(ComputedVariable item) {
        Row row = new Row(item);
        rows.add(row);
        rowBox.getChildren().add(row.root);
        return row;
    }

    private void expand(Row target) {
        rows.forEach(row -> row.setExpanded(row == target));
    }

    private void changed() {
        showError("");
        rows.forEach(row -> row.showResult(null));
        onChanged.run();
    }

    private static void show(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private final class Row {

        private final CheckBox enabled = new CheckBox();
        private final Label title = new Label();
        private final Label summary = new Label();
        private final Region chevron = new Region();
        private final TextField name = new TextField();
        private final ComboBox<String> function = new ComboBox<>();
        private final VBox inputBox = new VBox(8);
        private final VBox details;
        private final Label result = new Label();
        private final Map<String, String> inputs = new LinkedHashMap<>();
        private final VBox root;
        private boolean expanded;
        private boolean advancedOpen;

        private Row(ComputedVariable item) {
            inputs.putAll(item.inputs());
            enabled.setSelected(item.enabled());
            name.setText(item.name());
            name.setPromptText("Variable name");
            function.setMaxWidth(Double.MAX_VALUE);
            function.getItems().setAll(registry.descriptors().stream().map(FunctionDescriptor::id).toList());
            if (!function.getItems().contains(item.function())) {
                function.getItems().add(item.function());
            }
            function.setConverter(new StringConverter<>() {
                @Override
                public String toString(String id) {
                    return id == null ? "" : registry.find(id)
                            .map(found -> found.descriptor().group() + ": " + found.descriptor().label())
                            .orElse(id + " (unavailable)");
                }

                @Override
                public String fromString(String text) {
                    return text;
                }
            });
            function.setValue(item.function());

            title.getStyleClass().add("computed-title");
            summary.getStyleClass().add("muted");
            summary.setMinWidth(0);
            summary.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(summary, Priority.ALWAYS);
            chevron.getStyleClass().addAll("icon", "icon-muted", "icon-chevron-right");
            Button remove = new Button();
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            remove.setGraphic(icon);
            HBox header = new HBox(8, enabled, title, summary, chevron, remove);
            header.setAlignment(Pos.CENTER_LEFT);
            header.getStyleClass().add("computed-header");
            header.setOnMouseClicked(event -> {
                if (expanded) {
                    setExpanded(false);
                } else {
                    expand(this);
                }
            });
            enabled.setOnMouseClicked(javafx.scene.input.MouseEvent::consume);

            details = new VBox(8, field("Name", name), field("Function", function), inputBox);
            details.getStyleClass().add("computed-details");
            result.getStyleClass().addAll("muted", "computed-result");
            result.setWrapText(true);
            root = new VBox(4, header, details, result);
            root.getStyleClass().add("computed-row");
            showResult(null);
            refreshHeader();
            buildInputs();
            setExpanded(false);

            enabled.selectedProperty().addListener((observable, old, now) -> changed());
            name.textProperty().addListener((observable, old, now) -> {
                refreshHeader();
                changed();
            });
            function.valueProperty().addListener((observable, old, now) -> {
                advancedOpen = false;
                refreshHeader();
                buildInputs();
                changed();
            });
            remove.setOnMouseClicked(javafx.scene.input.MouseEvent::consume);
            remove.setOnAction(event -> {
                rows.remove(this);
                rowBox.getChildren().remove(this.root);
                changed();
            });
        }

        private void setExpanded(boolean value) {
            expanded = value;
            show(details, value);
            chevron.getStyleClass().removeAll("icon-chevron-right", "icon-chevron-down");
            chevron.getStyleClass().add(value ? "icon-chevron-down" : "icon-chevron-right");
        }

        private void refreshHeader() {
            String text = name.getText().trim();
            title.setText(text.isEmpty() ? "(unnamed)" : text);
            summary.setText(registry.find(function.getValue())
                    .map(found -> found.descriptor().label())
                    .orElse(function.getValue()));
        }

        private VBox field(String text, javafx.scene.Node control) {
            Label label = new Label(text);
            label.getStyleClass().add("muted");
            return new VBox(3, label, control);
        }

        private void buildInputs() {
            inputBox.getChildren().clear();
            registry.find(function.getValue()).ifPresent(found -> {
                VBox advanced = new VBox(8);
                for (Parameter parameter : found.descriptor().parameters()) {
                    VBox input = input(parameter);
                    if (parameter.advanced()) {
                        advancedOpen |= inputs.containsKey(parameter.name());
                        advanced.getChildren().add(input);
                    } else {
                        inputBox.getChildren().add(input);
                    }
                }
                if (!advanced.getChildren().isEmpty()) {
                    Button toggle = new Button();
                    toggle.getStyleClass().add("link-button");
                    Runnable render = () -> {
                        toggle.setText(advancedOpen ? "Hide advanced" : "Advanced");
                        show(advanced, advancedOpen);
                    };
                    toggle.setOnAction(event -> {
                        advancedOpen = !advancedOpen;
                        render.run();
                    });
                    render.run();
                    inputBox.getChildren().addAll(toggle, advanced);
                }
            });
        }

        private VBox input(Parameter parameter) {
            String current = inputs.getOrDefault(parameter.name(), parameter.defaultValue());
            if (parameter.kind() == Parameter.Kind.CHOICE) {
                ComboBox<String> choice = new ComboBox<>();
                choice.setMaxWidth(Double.MAX_VALUE);
                choice.getItems().setAll(parameter.choices());
                choice.setValue(current);
                choice.valueProperty().addListener((observable, old, now) -> store(parameter, now));
                return field(parameter.label(), choice);
            }
            VariableField text = new VariableField();
            text.getStyleClass().add("kv-field");
            text.setMaxWidth(Double.MAX_VALUE);
            text.valueProperty().set(current);
            text.valueProperty().addListener((observable, old, now) -> store(parameter, now));
            return field(parameter.label(), text);
        }

        private void store(Parameter parameter, String value) {
            if (value == null || value.isEmpty() || value.equals(parameter.defaultValue())) {
                inputs.remove(parameter.name());
            } else {
                inputs.put(parameter.name(), value);
            }
            changed();
        }

        private ComputedVariable value() {
            Map<String, String> used = new LinkedHashMap<>(inputs);
            registry.find(function.getValue()).ifPresent(found -> used.keySet().retainAll(
                    found.descriptor().parameters().stream().map(Parameter::name).toList()));
            return new ComputedVariable(name.getText(), function.getValue(), used, enabled.isSelected());
        }

        private void showResult(String value) {
            result.setText(value == null ? "" : "= " + (value.length() > 500 ? value.substring(0, 500) + "…" : value));
            show(result, value != null);
        }
    }
}
