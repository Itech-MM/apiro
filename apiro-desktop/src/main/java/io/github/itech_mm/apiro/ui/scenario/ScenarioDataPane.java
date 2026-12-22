package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;

final class ScenarioDataPane extends ScrollPane {

    private record DelimiterOption(String label, String value) {
    }

    private record PreviewRow(int rowNumber, Map<String, String> values) {
    }

    private static final int PREVIEW_LIMIT = 50;
    private static final Duration SAVE_DELAY = Duration.millis(250);
    private static final List<DelimiterOption> DELIMITERS = List.of(
            new DelimiterOption("Comma (,)", ","),
            new DelimiterOption("Semicolon (;)", ";"),
            new DelimiterOption("Tab (\\t)", "\t"),
            new DelimiterOption("Pipe (|)", "|"));

    private final Consumer<List<Variable>> onVariablesChanged;
    private final Consumer<DatasetConfig> onDatasetChanged;

    private final PauseTransition varsSaveTimer = new PauseTransition(SAVE_DELAY);
    private final PauseTransition datasetSaveTimer = new PauseTransition(SAVE_DELAY);

    private final Label readOnlyBadge = new Label("Read-only while running");
    private final Label varsBadge = new Label("None");
    private final Button addVarButton = new Button("+ Add variable");
    private final Button clearVarsButton = new Button("Clear all");
    private final HBox varsHeaderRow = new HBox(8);
    private final VBox varsRowsBox = new VBox(6);
    private final Label varsEmptyLabel = new Label(
            "No scenario variables yet. Add key-value data to share across all steps in this scenario.");
    private final Label varsWarningLabel = new Label();
    private final Label varsHintLabel = new Label();
    private final List<VariableRow> varRows = new ArrayList<>();

    private final Label datasetBadge = new Label("Not attached");
    private final Button browseButton = new Button("Browse...");
    private final Button reloadButton = new Button("Reload");
    private final Button clearDatasetButton = new Button("Clear dataset");
    private final TextField fileField = new TextField();
    private final ComboBox<DelimiterOption> delimiterBox = new ComboBox<>(
            FXCollections.observableArrayList(DELIMITERS));
    private final TextField startRowField = new TextField();
    private final TextField endRowField = new TextField();
    private final CheckBox hasHeaderCheck = new CheckBox("First row is header");
    private final CheckBox stopOnFailureCheck = new CheckBox("Stop remaining rows on first failure");
    private final Label datasetStatusLabel = new Label();
    private final Label datasetHintLabel = new Label();
    private final TableView<PreviewRow> previewTable = new TableView<>();

    private String currentScenarioId;
    private List<Variable> lastCommittedVars = List.of();
    private DatasetConfig lastCommittedDataset;
    private List<String> datasetColumns = List.of();
    private boolean loading;
    private boolean readOnly;
    private boolean varsDirty;
    private boolean datasetDirty;

