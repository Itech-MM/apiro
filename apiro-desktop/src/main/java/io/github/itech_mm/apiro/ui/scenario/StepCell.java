package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.scenario.RunLog;
import io.github.itech_mm.apiro.service.scenario.StepResult;
import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

final class StepCell extends ListCell<Step> {

    static final DataFormat STEP = new DataFormat("application/x-apiro-step");

    interface Support {

        Optional<RequestItem> request(String requestId);

        StepResult.State state(String stepId);

        long millis(String stepId);

        int status(String stepId);

        String detail(String stepId);

        void move(String stepId, int index);

        void moveTo(String stepId, double x, double y);

        void autoArrange();

        void remove(String stepId);

        List<Step> steps();

        String takenEdgeId(String stepId);

        void addBranch(String fromStepId, String toStepId);

        void updateEdge(Edge edge);

        void removeEdge(String edgeId);

        void moveEdge(String fromStepId, String edgeId, int targetRelativeIndex);

        boolean canBranch(String fromStepId, String toStepId);

        boolean isLoopTarget(String fromStepId, String toStepId);

        int passCount(String stepId);

        int edgeTakenCount(String edgeId);
    }

    private final Support support;
    private final Label dot = new Label();
    private final Label number = new Label();
    private final Label badge = new Label();
    private final Label name = new Label();
    private final Label time = new Label();
    private final HBox row = new HBox(8);
    private final ContextMenu menu = new ContextMenu();
    private final Menu branchMenu = new Menu("Add branch to");

    StepCell(Support support) {
        this.support = support;
        dot.getStyleClass().add("step-dot");
        number.getStyleClass().add("muted");
        number.setMinWidth(22);
        time.getStyleClass().add("muted");
        name.setMaxWidth(Double.MAX_VALUE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 6, 4, 6));
        row.getChildren().addAll(dot, number, badge, name, spacer, time);

        MenuItem up = new MenuItem("Move up");
        up.setOnAction(event -> {
            if (getItem() != null) {
                support.move(getItem().id(), getIndex() - 1);
            }
        });
        MenuItem down = new MenuItem("Move down");
        down.setOnAction(event -> {
            if (getItem() != null) {
                support.move(getItem().id(), getIndex() + 1);
            }
        });
        MenuItem remove = new MenuItem("Remove step");
        remove.setOnAction(event -> {
            if (getItem() != null) {
                support.remove(getItem().id());
            }
        });
        menu.getItems().addAll(branchMenu, up, down, remove);
        menu.setOnShowing(event -> populateBranchMenu());

        setOnDragDetected(event -> {
            if (getItem() == null) {
                return;
            }
            Dragboard board = startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.put(STEP, getItem().id());
            board.setContent(content);
            event.consume();
        });
        setOnDragOver(event -> {
            if (getItem() != null && event.getDragboard().hasContent(STEP)) {
                event.acceptTransferModes(TransferMode.MOVE);
                event.consume();
            }
        });
        setOnDragDropped(event -> {
            Dragboard board = event.getDragboard();
            if (getItem() != null && board.hasContent(STEP)) {
                support.move((String) board.getContent(STEP), getIndex());
                event.setDropCompleted(true);
                event.consume();
            }
        });
    }

    private void populateBranchMenu() {
        branchMenu.getItems().clear();
        Step current = getItem();
        if (current == null) {
            return;
        }
        if (current.isEnd()) {
            branchMenu.setDisable(true);
            return;
        }
        List<Step> all = support.steps();
        for (int i = 0; i < all.size(); i++) {
            Step target = all.get(i);
            String title = RunLog.label(target);
            boolean self = target.id().equals(current.id());
            boolean loop = self || support.isLoopTarget(current.id(), target.id());
            boolean allowed = support.canBranch(current.id(), target.id());
            String suffix = self ? " (self loop)" : loop ? " (loop)" : "";
            MenuItem item = new MenuItem((i + 1) + ". " + title + suffix);
            item.setDisable(!allowed);
            item.setOnAction(e -> support.addBranch(current.id(), target.id()));
            branchMenu.getItems().add(item);
        }
        branchMenu.setDisable(branchMenu.getItems().isEmpty());
    }

    @Override
    protected void updateItem(Step step, boolean empty) {
        super.updateItem(step, empty);
        if (empty || step == null) {
            setGraphic(null);
            setContextMenu(null);
            return;
        }
        Optional<RequestItem> request = step.isEnd() ? Optional.empty() : support.request(step.requestId());
        number.setText((getIndex() + 1) + ".");
        badge.getStyleClass().removeIf(style -> style.startsWith("method-") || style.startsWith("end-badge"));
        badge.getStyleClass().add("method-badge");
        name.getStyleClass().remove("step-missing");
        if (step.isEnd()) {
            boolean pass = step.endOutcome() == Step.EndOutcome.PASS;
            badge.setText(pass ? "END PASS" : "END FAIL");
            badge.getStyleClass().add(pass ? "end-badge-pass" : "end-badge-fail");
            name.setText(RunLog.label(step));
        } else if (request.isPresent()) {
            badge.setText(request.get().method().name());
            badge.getStyleClass().add("method-" + request.get().method().name().toLowerCase());
            name.setText(step.name().isBlank() ? request.get().name() : step.name());
        } else {
            badge.setText("?");
            name.setText("Missing request");
            name.getStyleClass().add("step-missing");
        }
        dot.getStyleClass().removeIf(style -> style.startsWith("state-"));
        StepResult.State state = support.state(step.id());
        if (state != null) {
            dot.getStyleClass().add("state-" + state.name().toLowerCase());
        }
        long millis = support.millis(step.id());
        int passes = support.passCount(step.id());
        String duration = millis <= 0 ? "" : millis < 1000 ? millis + " ms" : String.format("%.1f s", millis / 1000.0);
        String passPrefix = passes > 1 ? passes + "x" + (duration.isEmpty() ? "" : "  ") : "";
        time.setText(passPrefix + duration);
        setContextMenu(menu);
        setGraphic(row);
    }
}
