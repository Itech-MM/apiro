package io.github.itech_mm.apiro.ui.scenario;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

final class StepFloat extends VBox {

    static final double WIDTH = 400;
    static final double MIN_WIDTH = 280;
    private static final double MIN_DIAGRAM_WIDTH = 220;

    private final Node content;
    private final Label title = new Label("Step settings");

    StepFloat(Node content, Runnable onClose) {
        this.content = content;
        getStyleClass().add("step-float");
        setFillWidth(true);
        setPrefWidth(WIDTH);
        setMinWidth(MIN_WIDTH);
        setMaxWidth(Double.MAX_VALUE);
        setMinHeight(0);
        setMaxHeight(Double.MAX_VALUE);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);

        title.getStyleClass().add("step-float-title");
        title.setMinWidth(0);
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        Button close = new Button();
        close.setGraphic(icon);
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        close.setTooltip(new Tooltip("Close (Esc)"));
        close.setOnAction(event -> onClose.run());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, title, spacer, close);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(Region.USE_PREF_SIZE);
        head.getStyleClass().add("step-float-head");
        getChildren().add(head);

        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });
        setOpen(false);
    }

    static double targetWidth(double hostWidth) {
        return targetWidth(hostWidth, WIDTH);
    }

    static double targetWidth(double hostWidth, double preferredWidth) {
        double desired = Double.isNaN(preferredWidth) || Double.isInfinite(preferredWidth) || preferredWidth <= 0
                ? WIDTH
                : Math.max(MIN_WIDTH, preferredWidth);
        if (Double.isNaN(hostWidth) || Double.isInfinite(hostWidth) || hostWidth <= 0) {
            return desired;
        }
        return Math.min(desired, hostWidth);
    }

    static double dividerPosition(double hostWidth, double preferredWidth) {
        if (Double.isNaN(hostWidth) || Double.isInfinite(hostWidth) || hostWidth <= 0) {
            return 0.6;
        }
        double maxPanel = Math.max(Math.min(MIN_WIDTH, hostWidth * 0.5), hostWidth - MIN_DIAGRAM_WIDTH);
        double panel = Math.min(targetWidth(hostWidth, preferredWidth), maxPanel);
        double pos = 1.0 - (panel / hostWidth);
        return Math.max(0.25, Math.min(0.85, pos));
    }

    void setTitle(String text) {
        title.setText(text == null || text.isBlank() ? "Step settings" : text);
    }

    void attach() {
        if (!getChildren().contains(content)) {
            getChildren().add(content);
            VBox.setVgrow(content, Priority.ALWAYS);
        }
    }

    void detach() {
        getChildren().remove(content);
    }

    void setOpen(boolean open) {
        if (open) {
            attach();
        }
        setManaged(open);
        setVisible(open);
        if (open) {
            requestLayout();
            if (getParent() instanceof Region host) {
                host.requestLayout();
            }
        }
    }
}