    ScenarioDataPane(Consumer<List<Variable>> onVariablesChanged, Consumer<DatasetConfig> onDatasetChanged) {
        this.onVariablesChanged = onVariablesChanged;
        this.onDatasetChanged = onDatasetChanged;

        getStyleClass().add("scenario-data-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);

        varsSaveTimer.setOnFinished(event -> commitVariables());
        datasetSaveTimer.setOnFinished(event -> commitDataset());

        VBox content = new VBox(14);
        content.getStyleClass().add("scenario-data-page");
        content.getChildren().addAll(buildIntro(), buildVariablesCard(), buildDatasetCard());
        setContent(content);

        wireDatasetEvents();
        updateReadOnlyUi();
    }

    void show(ScenarioItem scenario, boolean running) {
        if (scenario == null) {
            cancelTimers();
            currentScenarioId = null;
            lastCommittedVars = List.of();
            lastCommittedDataset = null;
            datasetColumns = List.of();
            loading = true;
            varRows.clear();
            varsRowsBox.getChildren().clear();
            fileField.clear();
            delimiterBox.setValue(DELIMITERS.get(0));
            startRowField.clear();
            endRowField.clear();
            hasHeaderCheck.setSelected(true);
            stopOnFailureCheck.setSelected(false);
            loading = false;
            readOnly = true;
            updateVariablesChrome();
            refreshPreview();
            updateReadOnlyUi();
            return;
        }

        boolean sameId = Objects.equals(currentScenarioId, scenario.id());
        List<Variable> nextVars = scenario.variables() == null ? List.of() : List.copyOf(scenario.variables());
        DatasetConfig nextDataset = scenario.dataset() != null && scenario.dataset().isConfigured()
                ? scenario.dataset()
                : null;

        readOnly = running;
        if (sameId && Objects.equals(nextVars, lastCommittedVars)
                && Objects.equals(nextDataset, lastCommittedDataset)) {
            updateReadOnlyUi();
            return;
        }

        cancelTimers();
        currentScenarioId = scenario.id();
        lastCommittedVars = nextVars;
        lastCommittedDataset = nextDataset;

        loading = true;
        rebuildVariableRows(nextVars);
        applyDatasetFields(nextDataset);
        loading = false;

        refreshPreview();
        updateVariablesChrome();
        updateReadOnlyUi();
    }

    void setReadOnly(boolean readOnly) {
        if (this.readOnly == readOnly) {
            return;
        }
        this.readOnly = readOnly;
        updateReadOnlyUi();
    }

    void updateDatasetColumns(List<String> columns) {
        datasetColumns = columns == null ? List.of() : List.copyOf(columns);
        updateVariablesChrome();
    }

    void flush() {
        if (varsDirty) {
            varsSaveTimer.stop();
            commitVariables();
        }
        if (datasetDirty) {
            datasetSaveTimer.stop();
            commitDataset();
        }
    }

    private HBox buildIntro() {
        VBox text = new VBox(3);
        Label title = new Label("Scenario Data");
        title.getStyleClass().add("scenario-data-title");
        Label order = new Label("Order: Environment  ->  Scenario variables  ->  Dataset row  ->  Extracted values");
        order.getStyleClass().add("scenario-data-order");
        order.setWrapText(true);
        text.getChildren().addAll(title, order);
        HBox.setHgrow(text, Priority.ALWAYS);

        readOnlyBadge.getStyleClass().add("scenario-data-readonly");
        readOnlyBadge.setVisible(false);
        readOnlyBadge.setManaged(false);

        HBox intro = new HBox(12, text, readOnlyBadge);
        intro.getStyleClass().add("scenario-data-intro");
        intro.setAlignment(Pos.CENTER_LEFT);
        return intro;
    }

    private VBox buildVariablesCard() {
        Label title = new Label("Scenario variables");
        title.getStyleClass().add("scenario-data-card-title");

        varsBadge.getStyleClass().add("scenario-data-badge");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearVarsButton.getStyleClass().add("link-button");
        clearVarsButton.setOnAction(event -> clearVariables());

        addVarButton.getStyleClass().add("scenario-data-action");
        addVarButton.setOnAction(event -> addVariableRow());

        HBox header = new HBox(8, title, varsBadge, spacer, clearVarsButton, addVarButton);
        header.setAlignment(Pos.CENTER_LEFT);

        Label subtitle = new Label("Manual defaults scoped only to this scenario. Reference them as ${name}.");
        subtitle.getStyleClass().add("scenario-data-hint");
        subtitle.setWrapText(true);

        Label colEnabled = new Label("On");
        colEnabled.setMinWidth(26);
        colEnabled.setPrefWidth(26);
        colEnabled.setAlignment(Pos.CENTER);
        colEnabled.getStyleClass().add("scenario-data-col-label");

        Label colName = new Label("Name");
        colName.setMinWidth(160);
        colName.setPrefWidth(220);
        colName.setMaxWidth(260);
        colName.getStyleClass().add("scenario-data-col-label");
        HBox.setHgrow(colName, Priority.SOMETIMES);

        Label colValue = new Label("Value");
        colValue.setMinWidth(0);
        colValue.setMaxWidth(Double.MAX_VALUE);
        colValue.getStyleClass().add("scenario-data-col-label");
        HBox.setHgrow(colValue, Priority.ALWAYS);

        Label colSecret = new Label("Secret");
        colSecret.setMinWidth(68);
        colSecret.setPrefWidth(68);
        colSecret.getStyleClass().add("scenario-data-col-label");

        Region colRemove = new Region();
        colRemove.setMinWidth(26);
        colRemove.setPrefWidth(26);

        varsHeaderRow.getChildren().setAll(colEnabled, colName, colValue, colSecret, colRemove);
        varsHeaderRow.setAlignment(Pos.CENTER_LEFT);
        varsHeaderRow.getStyleClass().add("scenario-data-header-row");

        varsEmptyLabel.getStyleClass().add("scenario-data-empty");
        varsEmptyLabel.setWrapText(true);

        varsWarningLabel.getStyleClass().add("scenario-data-warn");
        varsWarningLabel.setWrapText(true);
        varsWarningLabel.setVisible(false);
        varsWarningLabel.setManaged(false);

        varsHintLabel.getStyleClass().add("scenario-data-notice");
        varsHintLabel.setWrapText(true);
        varsHintLabel.setVisible(false);
        varsHintLabel.setManaged(false);

        VBox card = new VBox(8, header, subtitle, varsHeaderRow, varsRowsBox, varsEmptyLabel,
                varsWarningLabel, varsHintLabel);
        card.getStyleClass().add("scenario-data-card");
        return card;
    }

    private VBox buildDatasetCard() {
        Label title = new Label("Dataset (CSV / TSV)");
        title.getStyleClass().add("scenario-data-card-title");

        datasetBadge.getStyleClass().add("scenario-data-badge");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearDatasetButton.getStyleClass().add("link-button");
        clearDatasetButton.setOnAction(event -> clearDataset());

        reloadButton.getStyleClass().add("scenario-data-secondary");
        reloadButton.setOnAction(event -> {
            refreshPreview();
            if (!readOnly && datasetDirty) {
                datasetSaveTimer.stop();
                commitDataset();
            }
        });

        browseButton.getStyleClass().add("scenario-data-action");
        browseButton.setOnAction(event -> chooseFile());

        HBox header = new HBox(8, title, datasetBadge, spacer, clearDatasetButton, reloadButton, browseButton);
        header.setAlignment(Pos.CENTER_LEFT);

        Label subtitle = new Label(
                "Run this scenario once per row. Reference columns as ${columnName}, plus ${_row}, ${_index}, ${_total}.");
        subtitle.getStyleClass().add("scenario-data-hint");
        subtitle.setWrapText(true);

        fileField.setPromptText("Choose or paste a .csv or .tsv file path...");
        fileField.getStyleClass().add("kv-field");
        fileField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(fileField, Priority.ALWAYS);

        Label fileLabel = new Label("File");
        fileLabel.getStyleClass().add("scenario-data-field-label");
        fileLabel.setMinWidth(32);

        HBox fileRow = new HBox(8, fileLabel, fileField);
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
        delimiterBox.getStyleClass().add("bar-combo");
        delimiterBox.setPrefWidth(150);

        startRowField.setPromptText("1");
        startRowField.getStyleClass().add("kv-field");
        startRowField.setPrefWidth(76);

        endRowField.setPromptText("All");
        endRowField.getStyleClass().add("kv-field");
        endRowField.setPrefWidth(76);

        hasHeaderCheck.setSelected(true);

        FlowPane options = new FlowPane(14, 8);
        options.setAlignment(Pos.CENTER_LEFT);
        options.getChildren().addAll(
                inlineOption("Delimiter", delimiterBox),
                inlineOption("Start row", startRowField),
                inlineOption("End row", endRowField),
                hasHeaderCheck,
                stopOnFailureCheck);

        datasetStatusLabel.getStyleClass().add("scenario-data-hint");
        datasetStatusLabel.setWrapText(true);

        datasetHintLabel.getStyleClass().add("scenario-data-columns");
        datasetHintLabel.setWrapText(true);
        datasetHintLabel.setVisible(false);
        datasetHintLabel.setManaged(false);

        previewTable.getStyleClass().add("dataset-preview-table");
        previewTable.setMinHeight(220);
        previewTable.setPrefHeight(300);
        previewTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        previewTable.setPlaceholder(new Label("No dataset attached"));
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        VBox card = new VBox(10, header, subtitle, fileRow, options, datasetStatusLabel,
                datasetHintLabel, previewTable);
        card.getStyleClass().add("scenario-data-card");
        VBox.setVgrow(card, Priority.ALWAYS);
        return card;
    }

    private HBox inlineOption(String labelText, Node control) {
        Label label = new Label(labelText);
        label.getStyleClass().add("scenario-data-field-label");
        HBox box = new HBox(6, label, control);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void wireDatasetEvents() {
        fileField.textProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                refreshPreview();
                scheduleDatasetSave();
            }
        });
        fileField.setOnAction(event -> {
            if (!loading && !readOnly) {
                refreshPreview();
                datasetSaveTimer.stop();
                commitDataset();
            }
        });
        delimiterBox.valueProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                refreshPreview();
                commitDatasetNow();
            }
        });
        startRowField.textProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                refreshPreview();
                scheduleDatasetSave();
            }
        });
        endRowField.textProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                refreshPreview();
                scheduleDatasetSave();
            }
        });
        startRowField.setOnAction(event -> {
            if (!loading && !readOnly) {
                refreshPreview();
                datasetSaveTimer.stop();
                commitDataset();
            }
        });
        endRowField.setOnAction(event -> {
            if (!loading && !readOnly) {
                refreshPreview();
                datasetSaveTimer.stop();
                commitDataset();
            }
        });
        hasHeaderCheck.selectedProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                refreshPreview();
                commitDatasetNow();
            }
        });
        stopOnFailureCheck.selectedProperty().addListener((obs, oldV, newV) -> {
            if (!loading) {
                commitDatasetNow();
            }
        });
    }

    private void rebuildVariableRows(List<Variable> variables) {
        varRows.clear();
        varsRowsBox.getChildren().clear();
        for (Variable variable : variables) {
            VariableRow row = new VariableRow(variable);
            varRows.add(row);
            varsRowsBox.getChildren().add(row.root);
        }
    }

    private void addVariableRow() {
        if (readOnly || currentScenarioId == null) {
            return;
        }
        VariableRow row = new VariableRow(Variable.of("", ""));
        varRows.add(row);
        varsRowsBox.getChildren().add(row.root);
        row.setReadOnly(false);
        updateVariablesChrome();
        commitVariablesNow();
        row.key.requestFocus();
    }

    private void removeVariableRow(VariableRow row) {
        if (readOnly) {
            return;
        }
        varRows.remove(row);
        varsRowsBox.getChildren().remove(row.root);
        updateVariablesChrome();
        commitVariablesNow();
    }

    private void clearVariables() {
        if (readOnly || varRows.isEmpty()) {
            return;
        }
        varRows.clear();
        varsRowsBox.getChildren().clear();
        updateVariablesChrome();
        commitVariablesNow();
    }

    private void scheduleVariablesSave() {
        if (loading || readOnly || currentScenarioId == null) {
            return;
        }
        varsDirty = true;
        updateVariablesChrome();
        varsSaveTimer.playFromStart();
    }

    private void commitVariablesNow() {
        if (loading || readOnly || currentScenarioId == null) {
            return;
        }
        varsSaveTimer.stop();
        varsDirty = true;
        commitVariables();
    }

    private void commitVariables() {
        if (!varsDirty || currentScenarioId == null) {
            return;
        }
        varsDirty = false;
        List<Variable> next = collectVariables();
        if (Objects.equals(next, lastCommittedVars)) {
            updateVariablesChrome();
            return;
        }
        lastCommittedVars = next;
        updateVariablesChrome();
        onVariablesChanged.accept(next);
    }

    private List<Variable> collectVariables() {
        List<Variable> result = new ArrayList<>(varRows.size());
        for (VariableRow row : varRows) {
            result.add(row.toVariable());
        }
        return List.copyOf(result);
    }

    private void updateVariablesChrome() {
        boolean hasRows = !varRows.isEmpty();
        varsHeaderRow.setVisible(hasRows);
        varsHeaderRow.setManaged(hasRows);
        varsEmptyLabel.setVisible(!hasRows);
        varsEmptyLabel.setManaged(!hasRows);
        clearVarsButton.setVisible(hasRows && !readOnly);
        clearVarsButton.setManaged(hasRows && !readOnly);

        int total = varRows.size();
        int enabledCount = 0;
        Map<String, Integer> keyCounts = new LinkedHashMap<>();
        Set<String> overridden = new LinkedHashSet<>();
        Set<String> columnSet = new LinkedHashSet<>(datasetColumns);

        for (VariableRow row : varRows) {
            String k = row.key.getText().trim();
            if (row.enabled.isSelected()) {
                enabledCount++;
                if (!k.isEmpty()) {
                    keyCounts.merge(k, 1, Integer::sum);
                    if (columnSet.contains(k)) {
                        overridden.add(k);
                    }
                }
            }
        }

        if (total == 0) {
            varsBadge.setText("None");
            varsBadge.getStyleClass().remove("active");
        } else if (enabledCount == total) {
            varsBadge.setText(total + (total == 1 ? " variable" : " variables"));
            if (!varsBadge.getStyleClass().contains("active")) {
                varsBadge.getStyleClass().add("active");
            }
        } else {
            varsBadge.setText(enabledCount + " / " + total + " enabled");
            if (!varsBadge.getStyleClass().contains("active")) {
                varsBadge.getStyleClass().add("active");
            }
        }

        List<String> duplicates = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : keyCounts.entrySet()) {
            if (entry.getValue() > 1) {
                duplicates.add(entry.getKey());
            }
        }

        if (!duplicates.isEmpty()) {
            varsWarningLabel.setText("Duplicate variable name: " + String.join(", ", duplicates)
                    + " (the last enabled row wins).");
            varsWarningLabel.setVisible(true);
            varsWarningLabel.setManaged(true);
        } else {
            varsWarningLabel.setText("");
            varsWarningLabel.setVisible(false);
            varsWarningLabel.setManaged(false);
        }

        if (!overridden.isEmpty()) {
            varsHintLabel.setText("Dataset column override: " + String.join(", ", overridden)
                    + " will use each CSV/TSV row value during a run.");
            varsHintLabel.setVisible(true);
            varsHintLabel.setManaged(true);
        } else {
            varsHintLabel.setText("");
            varsHintLabel.setVisible(false);
            varsHintLabel.setManaged(false);
        }
    }

    private void applyDatasetFields(DatasetConfig dataset) {
        if (dataset == null || !dataset.isConfigured()) {
            fileField.clear();
            delimiterBox.setValue(DELIMITERS.get(0));
            startRowField.clear();
            endRowField.clear();
            hasHeaderCheck.setSelected(true);
            stopOnFailureCheck.setSelected(false);
        } else {
            fileField.setText(dataset.filePath());
            delimiterBox.setValue(optionFor(dataset.delimiter()));
            startRowField.setText(dataset.startRow() > 0 ? String.valueOf(dataset.startRow()) : "");
            endRowField.setText(dataset.endRow() > 0 ? String.valueOf(dataset.endRow()) : "");
            hasHeaderCheck.setSelected(dataset.hasHeader());
            stopOnFailureCheck.setSelected(dataset.stopOnFailure());
        }
    }

    private void chooseFile() {
        if (readOnly || currentScenarioId == null) {
            return;
        }
        Window owner = getScene() == null ? null : getScene().getWindow();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select CSV / TSV dataset");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV / TSV files", "*.csv", "*.tsv", "*.txt"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        String currentPath = fileField.getText().trim();
        if (!currentPath.isEmpty()) {
            try {
                Path parent = Path.of(currentPath).getParent();
                if (parent != null && Files.isDirectory(parent)) {
                    chooser.setInitialDirectory(parent.toFile());
                }
            } catch (InvalidPathException ignored) {
            }
        }
        File chosen = chooser.showOpenDialog(owner);
        if (chosen == null) {
            return;
        }
        String lower = chosen.getName().toLowerCase(Locale.ROOT);
        loading = true;
        fileField.setText(chosen.getAbsolutePath());
        if (lower.endsWith(".tsv") || lower.endsWith(".tab")) {
            delimiterBox.setValue(optionFor("\t"));
        } else if (lower.endsWith(".csv")) {
            delimiterBox.setValue(optionFor(","));
        }
        loading = false;
        refreshPreview();
        commitDatasetNow();
    }

    private void clearDataset() {
        if (readOnly || currentScenarioId == null) {
            return;
        }
        loading = true;
        applyDatasetFields(null);
        loading = false;
        refreshPreview();
        commitDatasetNow();
    }

    private void scheduleDatasetSave() {
        if (loading || readOnly || currentScenarioId == null) {
            return;
        }
        datasetDirty = true;
        datasetSaveTimer.playFromStart();
    }

    private void commitDatasetNow() {
        if (loading || readOnly || currentScenarioId == null) {
            return;
        }
        datasetSaveTimer.stop();
        datasetDirty = true;
        commitDataset();
    }

    private void commitDataset() {
        if (!datasetDirty || currentScenarioId == null) {
            return;
        }
        datasetDirty = false;
        DatasetConfig cfg = buildConfig();
        DatasetConfig normalized = cfg.isConfigured() ? cfg : null;
        if (Objects.equals(normalized, lastCommittedDataset)) {
            return;
        }
        lastCommittedDataset = normalized;
        onDatasetChanged.accept(normalized);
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
        previewTable.getColumns().clear();
        previewTable.getItems().clear();
        datasetStatusLabel.getStyleClass().removeAll("scenario-data-error", "scenario-data-hint", "scenario-data-ok");
        datasetBadge.getStyleClass().removeAll("active", "error");

        DatasetConfig cfg = buildConfig();
        clearDatasetButton.setVisible(cfg.isConfigured() && !readOnly);
        clearDatasetButton.setManaged(cfg.isConfigured() && !readOnly);

        if (!cfg.isConfigured()) {
            datasetColumns = List.of();
            datasetBadge.setText("Not attached");
            datasetStatusLabel.getStyleClass().add("scenario-data-hint");
            datasetStatusLabel.setText("Optional. Attach a CSV or TSV file to run this scenario once per row.");
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            previewTable.setPlaceholder(new Label("No dataset attached"));
            updateVariablesChrome();
            return;
        }

        if (cfg.startRow() > 0 && cfg.endRow() > 0 && cfg.startRow() > cfg.endRow()) {
            datasetColumns = List.of();
            datasetBadge.setText("Invalid range");
            datasetBadge.getStyleClass().add("error");
            datasetStatusLabel.getStyleClass().add("scenario-data-error");
            datasetStatusLabel.setText("Start row (" + cfg.startRow() + ") cannot be greater than end row ("
                    + cfg.endRow() + ").");
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            previewTable.setPlaceholder(new Label("Fix the start/end row range to preview rows"));
            updateVariablesChrome();
            return;
        }

        Path path;
        try {
            path = Path.of(cfg.filePath());
        } catch (InvalidPathException error) {
            datasetColumns = List.of();
            datasetBadge.setText("Invalid path");
            datasetBadge.getStyleClass().add("error");
            datasetStatusLabel.getStyleClass().add("scenario-data-error");
            datasetStatusLabel.setText("Invalid file path: " + cfg.filePath());
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            previewTable.setPlaceholder(new Label("Invalid file path"));
            updateVariablesChrome();
            return;
        }

        if (!Files.isRegularFile(path)) {
            datasetColumns = List.of();
            datasetBadge.setText("Missing file");
            datasetBadge.getStyleClass().add("error");
            datasetStatusLabel.getStyleClass().add("scenario-data-error");
            datasetStatusLabel.setText("File does not exist: " + cfg.filePath());
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            previewTable.setPlaceholder(new Label("Dataset file not found"));
            updateVariablesChrome();
            return;
        }

        try {
            CsvData.Table full = CsvData.read(path, new DatasetConfig(cfg.filePath(), cfg.delimiter(),
                    cfg.hasHeader(), 0, 0, cfg.stopOnFailure()));
            datasetColumns = List.copyOf(full.columns());
            CsvData.Table sliced = CsvData.slice(full, cfg.startRow(), cfg.endRow());

            if (sliced.columns().isEmpty() || sliced.rows().isEmpty()) {
                datasetBadge.setText("0 rows");
                datasetBadge.getStyleClass().add("error");
                datasetStatusLabel.getStyleClass().add("scenario-data-error");
                datasetStatusLabel.setText("Dataset has no data rows matching the selected range ("
                        + full.size() + " total rows).");
                showColumnHints(full.columns());
                previewTable.setPlaceholder(new Label("No rows match the selected range"));
                updateVariablesChrome();
                return;
            }

            TableColumn<PreviewRow, String> rowCol = new TableColumn<>("#");
            rowCol.setPrefWidth(48);
            rowCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(String.valueOf(data.getValue().rowNumber())));
            previewTable.getColumns().add(rowCol);

            for (String colName : sliced.columns()) {
                TableColumn<PreviewRow, String> col = new TableColumn<>(colName);
                col.setPrefWidth(140);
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

            String fileName = path.getFileName() == null ? cfg.filePath() : path.getFileName().toString();
            datasetBadge.setText(fileName + " · " + sliced.size() + (sliced.size() == 1 ? " row" : " rows"));
            datasetBadge.getStyleClass().add("active");

            datasetStatusLabel.getStyleClass().add("scenario-data-ok");
            String rangeNote = sliced.size() < full.size() ? " (from " + full.size() + " total)" : "";
            String previewNote = sliced.size() > PREVIEW_LIMIT ? ", previewing first " + PREVIEW_LIMIT : "";
            datasetStatusLabel.setText(sliced.columns().size() + " columns · " + sliced.size() + " rows"
                    + rangeNote + previewNote);
            showColumnHints(sliced.columns());
            updateVariablesChrome();
        } catch (IOException error) {
            datasetColumns = List.of();
            datasetBadge.setText("Read error");
            datasetBadge.getStyleClass().add("error");
            datasetStatusLabel.getStyleClass().add("scenario-data-error");
            datasetStatusLabel.setText("Could not read dataset: " + error.getMessage());
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            previewTable.setPlaceholder(new Label("Dataset file could not be read"));
            updateVariablesChrome();
        }
    }

    private void showColumnHints(List<String> columns) {
        List<String> names = CsvData.variableNames(columns);
        if (names.isEmpty()) {
            datasetHintLabel.setVisible(false);
            datasetHintLabel.setManaged(false);
            return;
        }
        StringBuilder sb = new StringBuilder("Use in steps:  ");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                sb.append("   ");
            }
            sb.append("${").append(names.get(i)).append("}");
        }
        datasetHintLabel.setText(sb.toString());
        datasetHintLabel.setVisible(true);
        datasetHintLabel.setManaged(true);
    }

    private void updateReadOnlyUi() {
        boolean disabled = readOnly || currentScenarioId == null;
        readOnlyBadge.setVisible(readOnly);
        readOnlyBadge.setManaged(readOnly);
        addVarButton.setDisable(disabled);
        clearVarsButton.setDisable(disabled);
        clearVarsButton.setVisible(!varRows.isEmpty() && !disabled);
        clearVarsButton.setManaged(!varRows.isEmpty() && !disabled);
        for (VariableRow row : varRows) {
            row.setReadOnly(disabled);
        }
        fileField.setDisable(disabled);
        browseButton.setDisable(disabled);
        delimiterBox.setDisable(disabled);
        startRowField.setDisable(disabled);
        endRowField.setDisable(disabled);
        hasHeaderCheck.setDisable(disabled);
        stopOnFailureCheck.setDisable(disabled);
        boolean configured = buildConfig().isConfigured();
        clearDatasetButton.setDisable(disabled);
        clearDatasetButton.setVisible(configured && !disabled);
        clearDatasetButton.setManaged(configured && !disabled);
        reloadButton.setDisable(currentScenarioId == null);
    }

    private void cancelTimers() {
        varsSaveTimer.stop();
        datasetSaveTimer.stop();
        varsDirty = false;
        datasetDirty = false;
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

    private final class VariableRow {
        final HBox root = new HBox(8);
        final CheckBox enabled = new CheckBox();
        final TextField key = new TextField();
        final VariableField plain = new VariableField();
        final PasswordField hidden = new PasswordField();
        final StackPane valueStack = new StackPane(plain, hidden);
        final CheckBox secret = new CheckBox("Secret");
        final Button remove = new Button();

        VariableRow(Variable variable) {
            root.setAlignment(Pos.CENTER_LEFT);
            root.getStyleClass().add("scenario-data-var-row");

            enabled.setSelected(variable.enabled());
            enabled.setMinWidth(26);
            enabled.setPrefWidth(26);
            enabled.setAlignment(Pos.CENTER);

            key.setText(variable.key());
            key.setPromptText("variableName");
            key.getStyleClass().add("kv-field");
            key.setMinWidth(160);
            key.setPrefWidth(220);
            key.setMaxWidth(260);
            HBox.setHgrow(key, Priority.SOMETIMES);

            String val = variable.value() == null ? "" : variable.value();
            plain.setText(val);
            plain.getStyleClass().add("kv-field");
            plain.setMaxWidth(Double.MAX_VALUE);

            hidden.setPromptText("value");
            hidden.getStyleClass().add("kv-field");
            hidden.setText(val);
            hidden.setMaxWidth(Double.MAX_VALUE);
            hidden.textProperty().bindBidirectional(plain.valueProperty());

            secret.setSelected(variable.secret());
            secret.setMinWidth(68);
            secret.setPrefWidth(68);

            plain.visibleProperty().bind(secret.selectedProperty().not());
            plain.managedProperty().bind(plain.visibleProperty());
            hidden.visibleProperty().bind(secret.selectedProperty());
            hidden.managedProperty().bind(hidden.visibleProperty());

            valueStack.setMinWidth(0);
            valueStack.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(valueStack, Priority.ALWAYS);

            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            remove.setMinWidth(26);
            remove.setPrefWidth(26);
            remove.setTooltip(new Tooltip("Remove variable"));
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            remove.setGraphic(icon);
            remove.setOnAction(event -> removeVariableRow(this));

            root.getChildren().addAll(enabled, key, valueStack, secret, remove);
            markDisabled(!enabled.isSelected());

            enabled.selectedProperty().addListener((obs, was, now) -> {
                markDisabled(!now);
                commitVariablesNow();
            });
            secret.selectedProperty().addListener((obs, was, now) -> commitVariablesNow());
            key.textProperty().addListener((obs, was, now) -> scheduleVariablesSave());
            plain.valueProperty().addListener((obs, was, now) -> scheduleVariablesSave());
            key.setOnAction(event -> commitVariablesNow());
            plain.setOnAction(event -> commitVariablesNow());
            hidden.setOnAction(event -> commitVariablesNow());
        }

        void setReadOnly(boolean disabled) {
            enabled.setDisable(disabled);
            key.setDisable(disabled);
            plain.setDisable(disabled);
            hidden.setDisable(disabled);
            secret.setDisable(disabled);
            remove.setDisable(disabled);
        }

        Variable toVariable() {
            return new Variable(key.getText().trim(), plain.getText(), enabled.isSelected(), secret.isSelected());
        }

        private void markDisabled(boolean disabled) {
            if (disabled) {
                if (!root.getStyleClass().contains("kv-disabled")) {
                    root.getStyleClass().add("kv-disabled");
                }
            } else {
                root.getStyleClass().remove("kv-disabled");
            }
        }
    }
}
