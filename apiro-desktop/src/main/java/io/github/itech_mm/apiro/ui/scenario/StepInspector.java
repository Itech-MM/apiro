package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import java.util.function.Supplier;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.scenario.Assertions;
import io.github.itech_mm.apiro.service.scenario.Extractors;
import io.github.itech_mm.apiro.service.scenario.RunLog;
import io.github.itech_mm.apiro.service.scenario.ScenarioEdit;
import io.github.itech_mm.apiro.service.scenario.ScenarioGraph;
import io.github.itech_mm.apiro.service.scenario.StepResult;
import io.github.itech_mm.apiro.service.scenario.VariableUsage;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.service.format.JsonPretty;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.JsonNodeItem;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;
import javafx.util.StringConverter;
import javafx.collections.FXCollections;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.fxmisc.richtext.CodeArea;

final class StepInspector extends StackPane {

    interface Callbacks {

        void onStepChanged(Step step);

        void onAddBranch(String fromStepId, String toStepId);

        void onUpdateEdge(Edge edge);

        void onRemoveEdge(String edgeId);

        void onMoveEdge(String fromStepId, String edgeId, int targetRelativeIndex);

        void onSelectEdge(String edgeId);

        void onSelectStep(String stepId);
    }

    private static final int BODY_LIMIT = 100000;
    private static final String DEFAULT_POLICY = "Scenario default";

    private List<Extractor> extractorValues = List.of();
    private List<Assertion> assertionValues = List.of();
    private List<KeyValue> headerValues = List.of();
    private List<KeyValue> queryValues = List.of();
    private String urlOverrideValue = "";
    private BodyOverride bodyValue;
    private final Callbacks callbacks;
    private final Label placeholder = new Label("Select a step or branch to edit it");
    private final Label request = new Label();
    private final TextField name = new TextField();
    private final TextField delay = new TextField();
    private final ComboBox<String> policy = new ComboBox<>(
            FXCollections.observableArrayList(DEFAULT_POLICY, "Stop", "Continue"));
    private final VariableField urlOverride = new VariableField();
    private final Button copyUrlButton = new Button("Copy from request");
    private final Button clearUrlButton = new Button("Use request URL");
    private final QueryEditor queryParams = new QueryEditor(list -> {
        queryValues = list;
        emit();
    });
    private final HeaderEditor headers = new HeaderEditor(list -> {
        headerValues = list;
        emit();
    });
    private final BodyOverrideEditor bodyEditor = new BodyOverrideEditor(override -> {
        bodyValue = override;
        emit();
    });
    private final ExtractorEditor extractors = new ExtractorEditor(list -> {
        extractorValues = list;
        emit();
    });
    private final AssertionEditor assertions = new AssertionEditor(list -> {
        assertionValues = list;
        emit();
    });
    private final VBox branchRows = new VBox(6);
    private final MenuButton addBranchButton = new MenuButton("Add branch");
    private final Label status = new Label();
    private final ComboBox<StepResult> passSelector = new ComboBox<>();
    private final HBox passBar = new HBox(8);
    private final Label logDetails = new Label();
    private List<StepResult> currentPasses = List.of();
    private boolean syncingPass;
    private final CodeEditor body = new CodeEditor();
    private final StackPane bodyContentStack = new StackPane();
    private final ToggleButton wrapToggle = new ToggleButton();
    private final ToggleButton treeToggle = new ToggleButton();
    private final Button copyBodyButton = new Button();
    private final VBox jsonTreePane = new VBox();
    private final TextField treeFilterField = new TextField();
    private final Button clearTreeFilterButton = new Button();
    private final TreeView<JsonNodeItem> jsonTreeView = new TreeView<>();
    private final HBox jsonPathBar = new HBox(6);
    private final Label selectedPathLabel = new Label();
    private JsonNodeItem parsedJsonRoot;
    private String lastTreePayload;
    private String lastFormattedRaw;
    private String lastFormattedJson;
    private String lastBodyLanguage;
    private String lastBodyText;
    private final Label overridesTabLabel = new Label("Overrides");
    private final Label extractAssertTabLabel = new Label("Extract & Assert");
    private final Label branchesTabLabel = new Label("Branches");
    private final Label logsTabLabel = new Label("Logs");
    private final Tab logsTab = tab(logsTabLabel);
    private final Tab generalTab = tab(new Label("General"));
    private final TabPane mainTabs;
    private final BranchConditionEditor edgeEditor;
    private final ScrollPane edgeScroll;
    private final TextField endName = new TextField();
    private final ComboBox<String> endOutcome = new ComboBox<>(FXCollections.observableArrayList("Fail", "Pass"));
    private final TextField endMessage = new TextField();
    private final Label endStatus = new Label();
    private final ScrollPane endPane;
    private Step step;
    private Edge selectedEdge;
    private ScenarioItem scenario;
    private RequestItem ownerRequest;
    private VariableUsage.Result usage = VariableUsage.Result.EMPTY;
    private boolean loading;

    private final Supplier<AuthEditorView> authEditors;
    private final VBox authSection = new VBox(6);
    private AuthEditorView authEditor;

