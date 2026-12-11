package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.DiffLine;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.HeaderDelta;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.LineKind;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.Result;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.SideCell;
import io.github.itech_mm.apiro.ui.component.ResponseDiff.SideRow;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Dialog comparing a pinned baseline ResponseData against the current ResponseData.
 */
public final class ResponseDiffDialog extends AbstractFxDialog {
    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private ResponseDiffDialog(Stage owner, ResponseData baseline, ResponseData current) {
        super(owner, 0);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        Result result = ResponseDiff.compare(baseline, current);

        HBox header = buildHeader(result);
        HBox summaryBar = buildSummaryBar(baseline, current, result);

        ToggleGroup modeGroup = new ToggleGroup();
        ToggleButton unifiedTab = new ToggleButton("Unified diff");
        unifiedTab.getStyleClass().add("resp-tab");
        unifiedTab.setToggleGroup(modeGroup);
        unifiedTab.setSelected(true);

        ToggleButton sideTab = new ToggleButton("Side by side");
        sideTab.getStyleClass().add("resp-tab");
        sideTab.setToggleGroup(modeGroup);

        CheckBox onlyChangesCheck = new CheckBox("Only changes");
        onlyChangesCheck.setSelected(false);

        Region modeSpacer = new Region();
        HBox.setHgrow(modeSpacer, Priority.ALWAYS);

        Button copyDiffButton = new Button("Copy diff");
        copyDiffButton.getStyleClass().add("resp-action-button");
        copyDiffButton.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(formatUnifiedText(result));
            Clipboard.getSystemClipboard().setContent(content);
            copyDiffButton.setText("Copied");
        });

        HBox toolbar = new HBox(8, unifiedTab, sideTab, modeSpacer, onlyChangesCheck, copyDiffButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        ListView<DiffLine> unifiedList = buildUnifiedList(result, onlyChangesCheck);
        VBox sideBySide = buildSideBySide(baseline, current, result, onlyChangesCheck);
        sideBySide.setVisible(false);
        sideBySide.setManaged(false);

        StackPane bodyViews = new StackPane(unifiedList, sideBySide);
        VBox.setVgrow(bodyViews, Priority.ALWAYS);

        modeGroup.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            if (newT == null) {
                modeGroup.selectToggle(oldT);
                return;
            }
            boolean isUnified = newT == unifiedTab;
            unifiedList.setVisible(isUnified);
            unifiedList.setManaged(isUnified);
            sideBySide.setVisible(!isUnified);
            sideBySide.setManaged(!isUnified);
        });

        VBox headersBox = buildHeaderChangesBox(result.headerChanges());

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> close());
        HBox buttons = new HBox(8, closeButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(10, summaryBar, headersBox, toolbar, bodyViews);
        content.getStyleClass().add("settings-content");
        VBox.setVgrow(content, Priority.ALWAYS);

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(920);
        shell.setMaxWidth(1040);
        shell.setPrefHeight(620);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                ResponseDiffDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                ResponseDiffDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                ResponseDiffDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
    }

    public static void show(Stage owner, ResponseData baseline, ResponseData current) {
        if (baseline == null || current == null) {
            return;
        }
        FxThread.call(() -> {
            ResponseDiffDialog dialog = new ResponseDiffDialog(owner, baseline, current);
            dialog.showAndWait();
            return null;
        });
    }

    private HBox buildHeader(Result result) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-mock");
        Label title = new Label("Response Diff");
        title.getStyleClass().add("settings-header-title");
        String subtitleText = result.hasChanges()
                ? String.format(Locale.ROOT, "+%d / -%d body lines", result.addedCount(), result.removedCount())
                : "No differences detected";
        Label subtitle = new Label(subtitleText);
        subtitle.getStyleClass().add("settings-header-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setFocusTraversable(false);
        close.setOnAction(event -> close());

        HBox header = new HBox(8, icon, title, subtitle, spacer, close);
        header.getStyleClass().add("settings-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setOnMousePressed(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                dragOffsetX = event.getScreenX() - window.getX();
                dragOffsetY = event.getScreenY() - window.getY();
            }
        });
        header.setOnMouseDragged(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                window.setX(event.getScreenX() - dragOffsetX);
                window.setY(event.getScreenY() - dragOffsetY);
            }
        });
        return header;
    }

    private static HBox buildSummaryBar(ResponseData baseline, ResponseData current, Result result) {
        Label baseLabel = new Label("Baseline: " + summary(baseline));
        baseLabel.getStyleClass().add("diff-summary-chip");
        Label currLabel = new Label("Current: " + summary(current));
        currLabel.getStyleClass().add("diff-summary-chip");
        String deltaText = String.format(Locale.ROOT, "Delta: %+d ms  \u00b7  %+d B",
                result.millisDelta(), result.bytesDelta());
        Label deltaLabel = new Label(deltaText);
        deltaLabel.getStyleClass().add("muted");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(10, baseLabel, currLabel, spacer, deltaLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static VBox buildHeaderChangesBox(List<HeaderDelta> changes) {
        VBox box = new VBox(4);
        if (changes.isEmpty()) {
            box.setVisible(false);
            box.setManaged(false);
            return box;
        }
        Label title = new Label("Header differences (" + changes.size() + ")");
        title.getStyleClass().add("section-title");
        box.getChildren().add(title);
        int shown = Math.min(changes.size(), 6);
        for (int i = 0; i < shown; i++) {
            HeaderDelta d = changes.get(i);
            String prefix = d.kind() == LineKind.ADDED ? "+ " : "- ";
            String val = d.kind() == LineKind.ADDED ? d.currentValue() : d.baselineValue();
            Label row = new Label(prefix + d.name() + ": " + val);
            row.getStyleClass().addAll("diff-header-line",
                    d.kind() == LineKind.ADDED ? "diff-line-added" : "diff-line-removed");
            row.setMaxWidth(Double.MAX_VALUE);
            box.getChildren().add(row);
        }
        if (changes.size() > shown) {
            Label more = new Label("... +" + (changes.size() - shown) + " more header change(s)");
            more.getStyleClass().add("muted");
            box.getChildren().add(more);
        }
        return box;
    }

    private static ListView<DiffLine> buildUnifiedList(Result result, CheckBox onlyChangesCheck) {
        ListView<DiffLine> list = new ListView<>();
        list.getStyleClass().add("diff-line-list");
        VBox.setVgrow(list, Priority.ALWAYS);

        Runnable populate = () -> {
            boolean onlyChanges = onlyChangesCheck.isSelected();
            List<DiffLine> items = onlyChanges
                    ? result.bodyLines().stream().filter(l -> l.kind() != LineKind.UNCHANGED).toList()
                    : result.bodyLines();
            list.getItems().setAll(items);
        };
        populate.run();
        onlyChangesCheck.selectedProperty().addListener((obs, oldV, newV) -> populate.run());

        list.setCellFactory(view -> new ListCell<>() {
            private final Label leftNum = new Label();
            private final Label rightNum = new Label();
            private final Label marker = new Label();
            private final Label code = new Label();
            private final HBox row = new HBox(6, leftNum, rightNum, marker, code);

            {
                leftNum.getStyleClass().add("diff-gutter-num");
                rightNum.getStyleClass().add("diff-gutter-num");
                marker.getStyleClass().add("diff-marker");
                code.getStyleClass().add("diff-code");
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("diff-row");
                HBox.setHgrow(code, Priority.ALWAYS);
            }

            @Override
            protected void updateItem(DiffLine item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("diff-cell-added", "diff-cell-removed");
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                leftNum.setText(item.baselineLine() > 0 ? Integer.toString(item.baselineLine()) : "");
                rightNum.setText(item.currentLine() > 0 ? Integer.toString(item.currentLine()) : "");
                switch (item.kind()) {
                    case ADDED -> {
                        marker.setText("+");
                        getStyleClass().add("diff-cell-added");
                    }
                    case REMOVED -> {
                        marker.setText("-");
                        getStyleClass().add("diff-cell-removed");
                    }
                    case UNCHANGED -> marker.setText(" ");
                }
                code.setText(item.text());
                setGraphic(row);
                setText(null);
            }
        });
        return list;
    }

    private static VBox buildSideBySide(ResponseData baseline, ResponseData current, Result result,
                                        CheckBox onlyChangesCheck) {
        Label leftTitle = new Label("Baseline (" + summary(baseline) + ")");
        leftTitle.getStyleClass().add("diff-side-col-title");
        leftTitle.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(leftTitle, Priority.ALWAYS);

        Region headerDivider = new Region();
        headerDivider.getStyleClass().add("diff-side-divider");

        Label rightTitle = new Label("Current (" + summary(current) + ")");
        rightTitle.getStyleClass().add("diff-side-col-title");
        rightTitle.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(rightTitle, Priority.ALWAYS);

        HBox colHeaders = new HBox(0, leftTitle, headerDivider, rightTitle);
        colHeaders.getStyleClass().add("diff-side-header");
        colHeaders.setAlignment(Pos.CENTER_LEFT);

        List<SideRow> allRows = ResponseDiff.sideBySideRows(result.bodyLines());
        ListView<SideRow> list = new ListView<>();
        list.getStyleClass().add("diff-side-list");
        VBox.setVgrow(list, Priority.ALWAYS);

        Runnable populate = () -> {
            boolean onlyChanges = onlyChangesCheck.isSelected();
            List<SideRow> items = onlyChanges
                    ? allRows.stream().filter(SideRow::isChanged).toList()
                    : allRows;
            list.getItems().setAll(items);
        };
        populate.run();
        onlyChangesCheck.selectedProperty().addListener((obs, oldV, newV) -> populate.run());

        list.setCellFactory(view -> new ListCell<>() {
            private final SidePane left = new SidePane();
            private final SidePane right = new SidePane();
            private final Region divider = new Region();
            private final HBox row = new HBox(0, left.box, divider, right.box);

            {
                divider.getStyleClass().add("diff-side-divider");
                HBox.setHgrow(left.box, Priority.ALWAYS);
                HBox.setHgrow(right.box, Priority.ALWAYS);
                left.box.setPrefWidth(0);
                left.box.setMinWidth(0);
                right.box.setPrefWidth(0);
                right.box.setMinWidth(0);
                row.setAlignment(Pos.CENTER_LEFT);
            }

            @Override
            protected void updateItem(SideRow item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                left.render(item.left());
                right.render(item.right());
                setGraphic(row);
                setText(null);
            }
        });

        VBox container = new VBox(0, colHeaders, list);
        container.getStyleClass().add("diff-side-shell");
        VBox.setVgrow(container, Priority.ALWAYS);
        return container;
    }

    private static final class SidePane {
        private final Label lineNum = new Label();
        private final Label marker = new Label();
        private final Label code = new Label();
        private final HBox box = new HBox(6, lineNum, marker, code);

        private SidePane() {
            lineNum.getStyleClass().add("diff-gutter-num");
            marker.getStyleClass().add("diff-side-marker");
            code.getStyleClass().add("diff-code");
            HBox.setHgrow(code, Priority.ALWAYS);
            code.setMinWidth(0);
            box.setAlignment(Pos.CENTER_LEFT);
            box.getStyleClass().add("diff-side-pane");
        }

        private void render(SideCell cell) {
            box.getStyleClass().removeAll("diff-side-added", "diff-side-removed", "diff-side-empty");
            marker.getStyleClass().removeAll("diff-side-marker-added", "diff-side-marker-removed");
            lineNum.setText(cell.lineNumber() > 0 ? Integer.toString(cell.lineNumber()) : "");
            code.setText(cell.text());
            switch (cell.kind()) {
                case ADDED -> {
                    marker.setText("+");
                    marker.getStyleClass().add("diff-side-marker-added");
                    box.getStyleClass().add("diff-side-added");
                }
                case REMOVED -> {
                    marker.setText("-");
                    marker.getStyleClass().add("diff-side-marker-removed");
                    box.getStyleClass().add("diff-side-removed");
                }
                case EMPTY -> {
                    marker.setText("");
                    box.getStyleClass().add("diff-side-empty");
                }
                case UNCHANGED -> marker.setText(" ");
            }
        }
    }

    private static String summary(ResponseData data) {
        return (data.status() + " " + data.statusText()).trim() + " \u00b7 " + data.totalMillis() + " ms";
    }

    private static String formatUnifiedText(Result result) {
        StringBuilder sb = new StringBuilder();
        for (HeaderDelta delta : result.headerChanges()) {
            sb.append(delta.kind() == LineKind.ADDED ? "+ " : "- ")
                    .append(delta.name()).append(": ")
                    .append(delta.kind() == LineKind.ADDED ? delta.currentValue() : delta.baselineValue())
                    .append('\n');
        }
        if (!result.headerChanges().isEmpty()) {
            sb.append('\n');
        }
        for (DiffLine line : result.bodyLines()) {
            char mark = switch (line.kind()) {
                case ADDED -> '+';
                case REMOVED -> '-';
                case UNCHANGED -> ' ';
            };
            sb.append(mark).append(' ').append(line.text()).append('\n');
        }
        return sb.toString();
    }
}
