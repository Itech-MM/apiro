package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

final class DatasetDialog extends AbstractFxDialog {

    private record DelimiterOption(String label, String value) {
    }

    private record PreviewRow(int rowNumber, Map<String, String> values) {
    }

    private static final int PREVIEW_LIMIT = 50;
    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";
    private static final List<DelimiterOption> DELIMITERS = List.of(
            new DelimiterOption("Comma (,)", ","),
            new DelimiterOption("Semicolon (;)", ";"),
            new DelimiterOption("Tab (\\t)", "\t"),
            new DelimiterOption("Pipe (|)", "|"));

    private final TextField fileField = new TextField();
    private final ComboBox<DelimiterOption> delimiterBox = new ComboBox<>(
            FXCollections.observableArrayList(DELIMITERS));
    private final CheckBox hasHeaderCheck = new CheckBox("First row is header");
    private final TextField startRowField = new TextField();
    private final TextField endRowField = new TextField();
    private final CheckBox stopOnFailureCheck = new CheckBox("Stop remaining rows on first failure");
    private final Label statusLabel = new Label();
    private final TableView<PreviewRow> previewTable = new TableView<>();
    private final Button saveButton = new Button("Save");
    private final Button clearButton = new Button("Clear dataset");
    private final Consumer<DatasetConfig> onApply;
    private double dragOffsetX;
    private double dragOffsetY;
    private boolean loading = true;

