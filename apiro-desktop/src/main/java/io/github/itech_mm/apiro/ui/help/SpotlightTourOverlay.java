package io.github.itech_mm.apiro.ui.help;

import java.util.List;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeType;

/**
 * Interactive spotlight walkthrough overlay that dims the main window while cutting out
 * a glowing highlight around live workspace landmarks and anchoring a step-by-step callout card.
 */
public final class SpotlightTourOverlay extends Pane {

    private static final double SPOTLIGHT_PAD = 4;
    private static final double CARD_WIDTH = 368;
    private static final double CARD_MARGIN = 16;

    public record TourStep(
            String title,
            String description,
            Supplier<List<Node>> targetsSupplier,
            Runnable beforeStep,
            String extraActionLabel,
            Runnable extraAction) {

        public static TourStep ofNode(String title, String description, Supplier<Node> targetSupplier) {
            return new TourStep(title, description,
                    () -> {
                        Node n = targetSupplier == null ? null : targetSupplier.get();
                        return n == null ? List.of() : List.of(n);
                    },
                    null, null, null);
        }

        public static TourStep ofNodes(String title, String description, Supplier<List<Node>> targetsSupplier) {
            return new TourStep(title, description, targetsSupplier, null, null, null);
        }
    }

    private final StackPane host;
    private final List<TourStep> steps;
    private final Runnable onFinish;

    private final Pane scrimHost = new Pane();
    private final Rectangle highlightRing = new Rectangle();
    private final VBox card = new VBox(10);
    private final Label stepBadge = new Label();
    private final Label titleLabel = new Label();
    private final Label bodyLabel = new Label();
    private final Button extraActionButton = new Button();
    private final Button backButton = new Button("Back");
    private final Button skipButton = new Button("Skip");
    private final Button nextButton = new Button("Next");

    private int index;

    private SpotlightTourOverlay(StackPane host, List<TourStep> steps, Runnable onFinish) {
        this.host = host;
        this.steps = List.copyOf(steps);
        this.onFinish = onFinish;

        getStyleClass().add("tour-overlay");
        setPickOnBounds(true);

        scrimHost.setMouseTransparent(false);
        scrimHost.setOnMouseClicked(event -> event.consume());

        highlightRing.getStyleClass().add("tour-spotlight-ring");
        highlightRing.setArcWidth(10);
        highlightRing.setArcHeight(10);
        highlightRing.setFill(Color.TRANSPARENT);
        highlightRing.setStrokeType(StrokeType.INSIDE);
        highlightRing.setMouseTransparent(true);

        stepBadge.getStyleClass().add("tour-step-badge");
        titleLabel.getStyleClass().add("tour-card-title");
        titleLabel.setWrapText(true);
        bodyLabel.getStyleClass().add("tour-card-body");
        bodyLabel.setWrapText(true);

        extraActionButton.getStyleClass().add("tour-btn-secondary");
        extraActionButton.setVisible(false);
        extraActionButton.setManaged(false);

        skipButton.getStyleClass().add("tour-btn-ghost");
        skipButton.setFocusTraversable(false);
        skipButton.setOnAction(event -> dismiss());

        backButton.getStyleClass().add("tour-btn-secondary");
        backButton.setFocusTraversable(false);
        backButton.setOnAction(event -> goTo(index - 1));

        nextButton.getStyleClass().add("tour-btn-primary");
        nextButton.setFocusTraversable(false);
        nextButton.setOnAction(event -> {
            if (index >= this.steps.size() - 1) {
                dismiss();
            } else {
                goTo(index + 1);
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, skipButton, spacer, backButton, nextButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        card.getStyleClass().add("tour-card");
        card.setPrefWidth(CARD_WIDTH);
        card.setMaxWidth(CARD_WIDTH);
        card.getChildren().addAll(stepBadge, titleLabel, bodyLabel, extraActionButton, footer);

        getChildren().addAll(scrimHost, highlightRing, card);

        widthProperty().addListener((obs, o, n) -> reposition());
        heightProperty().addListener((obs, o, n) -> reposition());

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                dismiss();
                event.consume();
            } else if (event.getCode() == KeyCode.RIGHT || event.getCode() == KeyCode.ENTER) {
                if (index >= this.steps.size() - 1) {
                    dismiss();
                } else {
                    goTo(index + 1);
                }
                event.consume();
            } else if (event.getCode() == KeyCode.LEFT && index > 0) {
                goTo(index - 1);
                event.consume();
            }
        });
    }

    public static void start(StackPane host, List<TourStep> steps, Runnable onFinish) {
        if (host == null || steps == null || steps.isEmpty()) {
            return;
        }
        host.getChildren().removeIf(node -> node instanceof SpotlightTourOverlay);
        SpotlightTourOverlay overlay = new SpotlightTourOverlay(host, steps, onFinish);
        host.getChildren().add(overlay);
        overlay.goTo(0);
        Platform.runLater(overlay::requestFocus);
    }

