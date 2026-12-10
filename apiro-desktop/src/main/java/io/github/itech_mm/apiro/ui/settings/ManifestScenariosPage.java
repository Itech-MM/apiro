package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.scenario.ScenarioSuggester;
import io.github.itech_mm.apiro.service.scenario.SuggestedScenario;
import io.github.itech_mm.apiro.service.scenario.SuggestedScenario.Confidence;
import io.github.itech_mm.apiro.service.scenario.SuggestionScope;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

public final class ManifestScenariosPage {

    private final Map<SuggestedScenario, CheckBox> boxes = new LinkedHashMap<>();

    private final Map<String, CheckBox> folderBoxes = new LinkedHashMap<>();

    private final Label summary = new Label();

    private final RadioButton allFolders = new RadioButton("All folders");

    private final RadioButton selectedFolders = new RadioButton("Selected folders");

    private final FlowPane folderPane = new FlowPane(10, 6);

    private final VBox scopeBox = new VBox(6);

    private final VBox rows = new VBox(8);

    private final VBox root;

    private Project previewProject;

    private ManifestDocument currentDocument;

    public ManifestScenariosPage() {
        summary.getStyleClass().add("settings-page-hint");
        summary.setWrapText(true);
        HBox.setHgrow(summary, Priority.ALWAYS);
        summary.setMaxWidth(Double.MAX_VALUE);

        Button selectHigh = new Button("Select HIGH");
        selectHigh.getStyleClass().add("settings-browse-button");
        selectHigh.setOnAction(event -> selectByConfidence(Confidence.HIGH));

        Button selectAll = new Button("Select all");
        selectAll.getStyleClass().add("settings-browse-button");
        selectAll.setOnAction(event -> selectAll(true));

        Button selectNone = new Button("Select none");
        selectNone.getStyleClass().add("settings-browse-button");
        selectNone.setOnAction(event -> selectAll(false));

        HBox header = new HBox(8, summary, selectHigh, selectAll, selectNone);
        header.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup scopeGroup = new ToggleGroup();
        allFolders.setToggleGroup(scopeGroup);
        selectedFolders.setToggleGroup(scopeGroup);
        allFolders.setSelected(true);

        Label scopeLabel = new Label("Folder scope");
        scopeLabel.getStyleClass().add("settings-field-label");
        HBox scopeRadios = new HBox(14, allFolders, selectedFolders);
        scopeRadios.setAlignment(Pos.CENTER_LEFT);
        folderPane.setManaged(false);
        folderPane.setVisible(false);

        allFolders.selectedProperty().addListener((obs, old, selected) -> updateScopeVisibility());
        selectedFolders.selectedProperty().addListener((obs, old, selected) -> updateScopeVisibility());

        scopeBox.getChildren().addAll(scopeLabel, scopeRadios, folderPane);
        scopeBox.setManaged(false);
        scopeBox.setVisible(false);

        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        root = new VBox(12, header, scopeBox, scroll);
        showEmpty();
    }

    public SettingsPage page() {
        return new SettingsPage("Scenarios", root);
    }

    public void show(Project preview, ManifestDocument document) {
        this.previewProject = preview;
        this.currentDocument = document;
        folderBoxes.clear();
        folderPane.getChildren().clear();

        if (document == null) {
            scopeBox.setManaged(false);
            scopeBox.setVisible(false);
            showEmpty();
            return;
        }

        List<String> folders = ScenarioSuggester.availableFolders(document);
        for (String folder : folders) {
            CheckBox box = new CheckBox(folder);
            box.setSelected(true);
            box.selectedProperty().addListener((obs, old, val) -> refreshSuggestions());
            folderBoxes.put(folder, box);
            folderPane.getChildren().add(box);
        }
        allFolders.setSelected(true);
        boolean hasMultipleFolders = folders.size() > 1;
        scopeBox.setManaged(hasMultipleFolders);
        scopeBox.setVisible(hasMultipleFolders);
        updateScopeVisibility();
        refreshSuggestions();
    }

    public List<SuggestedScenario> accepted() {
        List<SuggestedScenario> selected = new ArrayList<>();
        boxes.forEach((suggestion, box) -> {
            if (box.isSelected()) {
                selected.add(suggestion);
            }
        });
        return List.copyOf(selected);
    }

    public static Project appendAccepted(Project project, List<SuggestedScenario> accepted) {
        if (project == null || accepted == null || accepted.isEmpty()) {
            return project;
        }
        Set<String> requestIds = collectRequestIds(project.items());
        Project updated = project;
        for (SuggestedScenario suggestion : accepted) {
            ScenarioItem scenario = suggestion.scenario();
            if (scenario != null && hasAllSteps(scenario, requestIds)) {
                updated = ProjectTree.withAdded(updated, "", scenario);
            }
        }
        return updated;
    }