    StepInspector(Callbacks callbacks, Supplier<AuthEditorView> authEditors) {
        this.callbacks = callbacks;
        this.authEditors = authEditors;
        getStyleClass().add("step-inspector");
        setMinSize(0, 0);
        setPrefWidth(StepFloat.WIDTH);

        request.getStyleClass().add("muted");
        name.setPromptText("Step name (defaults to the request name)");
        delay.setPromptText("Delay before the step, in ms");
        delay.setTooltip(new Tooltip("Delay before running this step, in milliseconds"));
        name.getStyleClass().add("kv-field");
        delay.getStyleClass().add("kv-field");
        policy.getStyleClass().add("field-combo");
        policy.setMaxWidth(Double.MAX_VALUE);

        VBox general = new VBox(10, request, labeled("Name", name), labeled("Delay (ms)", delay),
                labeled("On failure", policy));
        general.getStyleClass().add("section-body");
        VBox generalPane = new VBox(general);
        generalPane.setFillWidth(true);
        generalTab.setContent(scrollPane(generalPane));

        urlOverride.getStyleClass().add("kv-field");
        copyUrlButton.getStyleClass().add("link-button");
        clearUrlButton.getStyleClass().add("link-button");
        copyUrlButton.setOnAction(event -> {
            if (ownerRequest != null) {
                urlOverride.setText(ownerRequest.url());
            }
        });
        clearUrlButton.setOnAction(event -> urlOverride.setText(""));
        HBox urlActions = new HBox(10, copyUrlButton, clearUrlButton);
        urlActions.setAlignment(Pos.CENTER_LEFT);
        HBox urlHeader = InfoTip.header("URL / Path override",
                "Optional. Replaces the request URL or path for this step only.");
        VBox urlSection = new VBox(6, urlHeader, urlOverride, urlActions);
        urlSection.getStyleClass().add("section-body");

        queryParams.getStyleClass().add("section-body");
        headers.getStyleClass().add("section-body");
        extractors.getStyleClass().add("section-body");
        assertions.getStyleClass().add("section-body");

        HBox branchesHeader = InfoTip.header("Outgoing branches",
                "Evaluated top-to-bottom after this step runs. Without branches, steps run in linear order.");
        addBranchButton.getStyleClass().add("link-button");
        addBranchButton.setOnShowing(event -> populateAddBranchMenu());
        VBox branchesSection = new VBox(8, branchesHeader, branchRows, addBranchButton);
        branchesSection.getStyleClass().add("section-body");

        authSection.getStyleClass().add("section-body");
        VBox overridesPane = new VBox(urlSection, authSection, queryParams, headers, bodyEditor);
        overridesPane.setFillWidth(true);
        Tab overridesTab = tab(overridesTabLabel);
        overridesTab.setContent(scrollPane(overridesPane));

        VBox extractAssertPane = new VBox(extractors, assertions);
        extractAssertPane.setFillWidth(true);
        Tab extractAssertTab = tab(extractAssertTabLabel);
        extractAssertTab.setContent(scrollPane(extractAssertPane));

        VBox branchesPane = new VBox(branchesSection);
        branchesPane.setFillWidth(true);
        Tab branchesTab = tab(branchesTabLabel);
        branchesTab.setContent(scrollPane(branchesPane));

        EditorStyle.applyInset(body);
        body.setEditable(false);
        body.setShowLineNumbers(false);
        body.setMinSize(0, 180);
        body.setPrefHeight(260);
        body.setMaxHeight(Double.MAX_VALUE);
        body.getStyleClass().add("step-response-body");
        body.skinProperty().addListener((obs, oldSkin, newSkin) -> Platform.runLater(this::applyWrap));

        wrapToggle.getStyleClass().add("icon-toggle");
        Region wrapIcon = new Region();
        wrapIcon.getStyleClass().addAll("icon", "icon-wrap");
        wrapToggle.setGraphic(wrapIcon);
        wrapToggle.setTooltip(new Tooltip("Soft-wrap long lines"));
        wrapToggle.setMinWidth(Region.USE_PREF_SIZE);
        wrapToggle.selectedProperty().addListener((obs, oldV, newV) -> applyWrap());

        treeToggle.getStyleClass().add("icon-toggle");
        Region treeIcon = new Region();
        treeIcon.getStyleClass().addAll("icon", "icon-tree");
        treeToggle.setGraphic(treeIcon);
        treeToggle.setTooltip(new Tooltip("Inspect JSON body as an interactive path tree"));
        treeToggle.setMinWidth(Region.USE_PREF_SIZE);
        treeToggle.setDisable(true);
        treeToggle.selectedProperty().addListener((obs, oldV, newV) -> renderBodyMode());

        copyBodyButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region copyBodyIcon = new Region();
        copyBodyIcon.getStyleClass().addAll("icon", "icon-copy");
        copyBodyButton.setGraphic(copyBodyIcon);
        copyBodyButton.setTooltip(new Tooltip("Copy response body"));
        copyBodyButton.setMinWidth(Region.USE_PREF_SIZE);
        copyBodyButton.setDisable(true);
        copyBodyButton.setOnAction(event -> {
            copyText(lastBodyText == null ? "" : lastBodyText);
            flashButton(copyBodyButton, "Copied");
        });

        initJsonTree();

        status.getStyleClass().add("muted");
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        status.setTextOverrun(OverrunStyle.ELLIPSIS);
        logDetails.getStyleClass().add("step-log-details");
        logDetails.setWrapText(true);
        logDetails.setVisible(false);
        logDetails.setManaged(false);
        Label responseTitle = new Label("Last response");
        responseTitle.getStyleClass().add("section-title");
        responseTitle.setMinWidth(Region.USE_PREF_SIZE);
        Region logsSpacer = new Region();
        HBox.setHgrow(logsSpacer, Priority.ALWAYS);
        HBox logsActions = new HBox(4, wrapToggle, treeToggle, copyBodyButton);
        logsActions.setAlignment(Pos.CENTER_RIGHT);
        logsActions.setMinWidth(Region.USE_PREF_SIZE);
        HBox logsHeaderRow = new HBox(8, responseTitle, logsSpacer, status, logsActions);
        logsHeaderRow.setAlignment(Pos.CENTER_LEFT);
        Label passLabel = new Label("Pass");
        passLabel.getStyleClass().add("muted");
        passSelector.getStyleClass().add("field-combo");
        passSelector.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(passSelector, Priority.ALWAYS);
        passSelector.setConverter(new StringConverter<>() {
            @Override
            public String toString(StepResult result) {
                if (result == null) {
                    return "";
                }
                StringBuilder label = new StringBuilder("Pass ").append(result.pass())
                        .append("  —  ").append(result.state().name().toLowerCase());
                if (result.status() > 0) {
                    label.append(" ").append(result.status());
                }
                if (result.millis() > 0) {
                    label.append(" (").append(result.millis()).append(" ms)");
                }
                return label.toString();
            }

            @Override
            public StepResult fromString(String string) {
                return null;
            }
        });
        passSelector.valueProperty().addListener((obs, oldValue, newValue) -> {
            if (!syncingPass && newValue != null) {
                renderSingleResult(newValue, currentPasses.size());
            }
        });
        passBar.getChildren().addAll(passLabel, passSelector);
        passBar.setAlignment(Pos.CENTER_LEFT);
        passBar.setVisible(false);
        passBar.setManaged(false);
        VBox logsHead = new VBox(6, logsHeaderRow, passBar, logDetails);
        logsHead.getStyleClass().add("section-body");
        bodyContentStack.getChildren().addAll(body, jsonTreePane);
        bodyContentStack.setMinSize(0, 180);
        bodyContentStack.setPrefHeight(260);
        bodyContentStack.setMaxHeight(Double.MAX_VALUE);
        VBox bodyWrap = new VBox(bodyContentStack);
        bodyWrap.setPadding(new Insets(10, 14, 12, 14));
        bodyWrap.setMinSize(0, 0);
        VBox.setVgrow(bodyContentStack, Priority.ALWAYS);
        VBox.setVgrow(bodyWrap, Priority.ALWAYS);
        VBox logsRoot = new VBox(logsHead, bodyWrap);
        logsRoot.setMinSize(0, 0);
        logsRoot.setFillWidth(true);
        logsTab.setContent(logsRoot);

        mainTabs = tabPane(generalTab, logsTab, overridesTab, extractAssertTab, branchesTab);
        mainTabs.getStyleClass().add("inspector-subtabs");

        edgeEditor = new BranchConditionEditor(
                updated -> {
                    selectedEdge = updated;
                    callbacks.onUpdateEdge(updated);
                },
                callbacks::onRemoveEdge,
                delta -> moveSelectedEdge(delta),
                () -> {
                    if (selectedEdge != null) {
                        callbacks.onSelectStep(selectedEdge.from());
                    }
                });
        edgeScroll = scrollPane(edgeEditor);

        Label endHeader = new Label("End (Ground) Step");
        endHeader.getStyleClass().add("scenario-title");
        Label endHint = new Label("Stops this branch cleanly without sending a request or continuing to later steps.");
        endHint.getStyleClass().add("muted");
        endHint.setWrapText(true);
        endName.setPromptText("Label (defaults to End (Fail) / End (Pass))");
        endName.getStyleClass().add("kv-field");
        endOutcome.getStyleClass().add("field-combo");
        endOutcome.setMaxWidth(Double.MAX_VALUE);
        endMessage.setPromptText("Optional message recorded in the run log");
        endMessage.getStyleClass().add("kv-field");
        endStatus.getStyleClass().add("muted");
        endStatus.setWrapText(true);
        VBox endContent = new VBox(10, endHeader, endHint, labeled("Label", endName),
                labeled("Outcome", endOutcome), labeled("Message", endMessage),
                labeled("Last run", endStatus));
        endContent.getStyleClass().add("section-body");
        endPane = scrollPane(endContent);
        endName.textProperty().addListener((obs, oldValue, newValue) -> emitEnd());
        endOutcome.valueProperty().addListener((obs, oldValue, newValue) -> emitEnd());
        endMessage.textProperty().addListener((obs, oldValue, newValue) -> emitEnd());

        placeholder.getStyleClass().add("muted");
        placeholder.setPadding(new Insets(16));
        setView(placeholder);

        name.textProperty().addListener((obs, oldValue, newValue) -> emit());
        delay.textProperty().addListener((obs, oldValue, newValue) -> {
            if (!newValue.matches("\\d*")) {
                delay.setText(oldValue);
                return;
            }
            emit();
        });
        policy.valueProperty().addListener((obs, oldValue, newValue) -> emit());
        urlOverride.valueProperty().addListener((obs, oldValue, newValue) -> {
            updateUrlButtons();
            emit();
        });
    }

