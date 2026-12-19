package io.github.itech_mm.apiro.ui.component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.service.history.HistoryItem;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.scenario.StepSummary;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;

@FxComponent("/views/components/history-row.fxml")
public class HistoryRowView {

    private static final DateTimeFormatter TODAY_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter OTHER_DAY_FORMAT = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss");

    @FXML
    @Root
    private HBox root;
    @FXML
    private CheckBox selectBox;
    @FXML
    private Label methodLabel;
    @FXML
    private Label nameLabel;
    @FXML
    private Label urlLabel;
    @FXML
    private Label originLabel;
    @FXML
    private Label mockLabel;
    @FXML
    private Label environmentLabel;
    @FXML
    private Label statusLabel;
    @FXML
    private Label durationLabel;
    @FXML
    private Label sizeLabel;
    @FXML
    private Label timeLabel;

    public HBox getRoot() {
        return root;
    }

    public Node selectionControl() {
        return selectBox;
    }

    public void setSelection(HistoryItem item, boolean selected, Consumer<Boolean> onToggle) {
        if (selectBox == null) {
            return;
        }
        selectBox.setOnAction(null);
        boolean selectable = item != null && !item.scenario() && !item.entryId().isBlank();
        selectBox.setVisible(selectable);
        selectBox.setDisable(!selectable);
        selectBox.setSelected(selectable && selected);
        if (selectable && onToggle != null) {
            selectBox.setOnAction(event -> onToggle.accept(selectBox.isSelected()));
        }
    }

    public void setItem(HistoryItem item) {
        methodLabel.getStyleClass().removeIf(style -> style.startsWith("method-") && !style.equals("method-text"));
        methodLabel.getStyleClass().remove("scenario-text");
        if (item.scenario()) {
            methodLabel.getStyleClass().add("scenario-text");
        } else {
            methodLabel.getStyleClass().add("method-" + item.method().toLowerCase(Locale.ROOT));
        }
        methodLabel.setText(item.method());
        nameLabel.setText(item.name().isBlank() ? (item.scenario() ? "Untitled scenario" : "Untitled request")
                : item.name());
        urlLabel.setText(item.detail());
        boolean viaMcp = RequestHistoryEntry.ORIGIN_MCP.equals(item.origin());
        if (originLabel != null) {
            originLabel.setVisible(viaMcp);
            originLabel.setManaged(viaMcp);
            originLabel.setTooltip(viaMcp ? new Tooltip("Triggered via MCP") : null);
        }
        boolean mocked = item.mocked();
        mockLabel.setVisible(mocked);
        mockLabel.setManaged(mocked);
        if (mocked && !item.mockRuleName().isBlank()) {
            mockLabel.setTooltip(new Tooltip("Mocked by " + item.mockRuleName()));
        } else {
            mockLabel.setTooltip(mocked ? new Tooltip("Mock environment") : null);
        }
        environmentLabel.setText(item.environmentName());
        statusLabel.getStyleClass().removeIf(style -> style.startsWith("status-") && !style.equals("status-text"));
        statusLabel.getStyleClass().add(styleFor(item));
        statusLabel.setText(statusText(item));
        durationLabel.setText(StepSummary.duration(item.durationMillis()));
        sizeLabel.setText(item.scenario() || !item.failure().isEmpty() ? "" : formatSize(item.sizeBytes()));
        timeLabel.setText(formatTime(item.sentAtMillis()));
    }

    private static String statusText(HistoryItem item) {
        if (item.scenario()) {
            return stateText(item.state());
        }
        if (!item.failure().isEmpty()) {
            return failureText(item.failure());
        }
        return item.status() > 0 ? String.valueOf(item.status()) : "—";
    }

    private static String stateText(String state) {
        if (state.isEmpty()) {
            return "—";
        }
        String lower = state.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String failureText(String failure) {
        try {
            return switch (FailureKind.valueOf(failure)) {
                case INVALID_REQUEST -> "Invalid request";
                case FILE_MISSING -> "File missing";
                case TIMEOUT -> "Timed out";
                case UNKNOWN_HOST -> "Unknown host";
                case CONNECTION -> "Connection failed";
                case TLS -> "TLS error";
                case BODY_TOO_LARGE -> "Response too large";
                case OTHER -> "Error";
            };
        } catch (IllegalArgumentException error) {
            return failure;
        }
    }

    private static String styleFor(HistoryItem item) {
        if (item.scenario()) {
            return switch (item.state()) {
                case "PASSED" -> "status-ok";
                case "CANCELLED" -> "status-redirect";
                case "FAILED", "INVALID" -> "status-error";
                default -> "status-info";
            };
        }
        int status = item.status();
        if (!item.failure().isEmpty()) {
            return "status-error";
        }
        if (status >= 200 && status < 300) {
            return "status-ok";
        }
        if (status >= 300 && status < 400) {
            return "status-redirect";
        }
        if (status >= 400) {
            return "status-error";
        }
        return "status-info";
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String formatTime(long millis) {
        ZonedDateTime when = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return (when.toLocalDate().equals(LocalDate.now()) ? TODAY_FORMAT : OTHER_DAY_FORMAT).format(when);
    }
}
