package io.github.itech_mm.apiro.ui.page.history;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.scenario.HistoryScenarioBuilder;
import io.github.itech_mm.apiro.service.scenario.HistoryScenarioBuilder.DataBinding;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class CreateScenarioFromHistoryDialog extends AbstractFxDialog {

    public record Outcome(ScenarioItem scenario, boolean openAfterSave) {
    }

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private double dragOffsetX;
    private double dragOffsetY;

    private final Project project;
    private final Map<String, HistoryPayload> payloads;
    private final List<RequestHistoryEntry> entries;
    private final TextField nameField = new TextField();
    private final VBox stepsBox = new VBox(6);
    private final VBox extractorsBox = new VBox(6);
    private final CheckBox statusAssertionsBox = new CheckBox("Include status assertions (STATUS == recorded code)");
    private final CheckBox openAfterBox = new CheckBox("Open scenario in Workspace after saving");
    private final Label errorLabel = new Label();
    private final List<ExtractorChoice> extractorChoices = new ArrayList<>();
    private HistoryScenarioBuilder.Result currentResult;

    private CreateScenarioFromHistoryDialog(Stage owner, Project project, List<RequestHistoryEntry> initialEntries,
                                            Map<String, HistoryPayload> payloads,
                                            AtomicReference<Outcome> outcome) {
        super(owner, 0);
        this.project = project;
        this.payloads = payloads == null ? Map.of() : payloads;
        this.entries = new ArrayList<>(initialEntries);
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }

        HBox header = buildHeader();

        Label hint = new Label("Review the step execution order and automatically detected data-flow extractors "
                + "before saving the scenario.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        Label nameLabel = new Label("Scenario name");
        nameLabel.getStyleClass().add("settings-field-label");
        nameField.getStyleClass().add("mock-field");
        nameField.setText(suggestScenarioName(initialEntries));
        nameField.setPromptText("Enter a scenario name");
        nameField.textProperty().addListener((obs, oldV, newV) -> hideError());

        Label stepsTitle = new Label("Steps (execution order)");
        stepsTitle.getStyleClass().add("settings-review-section");
        ScrollPane stepsScroll = new ScrollPane(stepsBox);
        stepsScroll.setFitToWidth(true);
        stepsScroll.setPrefViewportHeight(170);
        stepsScroll.getStyleClass().add("settings-scroll");

        Label extractorsTitle = new Label("Detected extractors & data links");
        extractorsTitle.getStyleClass().add("settings-review-section");
        ScrollPane extractorsScroll = new ScrollPane(extractorsBox);
        extractorsScroll.setFitToWidth(true);
        extractorsScroll.setPrefViewportHeight(140);
        extractorsScroll.getStyleClass().add("settings-scroll");

        statusAssertionsBox.setSelected(true);
        openAfterBox.setSelected(true);

        errorLabel.getStyleClass().add("settings-error");
        errorLabel.setWrapText(true);
        hideError();

        VBox body = new VBox(10,
                hint,
                new VBox(4, nameLabel, nameField),
                stepsTitle,
                stepsScroll,
                extractorsTitle,
                extractorsScroll,
                statusAssertionsBox,
                openAfterBox,
                errorLabel);
        body.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(680);
        shell.setMaxWidth(740);

        Button cancelButton = new Button("Cancel");
        cancelButton.getStyleClass().add("dialog-close-button");
        cancelButton.setOnAction(event -> close());

        Button saveButton = new Button("Save Scenario");
        saveButton.getStyleClass().add("dialog-action-button");
        saveButton.setOnAction(event -> accept(outcome));

        HBox buttons = new HBox(8, cancelButton, saveButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        container.setOnMouseClicked(Event::consume);
        rootPane.setOnMouseClicked(event -> close());
        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && (event.isControlDown() || event.isMetaDown())) {
                accept(outcome);
                event.consume();
            }
        });
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                CreateScenarioFromHistoryDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                CreateScenarioFromHistoryDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                CreateScenarioFromHistoryDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));

        rebuildPreview();
        Platform.runLater(nameField::requestFocus);
    }

    public static Optional<Outcome> open(Window owner, Project project, List<RequestHistoryEntry> entries,
                                         Map<String, HistoryPayload> payloads) {
        if (entries == null || entries.isEmpty()) {
            return Optional.empty();
        }
        AtomicReference<Outcome> outcome = new AtomicReference<>();
        Stage stage = owner instanceof Stage s ? s : null;
        FxThread.call(() -> {
            CreateScenarioFromHistoryDialog dialog = new CreateScenarioFromHistoryDialog(stage, project, entries,
                    payloads, outcome);
            dialog.showAndWait();
            return null;
        });
        return Optional.ofNullable(outcome.get());
    }

    private void rebuildPreview() {
        currentResult = HistoryScenarioBuilder.analyze(nameField.getText(), project, entries, payloads);
        renderSteps();
        renderExtractors();
    }

    private void renderSteps() {
        stepsBox.getChildren().clear();
        List<Step> steps = currentResult.scenario().steps();
        for (int i = 0; i < entries.size(); i++) {
            RequestHistoryEntry entry = entries.get(i);
            Step step = i < steps.size() ? steps.get(i) : null;
            int idx = i;

            Label indexLabel = new Label((i + 1) + ".");
            indexLabel.getStyleClass().add("history-meta");
            indexLabel.setMinWidth(24);

            Label methodLabel = new Label(entry.method());
            methodLabel.getStyleClass().add("method-tag");
            methodLabel.setMinWidth(48);

            String title = entry.requestName().isBlank() ? entry.urlTemplate() : entry.requestName();
            Label titleLabel = new Label(title);
            titleLabel.getStyleClass().add("history-name");

            String detailText = entry.urlTemplate();
            if (entry.status() > 0) {
                detailText = detailText + "  \u00b7  HTTP " + entry.status();
            }
            if (step != null && !step.extractors().isEmpty()) {
                detailText = detailText + "  \u00b7  " + step.extractors().size() + " extractor"
                        + (step.extractors().size() == 1 ? "" : "s");
            }
            Label metaLabel = new Label(detailText);
            metaLabel.getStyleClass().add("history-url");

            VBox info = new VBox(2, titleLabel, metaLabel);
            HBox.setHgrow(info, Priority.ALWAYS);

            Button up = new Button("\u2191");
            up.getStyleClass().add("settings-browse-button");
            up.setDisable(i == 0);
            up.setOnAction(event -> moveStep(idx, -1));

            Button down = new Button("\u2193");
            down.getStyleClass().add("settings-browse-button");
            down.setDisable(i == entries.size() - 1);
            down.setOnAction(event -> moveStep(idx, 1));

            Button remove = new Button("\u00d7");
            remove.getStyleClass().add("settings-browse-button");
            remove.setDisable(entries.size() <= 1);
            remove.setOnAction(event -> removeStep(idx));

            HBox row = new HBox(8, indexLabel, methodLabel, info, up, down, remove);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(6, 10, 6, 10));
            row.getStyleClass().add("settings-env-list");
            stepsBox.getChildren().add(row);
        }
    }

    private void renderExtractors() {
        extractorsBox.getChildren().clear();
        extractorChoices.clear();
        List<Step> steps = currentResult.scenario().steps();
        Map<String, List<DataBinding>> byProducerVar = new LinkedHashMap<>();
        for (DataBinding binding : currentResult.bindings()) {
            byProducerVar.computeIfAbsent(binding.producerStepId() + "|" + binding.variableName(),
                    k -> new ArrayList<>()).add(binding);
        }
        int total = 0;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            for (Extractor extractor : step.extractors()) {
                total++;
                List<DataBinding> targets = byProducerVar.getOrDefault(step.id() + "|" + extractor.variable(),
                        List.of());
                String summary = "Step " + (i + 1) + " extracts ${" + extractor.variable() + "} via "
                        + extractor.source().name() + " (" + extractor.expression() + ")";
                if (!targets.isEmpty()) {
                    Set<String> locs = new LinkedHashSet<>();
                    for (DataBinding b : targets) {
                        locs.add("Step " + (b.consumerStepIndex() + 1) + " " + b.targetLocation());
                    }
                    summary = summary + " \u2192 " + String.join(", ", locs);
                }
                CheckBox check = new CheckBox(summary);
                check.setSelected(true);
                check.setWrapText(true);
                extractorChoices.add(new ExtractorChoice(step.id(), extractor, check));
                extractorsBox.getChildren().add(check);
            }
        }
        if (total == 0) {
            Label empty = new Label("No cross-step data links detected automatically. Each step keeps a status "
                    + "assertion and can be customized later in the Scenario editor.");
            empty.getStyleClass().add("settings-page-hint");
            empty.setWrapText(true);
            extractorsBox.getChildren().add(empty);
        }
    }

    private void moveStep(int index, int delta) {
        int next = index + delta;
        if (next < 0 || next >= entries.size()) {
            return;
        }
        RequestHistoryEntry item = entries.remove(index);
        entries.add(next, item);
        rebuildPreview();
    }

    private void removeStep(int index) {
        if (entries.size() <= 1 || index < 0 || index >= entries.size()) {
            return;
        }
        entries.remove(index);
        rebuildPreview();
    }

    private void accept(AtomicReference<Outcome> outcome) {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        if (name.isEmpty()) {
            showError("Enter a scenario name.");
            return;
        }
        if (currentResult == null || currentResult.scenario().steps().isEmpty()) {
            showError("Select at least one history entry.");
            return;
        }
        boolean keepAssertions = statusAssertionsBox.isSelected();
        Map<String, List<Extractor>> keptExtractors = new LinkedHashMap<>();
        for (ExtractorChoice choice : extractorChoices) {
            if (choice.box().isSelected()) {
                keptExtractors.computeIfAbsent(choice.stepId(), k -> new ArrayList<>()).add(choice.extractor());
            }
        }
        ScenarioItem base = currentResult.scenario();
        List<Step> adjustedSteps = new ArrayList<>(base.steps().size());
        for (Step step : base.steps()) {
            List<Extractor> extractors = keptExtractors.getOrDefault(step.id(), List.of());
            adjustedSteps.add(new Step(step.id(), step.requestId(), step.name(), extractors,
                    keepAssertions ? step.assertions() : List.of(), step.headers(), step.query(), step.urlOverride(),
                    step.delayMillis(), step.onFailure(), step.x(), step.y(), step.bodyOverride(), step.auth()));
        }
        List<Edge> edges = new ArrayList<>();
        for (int i = 1; i < adjustedSteps.size(); i++) {
            edges.add(Edge.of(adjustedSteps.get(i - 1).id(), adjustedSteps.get(i).id()));
        }
        ScenarioItem finalScenario = new ScenarioItem(null, name, base.variables(), adjustedSteps, edges,
                base.onFailure(), base.dataset());
        outcome.set(new Outcome(finalScenario, openAfterBox.isSelected()));
        close();
    }

    private static String suggestScenarioName(List<RequestHistoryEntry> entries) {
        if (entries.size() == 1) {
            String single = entries.get(0).requestName();
            return single.isBlank() ? "Recorded Scenario" : single + " Flow";
        }
        String first = entries.get(0).requestName();
        String last = entries.get(entries.size() - 1).requestName();
        if (!first.isBlank() && !last.isBlank() && !first.equals(last)) {
            return first + " \u2192 " + last;
        }
        return "Recorded Flow (" + entries.size() + " steps)";
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-history");
        Label title = new Label("Create Scenario from History");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label("SCENARIO");
        subtitle.getStyleClass().add("settings-header-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setFocusTraversable(false);
        close.setTooltip(new Tooltip("Close"));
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

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private record ExtractorChoice(String stepId, Extractor extractor, CheckBox box) {
    }
}