    private static Tab tab(Label graphic) {
        Tab tab = new Tab();
        tab.setGraphic(graphic);
        tab.setClosable(false);
        return tab;
    }

    private static TabPane tabPane(Tab... items) {
        TabPane pane = new TabPane(items);
        pane.getStyleClass().add("request-tabs");
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        return pane;
    }

    private static ScrollPane scrollPane(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.getStyleClass().add("inspector-scroll");
        return pane;
    }

    private static VBox labeled(String text, Node field) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        return new VBox(4, label, field);
    }

    private void setView(Node view) {
        getChildren().setAll(view);
        StackPane.setAlignment(view, view == placeholder ? Pos.CENTER : Pos.TOP_LEFT);
    }

    Step step() {
        return step;
    }

    Edge edge() {
        return selectedEdge;
    }

    void focusName() {
        if (step != null && selectedEdge == null) {
            if (mainTabs.getSelectionModel().getSelectedItem() == generalTab) {
                name.requestFocus();
                name.selectAll();
            } else {
                mainTabs.requestFocus();
            }
        }
    }

    void show(Step next, String requestLabel, RequestItem owner, StepResult result, ScenarioItem nextScenario,
              VariableUsage.Result nextUsage) {
        show(next, requestLabel, owner, result == null ? List.of() : List.of(result), result, nextScenario, nextUsage);
    }

    void show(Step next, String requestLabel, RequestItem owner, List<StepResult> passes, StepResult result,
              ScenarioItem nextScenario, VariableUsage.Result nextUsage) {
        loading = true;
        selectedEdge = null;
        step = next;
        scenario = nextScenario;
        usage = nextUsage == null ? VariableUsage.Result.EMPTY : nextUsage;
        if (next == null) {
            setView(placeholder);
            loading = false;
            return;
        }
        if (next.isEnd()) {
            endName.setText(next.name());
            endOutcome.setValue(next.endOutcome() == Step.EndOutcome.PASS ? "Pass" : "Fail");
            endMessage.setText(next.endMessage());
            renderEndStatus(result);
            setView(endPane);
            loading = false;
            return;
        }
        request.setText("Request: " + requestLabel);
        name.setText(next.name());
        delay.setText(next.delayMillis() == 0 ? "" : String.valueOf(next.delayMillis()));
        policy.setValue(next.onFailure() == null ? DEFAULT_POLICY
                : next.onFailure() == OnFailure.STOP ? "Stop" : "Continue");
        ownerRequest = owner;
        urlOverrideValue = next.urlOverride();
        urlOverride.setText(next.urlOverride());
        updateUrlButtons();
        queryValues = next.query();
        headerValues = next.headers();
        extractorValues = next.extractors();
        assertionValues = next.assertions();
        queryParams.set(next.query(), owner);
        headers.set(next.headers());
        showAuth(next.auth());
        bodyValue = next.bodyOverride();
        bodyEditor.set(next.bodyOverride(), owner);
        extractors.set(next.extractors());
        assertions.set(next.assertions());
        refreshBranches();
        updateTabCounts();
        setView(mainTabs);
        loading = false;
        showResults(passes, result);
    }

    private void showAuth(AuthConfig config) {
        if (authEditor == null) {
            authEditor = authEditors.get();
            if (authEditor == null) {
                return;
            }
            authEditor.setConfig(config);
            authEditor.setOnChanged(this::emit);
            authSection.getChildren().setAll(InfoTip.header("Authorization",
                    "Inherit uses the authorization of the step before this one. If no earlier step sets one, "
                            + "the request's own is used. Values are saved in the project file as typed, so use "
                            + "a variable such as ${token} for secrets."), authEditor.getRoot());
            return;
        }
        authEditor.setConfig(config);
    }

    void showEdge(Edge edge, ScenarioItem nextScenario, VariableUsage.Result nextUsage) {
        loading = true;
        step = null;
        selectedEdge = edge;
        scenario = nextScenario;
        usage = nextUsage == null ? VariableUsage.Result.EMPTY : nextUsage;
        if (edge == null || scenario == null) {
            setView(placeholder);
            loading = false;
            return;
        }
        List<Edge> outgoing = outgoingOf(edge.from());
        int index = indexOfEdge(outgoing, edge.id());
        boolean canUp = index > 0;
        boolean canDown = index >= 0 && index < outgoing.size() - 1;
        List<String> missing = usage.unresolvedForEdge(edge.id());
        Set<String> loopTargets = new LinkedHashSet<>(
                ScenarioGraph.bestEffortAncestors(ScenarioEdit.withMaterializedEdges(scenario), edge.from()));
        loopTargets.add(edge.from());
        edgeEditor.set(edge, scenario.steps(), missing, loopTargets, canUp, canDown);
        setView(edgeScroll);
        loading = false;
    }

    void showResult(StepResult result) {
        showResults(result == null ? List.of() : List.of(result), result);
    }

    void showResults(List<StepResult> passes, StepResult fallback) {
        if (step != null && step.isEnd()) {
            StepResult latest = (passes == null || passes.isEmpty()) ? fallback : passes.get(passes.size() - 1);
            renderEndStatus(latest);
            return;
        }
        List<StepResult> list = passes == null || passes.isEmpty()
                ? (fallback == null ? List.of() : List.of(fallback))
                : List.copyOf(passes);
        currentPasses = list;
        if (list.size() > 1) {
            syncingPass = true;
            passSelector.setItems(FXCollections.observableArrayList(list));
            StepResult latest = list.get(list.size() - 1);
            passSelector.setValue(latest);
            syncingPass = false;
            passBar.setVisible(true);
            passBar.setManaged(true);
            renderSingleResult(latest, list.size());
        } else {
            syncingPass = true;
            passSelector.getItems().clear();
            syncingPass = false;
            passBar.setVisible(false);
            passBar.setManaged(false);
            renderSingleResult(list.isEmpty() ? null : list.get(0), list.size());
        }
    }

    private void renderSingleResult(StepResult result, int totalPasses) {
        if (result == null) {
            status.setText("Not run yet");
            logsTabLabel.setText("Logs");
            updateLogDetails("");
            updateJsonPayload(null);
            showBody("plaintext", "");
            renderBodyMode();
            return;
        }
        String text = (totalPasses > 1 ? "Pass " + result.pass() + "/" + totalPasses + "  ·  " : "")
                + result.state().name().toLowerCase();
        if (result.status() > 0) {
            text += "  " + result.status();
        }
        if (result.millis() > 0) {
            text += "  " + result.millis() + " ms";
        }
        if (!result.message().isBlank()) {
            text += "  " + result.message();
        }
        status.setText(text);
        String countSuffix = totalPasses > 1 ? " · " + totalPasses + "x" : "";
        if (result.state() == StepResult.State.PENDING) {
            logsTabLabel.setText("Logs");
        } else if (result.status() > 0) {
            logsTabLabel.setText("Logs (" + result.status() + countSuffix + ")");
        } else {
            logsTabLabel.setText("Logs (" + result.state().name().toLowerCase() + countSuffix + ")");
        }
        updateLogDetails(buildDetailsSummary(result));
        String payload = result.exchange() == null ? "" : result.exchange().response().body();
        if (payload.length() > BODY_LIMIT) {
            int end = Character.isHighSurrogate(payload.charAt(BODY_LIMIT - 1)) ? BODY_LIMIT - 1 : BODY_LIMIT;
            updateJsonPayload(null);
            showBody("plaintext", payload.substring(0, end) + "\n…");
        } else if (looksLikeJson(payload)) {
            updateJsonPayload(payload);
            String formatted = formatJsonCached(payload);
            showBody("json", formatted);
        } else {
            updateJsonPayload(null);
            showBody("plaintext", payload);
        }
        renderBodyMode();
    }

    private void updateLogDetails(String details) {
        boolean hasDetails = details != null && !details.isBlank();
        logDetails.setText(hasDetails ? details : "");
        logDetails.setVisible(hasDetails);
        logDetails.setManaged(hasDetails);
    }

    private static String buildDetailsSummary(StepResult result) {
        List<String> lines = new ArrayList<>();
        if (!result.extractions().isEmpty()) {
            List<String> items = new ArrayList<>();
            for (Extractors.Result extraction : result.extractions()) {
                String var = extraction.extractor().variable();
                if (extraction.success()) {
                    items.add(var + " = " + extraction.value());
                } else {
                    items.add(var + " (" + extraction.error() + ")");
                }
            }
            lines.add("Extracted: " + String.join(", ", items));
        }
        if (!result.assertions().isEmpty()) {
            long passed = result.assertions().stream().filter(Assertions.Result::passed).count();
            StringBuilder sb = new StringBuilder("Assertions: ")
                    .append(passed).append("/").append(result.assertions().size()).append(" passed");
            for (Assertions.Result assertion : result.assertions()) {
                if (!assertion.passed() && !assertion.message().isBlank()) {
                    sb.append("\n  fail: ").append(assertion.message());
                }
            }
            lines.add(sb.toString());
        }
        if (result.branch() != null && !result.branch().reason().isBlank()) {
            if (result.branch().taken()) {
                lines.add("Branch: -> " + result.branch().targetName() + " (" + result.branch().reason() + ")");
            } else {
                lines.add("Branch: " + result.branch().reason());
            }
        }
        return String.join("\n", lines);
    }

    private void updateTabCounts() {
        int overrideCount = (urlOverrideValue.isBlank() ? 0 : 1)
                + queryValues.size()
                + headerValues.size()
                + (bodyValue == null ? 0 : 1)
                + (step == null || step.auth() == null ? 0 : 1);
        overridesTabLabel.setText(overrideCount > 0 ? "Overrides (" + overrideCount + ")" : "Overrides");
        int eaCount = extractorValues.size() + assertionValues.size();
        extractAssertTabLabel.setText(eaCount > 0 ? "Extract & Assert (" + eaCount + ")" : "Extract & Assert");
        int branchCount = step == null ? 0 : outgoingOf(step.id()).size();
        branchesTabLabel.setText(branchCount > 0 ? "Branches (" + branchCount + ")" : "Branches");
    }

    private void refreshBranches() {
        branchRows.getChildren().clear();
        if (step == null || scenario == null) {
            return;
        }
        List<Edge> outgoing = outgoingOf(step.id());
        if (outgoing.isEmpty()) {
            Label none = new Label("No outgoing branches");
            none.getStyleClass().add("muted");
            branchRows.getChildren().add(none);
            return;
        }
        for (int i = 0; i < outgoing.size(); i++) {
            Edge edge = outgoing.get(i);
            int idx = i;
            String targetName = stepName(edge.to());
            String baseSummary = edge.displayLabel().isBlank() ? "always" : edge.displayLabel();
            String summaryText = edge.isLoopConfigured()
                    ? baseSummary + "  ·  loop max " + edge.maxIterations()
                            + (edge.delayMillis() > 0 ? " (" + edge.delayMillis() + " ms)" : "")
                    : baseSummary;
            Label title = new Label("#" + (i + 1) + " -> " + targetName);
            title.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(title, Priority.ALWAYS);
            Label desc = new Label(summaryText);
            desc.getStyleClass().add("muted");
            desc.setWrapText(true);

            Button up = new Button("▲");
            up.getStyleClass().addAll("icon-button", "icon-button-sm");
            up.setDisable(i == 0);
            up.setOnAction(e -> callbacks.onMoveEdge(step.id(), edge.id(), idx - 1));

            Button down = new Button("▼");
            down.getStyleClass().addAll("icon-button", "icon-button-sm");
            down.setDisable(i == outgoing.size() - 1);
            down.setOnAction(e -> callbacks.onMoveEdge(step.id(), edge.id(), idx + 1));

            Button edit = new Button("Edit");
            edit.getStyleClass().add("link-button");
            edit.setOnAction(e -> callbacks.onSelectEdge(edge.id()));

            Button remove = new Button("×");
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            remove.setOnAction(e -> callbacks.onRemoveEdge(edge.id()));

            HBox top = new HBox(4, title, up, down, edit, remove);
            top.setAlignment(Pos.CENTER_LEFT);
            VBox row = new VBox(3, top, desc);
            row.getStyleClass().add("branch-list-row");
            if (!usage.unresolvedForEdge(edge.id()).isEmpty()) {
                Label warn = new Label("Undefined var: " + String.join(", ", usage.unresolvedForEdge(edge.id())));
                warn.getStyleClass().add("override-error");
                row.getChildren().add(warn);
            }
            branchRows.getChildren().add(row);
        }
    }

    private void populateAddBranchMenu() {
        addBranchButton.getItems().clear();
        if (step == null || scenario == null) {
            return;
        }
        Set<String> ancestors = ScenarioGraph.bestEffortAncestors(ScenarioEdit.withMaterializedEdges(scenario), step.id());
        List<Step> all = scenario.steps();
        for (int i = 0; i < all.size(); i++) {
            Step target = all.get(i);
            boolean self = target.id().equals(step.id());
            boolean loop = self || ancestors.contains(target.id());
            String suffix = self ? " (self loop)" : loop ? " (loop)" : "";
            String label = (i + 1) + ". " + RunLog.label(target) + suffix;
            MenuItem item = new MenuItem(label);
            item.setOnAction(e -> callbacks.onAddBranch(step.id(), target.id()));
            addBranchButton.getItems().add(item);
        }
        addBranchButton.setDisable(addBranchButton.getItems().isEmpty());
    }

    private void moveSelectedEdge(int delta) {
        if (selectedEdge == null || scenario == null) {
            return;
        }
        List<Edge> outgoing = outgoingOf(selectedEdge.from());
        int idx = indexOfEdge(outgoing, selectedEdge.id());
        if (idx >= 0) {
            callbacks.onMoveEdge(selectedEdge.from(), selectedEdge.id(), idx + delta);
        }
    }

    private List<Edge> outgoingOf(String stepId) {
        List<Edge> out = new ArrayList<>();
        if (scenario == null) {
            return out;
        }
        for (Edge edge : scenario.edges()) {
            if (edge.from().equals(stepId)) {
                out.add(edge);
            }
        }
        return out;
    }

    private static int indexOfEdge(List<Edge> list, String edgeId) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(edgeId)) {
                return i;
            }
        }
        return -1;
    }

    private String stepName(String stepId) {
        if (scenario == null) {
            return stepId;
        }
        for (int i = 0; i < scenario.steps().size(); i++) {
            Step candidate = scenario.steps().get(i);
            if (candidate.id().equals(stepId)) {
                String label = RunLog.label(candidate);
                return (i + 1) + ". " + label;
            }
        }
        return stepId;
    }

    private void updateUrlButtons() {
        copyUrlButton.setDisable(ownerRequest == null);
        clearUrlButton.setDisable(urlOverride.getText().isBlank());
    }

    private String formatJsonCached(String payload) {
        if (Objects.equals(lastFormattedRaw, payload) && lastFormattedJson != null) {
            return lastFormattedJson;
        }
        lastFormattedRaw = payload;
        lastFormattedJson = JsonPretty.format(payload).orElse(payload);
        return lastFormattedJson;
    }

    private void showBody(String language, String text) {
        String nextLanguage = language == null ? "plaintext" : language;
        String nextText = text == null ? "" : text;
        copyBodyButton.setDisable(nextText.isEmpty());
        boolean languageChanged = !Objects.equals(lastBodyLanguage, nextLanguage);
        boolean textChanged = !Objects.equals(lastBodyText, nextText);
        if (!languageChanged && !textChanged) {
            return;
        }
        lastBodyLanguage = nextLanguage;
        lastBodyText = nextText;
        if (languageChanged) {
            body.setLanguage(nextLanguage);
        }
        if (textChanged) {
            body.setText(nextText);
        } else if (languageChanged && !nextText.isEmpty()) {
            body.setText("");
            body.setText(nextText);
        }
    }

    private void initJsonTree() {
        jsonTreePane.getStyleClass().addAll("json-tree-pane", "step-json-tree");
        jsonTreePane.setVisible(false);
        jsonTreePane.setManaged(false);
        jsonTreePane.setMinSize(0, 180);
        jsonTreePane.setPrefHeight(260);
        jsonTreePane.setMaxHeight(Double.MAX_VALUE);

        Region searchIcon = new Region();
        searchIcon.getStyleClass().addAll("icon", "icon-muted", "icon-search", "icon-sm");
        treeFilterField.setPromptText("Filter JSON keys, values, or $.path...");
        treeFilterField.getStyleClass().add("tree-search-field");
        treeFilterField.setMinWidth(0);
        HBox.setHgrow(treeFilterField, Priority.ALWAYS);

        Region clearIcon = new Region();
        clearIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        clearTreeFilterButton.setGraphic(clearIcon);
        clearTreeFilterButton.getStyleClass().addAll("icon-button", "icon-button-sm", "tree-search-clear");
        clearTreeFilterButton.setFocusTraversable(false);
        clearTreeFilterButton.setVisible(false);
        clearTreeFilterButton.setManaged(false);
        clearTreeFilterButton.setOnAction(event -> treeFilterField.clear());

        HBox searchBar = new HBox(4, searchIcon, treeFilterField, clearTreeFilterButton);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.getStyleClass().add("tree-search-bar");
        searchBar.setMinWidth(0);
        HBox.setHgrow(searchBar, Priority.ALWAYS);

        Button expandButton = new Button("Expand");
        expandButton.getStyleClass().add("resp-action-button");
        expandButton.setMinWidth(Region.USE_PREF_SIZE);
        expandButton.setTooltip(new Tooltip("Expand all JSON nodes"));
        expandButton.setOnAction(event -> setTreeExpanded(jsonTreeView.getRoot(), true));

        Button collapseButton = new Button("Collapse");
        collapseButton.getStyleClass().add("resp-action-button");
        collapseButton.setMinWidth(Region.USE_PREF_SIZE);
        collapseButton.setTooltip(new Tooltip("Collapse nested JSON nodes"));
        collapseButton.setOnAction(event -> collapseJsonTree());

        HBox treeToolbar = new HBox(6, searchBar, expandButton, collapseButton);
        treeToolbar.setAlignment(Pos.CENTER_LEFT);
        treeToolbar.getStyleClass().add("json-tree-toolbar");

        jsonTreeView.getStyleClass().add("json-tree-view");
        jsonTreeView.setMinSize(0, 0);
        jsonTreeView.setShowRoot(true);
        VBox.setVgrow(jsonTreeView, Priority.ALWAYS);

        selectedPathLabel.getStyleClass().add("json-path-label");
        selectedPathLabel.setMinWidth(0);
        selectedPathLabel.setMaxWidth(Double.MAX_VALUE);
        selectedPathLabel.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        HBox.setHgrow(selectedPathLabel, Priority.ALWAYS);

        Button copyValueButton = new Button("Copy value");
        copyValueButton.getStyleClass().add("resp-action-button");
        copyValueButton.setMinWidth(Region.USE_PREF_SIZE);
        copyValueButton.setOnAction(event -> copySelectedTreeValue());

        Button copyPathButton = new Button("Copy path");
        copyPathButton.getStyleClass().add("resp-action-button");
        copyPathButton.setMinWidth(Region.USE_PREF_SIZE);
        copyPathButton.setOnAction(event -> copySelectedTreePath());

        jsonPathBar.getStyleClass().add("json-path-bar");
        jsonPathBar.setAlignment(Pos.CENTER_LEFT);
        jsonPathBar.setVisible(false);
        jsonPathBar.setManaged(false);
        jsonPathBar.getChildren().addAll(selectedPathLabel, copyValueButton, copyPathButton);

        jsonTreePane.getChildren().addAll(treeToolbar, jsonTreeView, jsonPathBar);

        jsonTreeView.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldItem, newItem) -> updateSelectedPathBar());
        treeFilterField.textProperty().addListener((obs, oldV, newV) -> {
            boolean hasText = newV != null && !newV.isEmpty();
            clearTreeFilterButton.setVisible(hasText);
            clearTreeFilterButton.setManaged(hasText);
            refreshJsonTree();
        });

        jsonTreeView.setCellFactory(tree -> new TreeCell<>() {
            private final Label keyLabel = new Label();
            private final Label sepLabel = new Label(":");
            private final Label valueLabel = new Label();
            private final HBox row = new HBox(5, keyLabel, sepLabel, valueLabel);

            {
                keyLabel.getStyleClass().add("json-node-key");
                sepLabel.getStyleClass().add("json-node-sep");
                valueLabel.getStyleClass().add("json-node-value");
                row.getStyleClass().add("json-node-row");

                setOnMouseClicked(event -> {
                    JsonNodeItem item = getItem();
                    if (item == null || isEmpty()) {
                        return;
                    }
                    if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !item.isContainer()) {
                        copyText(item.rawValue());
                        flashLabel(selectedPathLabel, "Copied value");
                    }
                });
            }

            @Override
            protected void updateItem(JsonNodeItem item, boolean empty) {
                super.updateItem(item, empty);
                valueLabel.getStyleClass().removeAll(
                        "json-val-string", "json-val-number", "json-val-boolean", "json-val-null", "json-val-container");
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    setContextMenu(null);
                    return;
                }
                keyLabel.setText(item.keyLabel());
                valueLabel.setText(item.valuePreview());
                String kindStyle = switch (item.kind()) {
                    case STRING -> "json-val-string";
                    case NUMBER -> "json-val-number";
                    case BOOLEAN -> "json-val-boolean";
                    case NULL -> "json-val-null";
                    case OBJECT, ARRAY -> "json-val-container";
                };
                valueLabel.getStyleClass().add(kindStyle);
                setGraphic(row);
                setText(null);
                setContextMenu(buildNodeContextMenu(item));
            }
        });
    }

    private ContextMenu buildNodeContextMenu(JsonNodeItem item) {
        ContextMenu menu = new ContextMenu();
        MenuItem copyVal = new MenuItem("Copy value");
        copyVal.setOnAction(event -> {
            copyText(item.rawValue());
            flashLabel(selectedPathLabel, "Copied value");
        });
        MenuItem copyPath = new MenuItem("Copy JSONPath (" + item.jsonPath() + ")");
        copyPath.setOnAction(event -> {
            copyText(item.jsonPath());
            flashLabel(selectedPathLabel, "Copied " + item.jsonPath());
        });
        menu.getItems().addAll(copyVal, copyPath);
        return menu;
    }

    private void updateJsonPayload(String jsonPayload) {
        if (Objects.equals(lastTreePayload, jsonPayload)) {
            return;
        }
        lastTreePayload = jsonPayload;
        parsedJsonRoot = jsonPayload == null ? null : JsonPathTreeBuilder.tryBuild(jsonPayload).orElse(null);
        refreshJsonTree();
    }

    private void renderBodyMode() {
        boolean hasJsonTree = parsedJsonRoot != null;
        boolean showTree = hasJsonTree && treeToggle.isSelected();
        treeToggle.setDisable(!hasJsonTree);
        wrapToggle.setDisable(showTree);

        body.setMouseTransparent(showTree);
        body.setFocusTraversable(!showTree);

        jsonTreePane.setVisible(showTree);
        jsonTreePane.setManaged(showTree);
        if (showTree) {
            jsonTreePane.toFront();
        } else {
            body.toFront();
            Platform.runLater(() -> {
                applyWrap();
                body.requestLayout();
            });
        }
        updateSelectedPathBar();
    }

    private void refreshJsonTree() {
        if (parsedJsonRoot == null) {
            jsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        String query = treeFilterField.getText();
        Optional<JsonNodeItem> filtered = JsonPathTreeBuilder.filterTree(parsedJsonRoot, query);
        if (filtered.isEmpty()) {
            jsonTreeView.setRoot(null);
            updateSelectedPathBar();
            return;
        }
        boolean autoExpand = query != null && !query.isBlank();
        TreeItem<JsonNodeItem> rootItem = toTreeItem(filtered.get(), 0, autoExpand);
        jsonTreeView.setRoot(rootItem);
        jsonTreeView.getSelectionModel().select(rootItem);
        updateSelectedPathBar();
    }

    private static TreeItem<JsonNodeItem> toTreeItem(JsonNodeItem node, int depth, boolean expandAll) {
        TreeItem<JsonNodeItem> item = new TreeItem<>(node);
        item.setExpanded(expandAll || depth < 2);
        for (JsonNodeItem child : node.children()) {
            item.getChildren().add(toTreeItem(child, depth + 1, expandAll));
        }
        return item;
    }

    private void collapseJsonTree() {
        TreeItem<JsonNodeItem> rootItem = jsonTreeView.getRoot();
        if (rootItem == null) {
            return;
        }
        for (TreeItem<JsonNodeItem> child : rootItem.getChildren()) {
            setTreeExpanded(child, false);
        }
        rootItem.setExpanded(true);
    }

    private static void setTreeExpanded(TreeItem<?> item, boolean expanded) {
        if (item == null) {
            return;
        }
        item.setExpanded(expanded);
        for (TreeItem<?> child : item.getChildren()) {
            setTreeExpanded(child, expanded);
        }
    }

    private void updateSelectedPathBar() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        JsonNodeItem item = selected == null ? null : selected.getValue();
        boolean visible = item != null && jsonTreePane.isVisible();
        jsonPathBar.setVisible(visible);
        jsonPathBar.setManaged(visible);
        if (item != null) {
            selectedPathLabel.setText(item.jsonPath());
            selectedPathLabel.setTooltip(new Tooltip(item.jsonPath()));
        }
    }

    private void copySelectedTreeValue() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyText(selected.getValue().rawValue());
            flashLabel(selectedPathLabel, "Copied value");
        }
    }

    private void copySelectedTreePath() {
        TreeItem<JsonNodeItem> selected = jsonTreeView.getSelectionModel().getSelectedItem();
        if (selected != null && selected.getValue() != null) {
            copyText(selected.getValue().jsonPath());
            flashLabel(selectedPathLabel, "Copied " + selected.getValue().jsonPath());
        }
    }

    private void applyWrap() {
        boolean on = wrapToggle.isSelected();
        for (Node node : body.lookupAll(".code-area")) {
            if (node instanceof CodeArea area) {
                area.setWrapText(on);
            }
        }
    }

    private static void copyText(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static void flashLabel(Label anchor, String message) {
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        Tooltip tip = new Tooltip(message);
        tip.show(anchor, bounds.getMinX(), bounds.getMinY() - 28);
        PauseTransition pause = new PauseTransition(Duration.millis(900));
        pause.setOnFinished(event -> tip.hide());
        pause.play();
    }

    private static void flashButton(Button anchor, String message) {
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        Tooltip tip = new Tooltip(message);
        tip.show(anchor, bounds.getMinX(), bounds.getMaxY() + 4);
        PauseTransition pause = new PauseTransition(Duration.millis(900));
        pause.setOnFinished(event -> tip.hide());
        pause.play();
    }

    private static boolean looksLikeJson(String text) {
        String trimmed = text.stripLeading();
        return trimmed.startsWith("{") || trimmed.startsWith("[");
    }

    private void renderEndStatus(StepResult result) {
        if (result == null) {
            endStatus.setText("Not run yet");
            return;
        }
        String text = result.state().name().toLowerCase();
        if (!result.message().isBlank()) {
            text += " — " + result.message();
        }
        endStatus.setText(text);
    }

    private void emitEnd() {
        if (loading || step == null || !step.isEnd()) {
            return;
        }
        Step.EndOutcome outcome = "Pass".equals(endOutcome.getValue())
                ? Step.EndOutcome.PASS
                : Step.EndOutcome.FAIL;
        Step next = step.withEnd(endName.getText(), outcome, endMessage.getText());
        step = next;
        callbacks.onStepChanged(next);
    }

    private void emit() {
        if (loading || step == null || step.isEnd()) {
            return;
        }
        int delayValue = 0;
        try {
            delayValue = delay.getText().isBlank() ? 0 : Integer.parseInt(delay.getText());
        } catch (NumberFormatException ignored) {
            delayValue = 0;
        }
        String chosen = policy.getValue();
        OnFailure onFailure = DEFAULT_POLICY.equals(chosen) || chosen == null ? null
                : "Stop".equals(chosen) ? OnFailure.STOP : OnFailure.CONTINUE;
        urlOverrideValue = urlOverride.getText().trim();
        Step next = new Step(step.id(), step.requestId(), name.getText(), extractorValues, assertionValues,
                headerValues, queryValues, urlOverrideValue, delayValue, onFailure, step.x(), step.y(), bodyValue)
                .withAuth(authEditor == null ? step.auth() : authEditor.getConfig());
        step = next;
        updateTabCounts();
        callbacks.onStepChanged(next);
    }
}