    private DatasetDialog(Stage owner, DatasetConfig current, Consumer<DatasetConfig> onApply) {
        super(owner, 0);
        this.onApply = onApply;
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        HBox header = buildHeader();

        Label subtitle = new Label(
                "Run steps once per CSV row. Reference columns as ${columnName}, plus ${_row}, ${_index}, ${_total}.");
        subtitle.getStyleClass().add("settings-page-hint");
        subtitle.setWrapText(true);

        fileField.setPromptText("Select a .csv or .tsv file...");
        HBox.setHgrow(fileField, Priority.ALWAYS);
        Button browse = new Button("Browse...");
        browse.getStyleClass().add("settings-browse-button");
        browse.setOnAction(event -> chooseFile(owner));
        HBox fileRow = new HBox(8, fileField, browse);
        fileRow.setAlignment(Pos.CENTER_LEFT);

        delimiterBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(DelimiterOption option) {
                return option == null ? "" : option.label();
            }

            @Override
            public DelimiterOption fromString(String string) {
                return null;
            }
        });
        delimiterBox.setPrefWidth(160);

        startRowField.setPromptText("1");
        startRowField.setPrefWidth(95);
        endRowField.setPromptText("All");
        endRowField.setPrefWidth(95);

        HBox optionsRow = new HBox(12,
                group("Delimiter", delimiterBox),
                group("Start row", startRowField),
                group("End row", endRowField));
        optionsRow.setAlignment(Pos.BOTTOM_LEFT);

        HBox checksRow = new HBox(18, hasHeaderCheck, stopOnFailureCheck);
        checksRow.setAlignment(Pos.CENTER_LEFT);

        statusLabel.setWrapText(true);
        statusLabel.getStyleClass().add("settings-page-hint");

        previewTable.setPlaceholder(new Label("Choose a CSV file to preview columns and rows"));
        previewTable.setPrefHeight(220);
        previewTable.setMinHeight(180);
        previewTable.getStyleClass().add("dataset-preview-table");

        DatasetConfig seed = current == null ? DatasetConfig.ofFile("") : current;
        fileField.setText(seed.filePath());
        delimiterBox.setValue(optionFor(seed.delimiter()));
        hasHeaderCheck.setSelected(seed.hasHeader());
        startRowField.setText(seed.startRow() > 0 ? String.valueOf(seed.startRow()) : "");
        endRowField.setText(seed.endRow() > 0 ? String.valueOf(seed.endRow()) : "");
        stopOnFailureCheck.setSelected(seed.stopOnFailure());
        clearButton.setVisible(current != null && current.isConfigured());
        clearButton.setManaged(current != null && current.isConfigured());
        loading = false;

        fileField.textProperty().addListener((obs, oldV, newV) -> refreshPreview());
        delimiterBox.valueProperty().addListener((obs, oldV, newV) -> refreshPreview());
        hasHeaderCheck.selectedProperty().addListener((obs, oldV, newV) -> refreshPreview());
        startRowField.textProperty().addListener((obs, oldV, newV) -> {
            if (!newV.matches("\\d*")) {
                startRowField.setText(oldV);
                return;
            }
            refreshPreview();
        });
        endRowField.textProperty().addListener((obs, oldV, newV) -> {
            if (!newV.matches("\\d*")) {
                endRowField.setText(oldV);
                return;
            }
            refreshPreview();
        });

        clearButton.getStyleClass().add("dialog-close-button");
        clearButton.setOnAction(event -> {
            this.onApply.accept(null);
            close();
        });

        saveButton.getStyleClass().add("dialog-action-button");
        saveButton.setOnAction(event -> applyAndClose());

        Button cancelButton = new Button("Cancel");
        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> close());

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, clearButton, footerSpacer, cancelButton, saveButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(14,
                subtitle,
                group("CSV file", fileRow),
                optionsRow,
                checksRow,
                statusLabel,
                previewTable);
        content.getStyleClass().add("settings-content");
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(720);
        shell.setMaxWidth(780);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                DatasetDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                DatasetDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                DatasetDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
        refreshPreview();
    }

    static void show(Window owner, DatasetConfig current, Consumer<DatasetConfig> onApply) {
        Stage stage = owner instanceof Stage s ? s : null;
        FxThread.call(() -> {
            DatasetDialog dialog = new DatasetDialog(stage, current, onApply);
            dialog.showAndWait();
            return null;
        });
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-settings");
        Label title = new Label("Scenario Dataset");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("CSV");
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

    private void chooseFile(Stage owner) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select CSV dataset");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV / TSV files", "*.csv", "*.tsv", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        String currentPath = fileField.getText().trim();
        if (!currentPath.isEmpty()) {
            try {
                Path p = Path.of(currentPath).getParent();
                if (p != null && Files.isDirectory(p)) {
                    chooser.setInitialDirectory(p.toFile());
                }
            } catch (InvalidPathException ignored) {
            }
        }
        File chosen = chooser.showOpenDialog(owner);
        if (chosen != null) {
            fileField.setText(chosen.getAbsolutePath());
        }
    }

    private DatasetConfig buildConfig() {
        DelimiterOption delim = delimiterBox.getValue();
        return new DatasetConfig(
                fileField.getText(),
                delim == null ? "," : delim.value(),
                hasHeaderCheck.isSelected(),
                parsePositiveInt(startRowField.getText()),
                parsePositiveInt(endRowField.getText()),
                stopOnFailureCheck.isSelected());
    }

    private void refreshPreview() {
        if (loading) {
            return;
        }
        previewTable.getColumns().clear();
        previewTable.getItems().clear();
        statusLabel.getStyleClass().removeAll("settings-error", "settings-page-hint");
        DatasetConfig cfg = buildConfig();
        if (!cfg.isConfigured()) {
            statusLabel.getStyleClass().add("settings-page-hint");
            statusLabel.setText("No CSV file selected. Saving clears dataset configuration.");
            saveButton.setDisable(false);
            return;
        }
        Path path;
        try {
            path = Path.of(cfg.filePath());
        } catch (InvalidPathException error) {
            statusLabel.getStyleClass().add("settings-error");
            statusLabel.setText("Invalid file path: " + cfg.filePath());
            saveButton.setDisable(true);
            return;
        }
        if (!Files.isRegularFile(path)) {
            statusLabel.getStyleClass().add("settings-error");
            statusLabel.setText("File does not exist: " + cfg.filePath());
            saveButton.setDisable(true);
            return;
        }
        try {
            CsvData.Table full = CsvData.read(path, new DatasetConfig(cfg.filePath(), cfg.delimiter(),
                    cfg.hasHeader(), 0, 0, cfg.stopOnFailure()));
            CsvData.Table sliced = CsvData.slice(full, cfg.startRow(), cfg.endRow());
            if (sliced.columns().isEmpty() || sliced.rows().isEmpty()) {
                statusLabel.getStyleClass().add("settings-error");
                statusLabel.setText("CSV has no data rows matching the selected range (" + full.size() + " total rows).");
                saveButton.setDisable(false);
                return;
            }
            TableColumn<PreviewRow, String> rowCol = new TableColumn<>("#");
            rowCol.setPrefWidth(46);
            rowCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(String.valueOf(data.getValue().rowNumber())));
            previewTable.getColumns().add(rowCol);
            for (String colName : sliced.columns()) {
                TableColumn<PreviewRow, String> col = new TableColumn<>(colName);
                col.setPrefWidth(130);
                col.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                        data.getValue().values().getOrDefault(colName, "")));
                previewTable.getColumns().add(col);
            }
            int firstNumber = cfg.startRow() > 0 ? cfg.startRow() : 1;
            int limit = Math.min(PREVIEW_LIMIT, sliced.rows().size());
            List<PreviewRow> rows = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) {
                rows.add(new PreviewRow(firstNumber + i, sliced.rows().get(i)));
            }
            previewTable.setItems(FXCollections.observableArrayList(rows));
            statusLabel.getStyleClass().add("settings-page-hint");
            String rangeNote = sliced.size() < full.size() ? " (from " + full.size() + " total)" : "";
            String previewNote = sliced.size() > PREVIEW_LIMIT ? ", showing first " + PREVIEW_LIMIT : "";
            statusLabel.setText(sliced.columns().size() + " columns · " + sliced.size() + " rows" + rangeNote
                    + previewNote);
            saveButton.setDisable(false);
        } catch (IOException error) {
            statusLabel.getStyleClass().add("settings-error");
            statusLabel.setText("Could not read CSV: " + error.getMessage());
            saveButton.setDisable(true);
        }
    }

    private void applyAndClose() {
        DatasetConfig cfg = buildConfig();
        onApply.accept(cfg.isConfigured() ? cfg : null);
        close();
    }

    private static DelimiterOption optionFor(String value) {
        String normalized = value == null || value.isEmpty() ? "," : value;
        for (DelimiterOption option : DELIMITERS) {
            if (option.value().equals(normalized) || ("\\t".equals(normalized) && "\t".equals(option.value()))) {
                return option;
            }
        }
        return DELIMITERS.get(0);
    }

    private static int parsePositiveInt(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(text.trim()));
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static VBox group(String title, Node field) {
        Label label = new Label(title);
        label.getStyleClass().add("settings-field-label");
        return new VBox(4, label, field);
    }
}