    public static int countAppendable(Project project, List<SuggestedScenario> accepted) {
        if (project == null || accepted == null || accepted.isEmpty()) {
            return 0;
        }
        Set<String> requestIds = collectRequestIds(project.items());
        int count = 0;
        for (SuggestedScenario suggestion : accepted) {
            ScenarioItem scenario = suggestion.scenario();
            if (scenario != null && hasAllSteps(scenario, requestIds)) {
                count++;
            }
        }
        return count;
    }

    private void updateScopeVisibility() {
        boolean showFolders = selectedFolders.isSelected() && !folderBoxes.isEmpty();
        folderPane.setManaged(showFolders);
        folderPane.setVisible(showFolders);
        refreshSuggestions();
    }

    private void refreshSuggestions() {
        boxes.clear();
        rows.getChildren().clear();
        if (previewProject == null || currentDocument == null) {
            showEmpty();
            return;
        }
        SuggestionScope scope = currentScope();
        List<SuggestedScenario> suggestions = ScenarioSuggester.suggest(previewProject, currentDocument, scope);
        long highCount = suggestions.stream().filter(s -> s.confidence() == Confidence.HIGH).count();
        long mediumCount = suggestions.size() - highCount;

        if (suggestions.isEmpty()) {
            summary.setText("No multi-step scenarios detected for the current scope.");
            rows.getChildren().add(detail("Load additional endpoints or select more folders above to generate suggestions."));
            return;
        }

        summary.setText(suggestions.size() + " suggested scenario" + (suggestions.size() == 1 ? "" : "s")
                + " (" + highCount + " HIGH, " + mediumCount + " MEDIUM). Tick any to add on import.");

        for (SuggestedScenario suggestion : suggestions) {
            rows.getChildren().add(suggestionRow(suggestion));
        }
    }

    private SuggestionScope currentScope() {
        if (allFolders.isSelected() || folderBoxes.isEmpty()) {
            return SuggestionScope.all();
        }
        Set<String> chosen = new LinkedHashSet<>();
        folderBoxes.forEach((folder, box) -> {
            if (box.isSelected()) {
                chosen.add(folder);
            }
        });
        return SuggestionScope.ofFolders(chosen);
    }

    private Node suggestionRow(SuggestedScenario suggestion) {
        CheckBox box = new CheckBox(suggestion.name());
        box.setSelected(false);
        boxes.put(suggestion, box);

        Label badge = new Label(suggestion.confidence().name());
        badge.getStyleClass().add(suggestion.confidence() == Confidence.HIGH ? "mock-status-pill" : "mock-drift-pill");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(8, box, spacer, badge);
        top.setAlignment(Pos.CENTER_LEFT);

        Label stepsSummary = detail(stepChainSummary(suggestion.scenario()));
        Label rationale = detail(suggestion.rationale());
        return new VBox(3, top, stepsSummary, rationale);
    }

    private static String stepChainSummary(ScenarioItem scenario) {
        if (scenario == null || scenario.steps().isEmpty()) {
            return "No steps";
        }
        List<String> stepLabels = new ArrayList<>();
        int extractors = 0;
        int assertions = 0;
        for (int i = 0; i < scenario.steps().size(); i++) {
            Step step = scenario.steps().get(i);
            String stepName = step.name() == null || step.name().isBlank() ? "Step " + (i + 1) : step.name();
            stepLabels.add((i + 1) + ". " + stepName);
            extractors += step.extractors().size();
            assertions += step.assertions().size();
        }
        return String.join(" -> ", stepLabels)
                + "   (" + scenario.steps().size() + " steps, "
                + extractors + " extractor" + (extractors == 1 ? "" : "s") + ", "
                + assertions + " assertion" + (assertions == 1 ? "" : "s") + ")";
    }

    private void showEmpty() {
        summary.setText("Load a manifest first.");
        rows.getChildren().setAll(detail("Suggested scenarios appear here after loading a manifest."));
    }

    private void selectAll(boolean on) {
        boxes.values().forEach(box -> box.setSelected(on));
    }

    private void selectByConfidence(Confidence confidence) {
        boxes.forEach((suggestion, box) -> box.setSelected(suggestion.confidence() == confidence));
    }

    private static Set<String> collectRequestIds(List<ProjectItem> items) {
        Set<String> ids = new HashSet<>();
        for (ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                ids.add(req.id());
            } else if (item instanceof Folder folder) {
                ids.addAll(collectRequestIds(folder.items()));
            }
        }
        return ids;
    }

    private static boolean hasAllSteps(ScenarioItem scenario, Set<String> requestIds) {
        if (scenario.steps().isEmpty()) {
            return false;
        }
        for (Step step : scenario.steps()) {
            if (step.requestId().isBlank() || !requestIds.contains(step.requestId())) {
                return false;
            }
        }
        return true;
    }

    private static Label detail(String text) {
        Label label = new Label(text);
        label.getStyleClass().addAll("settings-page-hint", "settings-review-detail");
        label.setWrapText(true);
        return label;
    }
}
