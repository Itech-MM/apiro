package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.service.capture.Captures;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

public final class CapturesView {

    private final VBox rowBox = new VBox(6);
    private final VBox root;
    private final List<Row> rows = new ArrayList<>();
    private Runnable onChanged = () -> {
    };

    public CapturesView() {
        Button add = new Button("+ Add");
        add.getStyleClass().add("link-button");
        add.setOnAction(event -> {
            Row row = addRow(Capture.of("", Extractor.Source.JSON_PATH, ""));
            expand(row);
            onChanged.run();
            row.name.requestFocus();
        });
        root = new VBox(8, rowBox, add);
    }

    public VBox getRoot() {
        return root;
    }

    public void setOnChanged(Runnable handler) {
        onChanged = handler;
    }

    public void setItems(List<Capture> items) {
        rows.clear();
        rowBox.getChildren().clear();
        items.forEach(this::addRow);
    }

    public List<Capture> getItems() {
        return rows.stream()
                .map(Row::value)
                .filter(row -> !row.name().isEmpty() || !row.expression().isEmpty())
                .toList();
    }

    public void showResults(List<Captures.Result> results) {
        rows.forEach(row -> row.showResult(results.stream()
                .filter(result -> result.capture().equals(row.value()))
                .findFirst()
                .orElse(null)));
    }

    private Row addRow(Capture item) {
        Row row = new Row(item);
        rows.add(row);
        rowBox.getChildren().add(row.root);
        return row;
    }

    private void expand(Row target) {
        rows.forEach(row -> row.setExpanded(row == target));
    }

    private void changed() {
        rows.forEach(row -> row.showResult(null));
        onChanged.run();
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static String sourceLabel(Extractor.Source source) {
        return switch (source) {
            case JSON_PATH -> "JSON body (path)";
            case HEADER -> "Response header";
            case REGEX -> "Body text (regex)";
            case STATUS -> "Status code";
        };
    }

    private static String storeLabel(Capture.Store store) {
        return switch (store) {
            case SESSION -> "Session (until Apiro closes)";
            case ENVIRONMENT -> "Environment (saved on this computer)";
        };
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

    private static VBox field(Label label, Node control) {
        label.getStyleClass().add("muted");
        return new VBox(3, label, control);
    }

    private final class Row {

        private final CheckBox enabled = new CheckBox();
        private final Label title = new Label();
        private final Label summary = new Label();
        private final Region chevron = new Region();
        private final TextField name = new TextField();
        private final ComboBox<Extractor.Source> source = new ComboBox<>();
        private final Label expressionLabel = new Label();
        private final TextField expression = new TextField();
        private final VBox expressionField;
        private final ComboBox<Capture.Store> store = new ComboBox<>();
        private final TextField lifetime = new TextField();
        private final VBox details;
        private final Label result = new Label();
        private final VBox root;
        private boolean expanded;

        private Row(Capture item) {
            enabled.setSelected(item.enabled());
            name.setText(item.name());
            name.setPromptText("Variable name");
            source.getItems().setAll(Extractor.Source.values());
            source.setConverter(labels(CapturesView::sourceLabel));
            source.setMaxWidth(Double.MAX_VALUE);
            source.setValue(item.source());
            expression.setText(item.expression());
            store.getItems().setAll(Capture.Store.values());
            store.setConverter(labels(CapturesView::storeLabel));
            store.setMaxWidth(Double.MAX_VALUE);
            store.setValue(item.store());
            lifetime.setText(item.lifetime());
            lifetime.setPromptText("3600 or $.expires_in (optional)");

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
            enabled.setOnMouseClicked(MouseEvent::consume);

            expressionField = field(expressionLabel, expression);
            details = new VBox(8, field(new Label("Save as"), name), field(new Label("Read from"), source),
                    expressionField, field(new Label("Keep in"), store),
                    field(new Label("Expires after (seconds)"), lifetime));
            details.getStyleClass().add("computed-details");
            result.setWrapText(true);
            root = new VBox(4, header, details, result);
            root.getStyleClass().add("computed-row");
            showResult(null);
            refresh();
            setExpanded(false);

            enabled.selectedProperty().addListener((observable, old, now) -> changed());
            name.textProperty().addListener((observable, old, now) -> {
                refresh();
                changed();
            });
            source.valueProperty().addListener((observable, old, now) -> {
                refresh();
                changed();
            });
            expression.textProperty().addListener((observable, old, now) -> changed());
            store.valueProperty().addListener((observable, old, now) -> changed());
            lifetime.textProperty().addListener((observable, old, now) -> changed());
            remove.setOnMouseClicked(MouseEvent::consume);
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

        private void refresh() {
            String text = name.getText().trim();
            title.setText(text.isEmpty() ? "(unnamed)" : text);
            summary.setText(sourceLabel(source.getValue()));
            show(expressionField, source.getValue() != Extractor.Source.STATUS);
            switch (source.getValue()) {
                case JSON_PATH -> describe("JSON path", "$.data.token");
                case HEADER -> describe("Header name", "X-Request-Id");
                case REGEX -> describe("Regular expression (first group)", "token=(\\w+)");
                case STATUS -> describe("", "");
            }
        }

        private void describe(String label, String example) {
            expressionLabel.setText(label);
            expression.setPromptText(example);
        }

        private Capture value() {
            String used = source.getValue() == Extractor.Source.STATUS ? "" : expression.getText();
            return new Capture(name.getText(), source.getValue(), used, store.getValue(), enabled.isSelected(),
                    lifetime.getText());
        }

        private void showResult(Captures.Result found) {
            result.getStyleClass().removeAll("muted", "computed-error");
            if (found == null) {
                result.setText("");
            } else if (found.success()) {
                result.getStyleClass().add("muted");
                String value = found.value();
                String text = "= " + (value.length() > 500 ? value.substring(0, 500) + "…" : value);
                result.setText(found.error().isEmpty() ? text : text + "\n" + found.error());
            } else {
                result.getStyleClass().add("computed-error");
                result.setText(found.error());
            }
            show(result, found != null);
        }
    }
}
