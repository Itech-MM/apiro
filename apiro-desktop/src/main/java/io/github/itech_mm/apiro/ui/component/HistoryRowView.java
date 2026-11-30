package io.github.itech_mm.apiro.ui.component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.scenario.StepSummary;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

@FxComponent("/views/components/history-row.fxml")
public class HistoryRowView {

    private static final DateTimeFormatter TODAY_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final DateTimeFormatter OTHER_DAY_FORMAT = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss");

    @FXML
    @Root
    private HBox root;

    @FXML
    private Label methodLabel;

    @FXML
    private Label nameLabel;

    @FXML
    private Label urlLabel;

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

    public void setEntry(RequestHistoryEntry entry) {
        methodLabel.getStyleClass().removeIf(style -> style.startsWith("method-") && !style.equals("method-text"));
        methodLabel.getStyleClass().add("method-" + entry.method().toLowerCase(Locale.ROOT));
        methodLabel.setText(entry.method());
        nameLabel.setText(entry.requestName().isBlank() ? "Untitled request" : entry.requestName());
        urlLabel.setText(entry.urlTemplate());
        environmentLabel.setText(entry.environmentName());
        statusLabel.getStyleClass().removeIf(style -> style.startsWith("status-") && !style.equals("status-text"));
        statusLabel.getStyleClass().add(styleFor(entry));
        statusLabel.setText(statusText(entry));
        durationLabel.setText(StepSummary.duration(entry.durationMillis()));
        sizeLabel.setText(entry.failed() ? "" : formatSize(entry.sizeBytes()));
        timeLabel.setText(formatTime(entry.sentAtMillis()));
    }

    private static String statusText(RequestHistoryEntry entry) {
        if (entry.failed()) {
            return failureText(entry.failure());
        }
        return entry.status() > 0 ? String.valueOf(entry.status()) : "\u2014";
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

    private static String styleFor(RequestHistoryEntry entry) {
        int status = entry.status();
        if (entry.failed()) {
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