    private void goTo(int nextIndex) {
        if (nextIndex < 0 || nextIndex >= steps.size()) {
            return;
        }
        index = nextIndex;
        TourStep step = steps.get(index);
        if (step.beforeStep() != null) {
            step.beforeStep().run();
        }
        stepBadge.setText("STEP " + (index + 1) + " OF " + steps.size());
        titleLabel.setText(step.title());
        bodyLabel.setText(step.description());
        backButton.setDisable(index == 0);
        nextButton.setText(index == steps.size() - 1 ? "Finish" : "Next");

        boolean hasExtra = step.extraActionLabel() != null && !step.extraActionLabel().isBlank()
                && step.extraAction() != null;
        extraActionButton.setVisible(hasExtra);
        extraActionButton.setManaged(hasExtra);
        if (hasExtra) {
            extraActionButton.setText(step.extraActionLabel());
            extraActionButton.setOnAction(event -> {
                step.extraAction().run();
                Platform.runLater(this::reposition);
            });
        }
        Platform.runLater(this::reposition);
    }

    private void reposition() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        TourStep step = steps.get(index);
        List<Node> targets = step.targetsSupplier() == null ? List.of() : step.targetsSupplier().get();
        Bounds hole = resolveUnionBounds(targets);

        Rectangle backdrop = new Rectangle(0, 0, w, h);
        Shape scrim;
        if (hole != null) {
            double pad = (hole.getWidth() > w * 0.7 && hole.getHeight() > h * 0.7) ? 0 : SPOTLIGHT_PAD;
            double hx = clamp(Math.floor(hole.getMinX() - pad), 2, Math.max(2, w - 24));
            double hy = clamp(Math.floor(hole.getMinY() - pad), 2, Math.max(2, h - 24));
            double rx = clamp(Math.ceil(hole.getMaxX() + pad), hx + 20, w - 2);
            double ry = clamp(Math.ceil(hole.getMaxY() + pad), hy + 20, h - 2);
            double hw = rx - hx;
            double hh = ry - hy;

            Rectangle cutout = new Rectangle(hx, hy, hw, hh);
            cutout.setArcWidth(10);
            cutout.setArcHeight(10);
            scrim = Shape.subtract(backdrop, cutout);

            highlightRing.setVisible(true);
            highlightRing.setX(hx);
            highlightRing.setY(hy);
            highlightRing.setWidth(hw);
            highlightRing.setHeight(hh);
            placeCardNear(hx, hy, hw, hh, w, h);
        } else {
            scrim = backdrop;
            highlightRing.setVisible(false);
            card.applyCss();
            card.autosize();
            double cw = card.prefWidth(-1);
            double ch = card.prefHeight(cw);
            card.relocate((w - cw) / 2.0, (h - ch) / 2.0);
        }
        scrim.getStyleClass().add("tour-scrim");
        scrimHost.getChildren().setAll(scrim);
    }

    private Bounds resolveUnionBounds(List<Node> targets) {
        if (targets == null || targets.isEmpty() || getScene() == null) {
            return null;
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        boolean found = false;
        for (Node target : targets) {
            if (target == null || !target.isVisible() || !target.isManaged() || target.getScene() == null) {
                continue;
            }
            Bounds sceneBounds = target.localToScene(target.getBoundsInLocal());
            if (sceneBounds == null || sceneBounds.getWidth() <= 1 || sceneBounds.getHeight() <= 1) {
                continue;
            }
            Bounds local = sceneToLocal(sceneBounds);
            if (local == null) {
                continue;
            }
            minX = Math.min(minX, local.getMinX());
            minY = Math.min(minY, local.getMinY());
            maxX = Math.max(maxX, local.getMaxX());
            maxY = Math.max(maxY, local.getMaxY());
            found = true;
        }
        return found ? new BoundingBox(minX, minY, maxX - minX, maxY - minY) : null;
    }

    private void placeCardNear(double hx, double hy, double hw, double hh, double w, double h) {
        card.applyCss();
        card.autosize();
        double cw = Math.max(CARD_WIDTH, card.prefWidth(-1));
        double ch = Math.max(165, card.prefHeight(cw));

        double cx;
        double cy;
        if (hy + hh + CARD_MARGIN + ch <= h - CARD_MARGIN && hh < h * 0.45) {
            cx = clamp(hx + (hw - cw) / 2.0, CARD_MARGIN, Math.max(CARD_MARGIN, w - cw - CARD_MARGIN));
            cy = hy + hh + CARD_MARGIN;
        } else if (hx + hw + CARD_MARGIN + cw <= w - CARD_MARGIN) {
            cx = hx + hw + CARD_MARGIN;
            cy = clamp(hy, CARD_MARGIN, Math.max(CARD_MARGIN, h - ch - CARD_MARGIN));
        } else if (hx - CARD_MARGIN - cw >= CARD_MARGIN) {
            cx = hx - CARD_MARGIN - cw;
            cy = clamp(hy, CARD_MARGIN, Math.max(CARD_MARGIN, h - ch - CARD_MARGIN));
        } else if (hy - CARD_MARGIN - ch >= CARD_MARGIN) {
            cx = clamp(hx + (hw - cw) / 2.0, CARD_MARGIN, Math.max(CARD_MARGIN, w - cw - CARD_MARGIN));
            cy = hy - CARD_MARGIN - ch;
        } else {
            cx = (w - cw) / 2.0;
            cy = (h - ch) / 2.0;
        }
        card.relocate(cx, cy);
    }

    private void dismiss() {
        host.getChildren().remove(this);
        if (onFinish != null) {
            onFinish.run();
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
