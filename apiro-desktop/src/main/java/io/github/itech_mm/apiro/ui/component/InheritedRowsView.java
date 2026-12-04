package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.service.compute.FunctionRegistry;
import io.github.itech_mm.apiro.service.compute.Parameter;
import io.github.itech_mm.apiro.service.project.Inheritance.InheritedRow;
import io.github.itech_mm.apiro.service.project.Inheritance.Origin;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

public final class InheritedRowsView {

    private static final String DIMMED = "computed-dimmed";

    private final FunctionRegistry registry = FunctionRegistry.builtIn();
    private final VBox root = new VBox(6);
    private final Set<String> expanded = new HashSet<>();
    private List<InheritedRow> shown = List.of();

    public VBox getRoot() {
        return root;
    }

    public void setRows(List<InheritedRow> rows) {
        if (rows.equals(shown)) {
            return;
        }
        shown = List.copyOf(rows);
        Set<String> keys = new HashSet<>();
        shown.forEach(found -> keys.add(key(found)));
        expanded.retainAll(keys);
        root.getChildren().setAll(shown.stream().map(this::build).toList());
    }

    private Node build(InheritedRow found) {
        ComputedVariable row = found.row();
        String key = key(found);
        boolean dimmed = found.overridden() || !row.enabled();

        Label title = new Label(row.name().isEmpty() ? "(unnamed)" : row.name());
        title.getStyleClass().add("computed-title");
        Label summary = new Label(registry.find(row.function())
                .map(function -> function.descriptor().label())
                .orElse(row.function()));
        summary.getStyleClass().add("muted");
        summary.setMinWidth(0);
        summary.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(summary, Priority.ALWAYS);
        if (dimmed) {
            title.getStyleClass().add(DIMMED);
            summary.getStyleClass().add(DIMMED);
        }
        Region chevron = new Region();
        chevron.getStyleClass().addAll("icon", "icon-muted");
        HBox header = new HBox(8, title, summary, chevron);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("computed-header");

        Label origin = new Label(originText(found.origin()));
        origin.getStyleClass().addAll("muted", "computed-origin");
        HBox meta = new HBox(8, origin);
        meta.setAlignment(Pos.CENTER_LEFT);
        Label badge = badge(found);
        if (badge != null) {
            meta.getChildren().add(badge);
        }

        VBox details = details(row);
        if (dimmed) {
            details.getStyleClass().add(DIMMED);
        }
        Runnable render = () -> {
            boolean open = expanded.contains(key);
            details.setVisible(open);
            details.setManaged(open);
            chevron.getStyleClass().removeAll("icon-chevron-right", "icon-chevron-down");
            chevron.getStyleClass().add(open ? "icon-chevron-down" : "icon-chevron-right");
        };
        header.setOnMouseClicked(event -> {
            if (!expanded.remove(key)) {
                expanded.add(key);
            }
            render.run();
        });
        render.run();

        VBox box = new VBox(4, header, meta, details);
        box.getStyleClass().add("computed-row");
        return box;
    }

    private Label badge(InheritedRow found) {
        if (found.overridden()) {
            Label badge = new Label("overridden");
            badge.getStyleClass().add("computed-badge");
            Tooltip.install(badge, new Tooltip(overriddenText(found.overriddenBy())));
            return badge;
        }
        if (!found.row().enabled()) {
            Label badge = new Label("disabled");
            badge.getStyleClass().add("computed-badge");
            return badge;
        }
        return null;
    }

    private VBox details(ComputedVariable row) {
        VBox box = new VBox(6);
        box.getStyleClass().add("computed-details");
        registry.find(row.function()).ifPresentOrElse(function -> {
            box.getChildren().add(line("Function",
                    function.descriptor().group() + ": " + function.descriptor().label()));
            for (Parameter parameter : function.descriptor().parameters()) {
                String value = row.inputs().get(parameter.name());
                if (value != null) {
                    box.getChildren().add(line(parameter.label(), value));
                }
            }
        }, () -> box.getChildren().add(line("Function", row.function() + " (unavailable)")));
        return box;
    }

    private static VBox line(String label, String value) {
        Label name = new Label(label);
        name.getStyleClass().add("muted");
        Label text = new Label(value.isEmpty() ? "(empty)" : value);
        text.setWrapText(true);
        text.setMinWidth(0);
        return new VBox(1, name, text);
    }

    private static String key(InheritedRow found) {
        return found.origin().scope() + "|" + found.origin().ownerName() + "|" + found.row().name();
    }

    private static String originText(Origin origin) {
        return switch (origin.scope()) {
            case PROJECT -> "Project";
            case FOLDER -> origin.ownerName().isBlank() ? "Folder" : "Folder " + origin.ownerName();
            case REQUEST -> "This request";
        };
    }

    private static String overriddenText(Origin origin) {
        return "Overridden by " + switch (origin.scope()) {
            case PROJECT -> "the project";
            case FOLDER -> origin.ownerName().isBlank() ? "a folder" : "folder " + origin.ownerName();
            case REQUEST -> "this request";
        };
    }
}
