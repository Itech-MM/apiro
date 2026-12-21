package io.github.itech_mm.apiro.ui.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.formatting.CodeFormatter;
import io.github.itech_framework.code_editor.formatting.FormatOptions;
import io.github.itech_framework.code_editor.internal.BuiltInFormatters;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.mock.MockEngine;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.BodyDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableCompletionProvider;
import io.github.itech_mm.apiro.ui.editor.VariableDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import io.github.itech_mm.apiro.ui.editor.VariableStyler;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.RuleFilter;
import io.github.itech_mm.apiro.ui.page.mocks.MockFilter.RuleSummary;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

@FxComponent("/views/components/mock-editor.fxml")
public class MockRuleEditorView {

    private static final VariableCompletionProvider COMPLETION = new VariableCompletionProvider();
    private static final VariableDiagnosticsProvider VARIABLE_DIAGNOSTICS = new VariableDiagnosticsProvider();
    private static final Comparator<Entry> CASE_ORDER = Comparator.comparing(Entry::toRule, MockEngine.RULE_ORDER);
    private static final double BODY_CONDITION_LEFT_WIDTH = 224;
    private static final double ICON_BUTTON_SM_WIDTH = 26;

    @FXML
    @Root
    private HBox root;

    @FXML
    private TextField searchField;

    @FXML
    private Button clearSearchButton;

    @FXML
    private HBox ruleFilterBar;

    @FXML
    private Label ruleSummaryLabel;

    @FXML
    private ListView<EndpointGroup> list;

    @FXML
    private Button upButton;

    @FXML
    private Button downButton;

    @FXML
    private VBox caseBar;

    @FXML
    private Label groupMethodLabel;

    @FXML
    private Label groupPathLabel;

    @FXML
    private Button casePrevButton;

    @FXML
    private Button caseNextButton;

    @FXML
    private Button newCaseButton;

    @FXML
    private Button duplicateButton;

    @FXML
    private Button deleteButton;

    @FXML
    private FlowPane caseTabsBox;

    @FXML
    private ScrollPane scroll;

    @FXML
    private VBox editor;

    @FXML
    private CheckBox enabledCheck;

    @FXML
    private Label sourceBadge;

    @FXML
    private Label driftBadge;

    @FXML
    private Label caseHeaderBadge;

    @FXML
    private TextField priorityField;

    @FXML
    private HBox shadowWarningBox;

    @FXML
    private Label shadowWarningLabel;

    @FXML
    private Button fixShadowButton;

    @FXML
    private HBox driftWarningBox;

    @FXML
    private Label driftWarningLabel;

    @FXML
    private Button viewDiffButton;

    @FXML
    private Button regenerateButton;

    @FXML
    private Button keepManualButton;

    @FXML
    private TextField nameField;

    @FXML
    private ComboBox<MethodChoice> methodCombo;

    @FXML
    private TextField pathField;

    @FXML
    private StackPane matchQueryHost;

    @FXML
    private StackPane matchHeadersHost;

    @FXML
    private TextField absentHeadersField;

    @FXML
    private VBox matchBodyBox;

    @FXML
    private Button prevResponseButton;

    @FXML
    private Label responseIndexLabel;

    @FXML
    private Button nextResponseButton;

    @FXML
    private Button addResponseButton;

    @FXML
    private Button removeResponseButton;

    @FXML
    private TextField statusField;

    @FXML
    private TextField delayField;

    @FXML
    private ComboBox<FailureChoice> failureCombo;

    @FXML
    private StackPane responseHeadersHost;

    @FXML
    private ComboBox<String> bodyLanguageCombo;

    @FXML
    private Button beautifyButton;

    @FXML
    private Label secretWarningLabel;

    @FXML
    private CodeEditor bodyEditor;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<KeyValueTableView> tables;

    private final List<Entry> allEntries = new ArrayList<>();
    private final List<EndpointGroup> allGroups = new ArrayList<>();
    private final ObservableList<EndpointGroup> visibleGroups = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper selectedId = new ReadOnlyStringWrapper("");
    private final List<BodyConditionRow> bodyConditionRows = new ArrayList<>();
    private final ToggleGroup caseTabGroup = new ToggleGroup();

    private KeyValueTableView matchQueryTable;
    private KeyValueTableView matchHeadersTable;
    private KeyValueTableView responseHeadersTable;

    private EndpointGroup currentGroup;
    private Entry current;
    private int responseIndex;
    private final Label listPlaceholder = new Label("No mock rules yet");
    private String filterText = "";
    private final ToggleGroup ruleFilterGroup = new ToggleGroup();
    private ToggleButton issuesFilterChip;
    private boolean loading;
    private boolean updatingList;
    private boolean updatingTabs;
    private Map<String, MockRule> shadowedRules = Map.of();
    private Runnable onChange = () -> {
    };

    @OnInit
    private void init() {
        root.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());

        matchQueryTable = tables.create();
        matchHeadersTable = tables.create();
        matchHeadersTable.enableHeaderAutocomplete();
        responseHeadersTable = tables.create();
        responseHeadersTable.enableHeaderAutocomplete();
        matchQueryHost.getChildren().setAll(matchQueryTable.getRoot());
        matchHeadersHost.getChildren().setAll(matchHeadersTable.getRoot());
        responseHeadersHost.getChildren().setAll(responseHeadersTable.getRoot());

        List<MethodChoice> methods = new ArrayList<>();
        methods.add(new MethodChoice(null));
        for (HttpMethod method : HttpMethod.values()) {
            methods.add(new MethodChoice(method));
        }
        methodCombo.setItems(FXCollections.observableArrayList(methods));

        List<FailureChoice> failures = new ArrayList<>();
        failures.add(new FailureChoice(null, "None (HTTP response)"));
        for (FailureKind kind : FailureKind.values()) {
            failures.add(new FailureChoice(kind, kind.name()));
        }
        failureCombo.setItems(FXCollections.observableArrayList(failures));

        bodyLanguageCombo.setItems(FXCollections.observableArrayList("json", "xml", "html", "plaintext"));
        bodyLanguageCombo.setValue("json");

        EditorStyle.applyInset(bodyEditor);
        bodyEditor.getStyleClass().add("override-editor");
        bodyEditor.setLanguage("json");
        bodyEditor.setCompletionProvider(COMPLETION);
        bodyEditor.setCompletionAutoOpen(true);
        bodyEditor.setCompletionMinChars(1);
        bodyEditor.setDiagnosticsProvider(new BodyDiagnosticsProvider(() -> bodyLanguageCombo.getValue(), VARIABLE_DIAGNOSTICS));
        VariableStyler.install(bodyEditor);

        listPlaceholder.getStyleClass().add("settings-page-hint");
        listPlaceholder.setWrapText(true);
        list.setPlaceholder(listPlaceholder);
        list.setItems(visibleGroups);
        list.setCellFactory(view -> new EndpointCell());
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, next) -> {
            if (!updatingList) {
                onGroupSelected(next);
            }
        });

        casePrevButton.setTooltip(new Tooltip("Move tied case earlier in match order"));
        caseNextButton.setTooltip(new Tooltip("Move tied case later in match order"));
        newCaseButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        duplicateButton.disableProperty().bind(selectedId.isEmpty());
        deleteButton.disableProperty().bind(selectedId.isEmpty());

        searchField.textProperty().addListener((obs, old, text) -> {
            String raw = text == null ? "" : text;
            boolean hasText = !raw.isEmpty();
            clearSearchButton.setVisible(hasText);
            clearSearchButton.setManaged(hasText);
            filterText = raw.trim().toLowerCase(Locale.ROOT);
            updateListPlaceholder(raw.trim());
            applyFilter(selectedId.get());
        });
        searchField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE && searchField.getText() != null && !searchField.getText().isEmpty()) {
                onClearSearch();
                event.consume();
            }
        });
        setupRuleFilterChips();
        updateListPlaceholder("");

        wireListeners();
        editor.setDisable(true);
        updateOrderButtons();
        updateCaseOrderButtons();
    }

    private void wireListeners() {
        enabledCheck.selectedProperty().addListener((obs, old, selected) -> {
            if (!loading && current != null) {
                current.enabled = selected;
                markEdited();
                refreshShadows();
                onChange.run();
            }
        });
        nameField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                current.name = text == null ? "" : text;
                markEdited();
                refreshActiveCaseVisuals();
                onChange.run();
            }
        });
        priorityField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                Integer parsed = tryParseInt(text);
                if (parsed != null) {
                    current.priority = parsed;
                }
                markEdited();
                applyFilter(current.id);
                onChange.run();
            }
        });
        methodCombo.valueProperty().addListener((obs, old, choice) -> {
            if (!loading && current != null && choice != null) {
                current.method = choice.method();
                markEdited();
                applyFilter(current.id);
                onChange.run();
            }
        });
        pathField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                current.path = text == null ? "" : text;
                markEdited();
                applyFilter(current.id);
                onChange.run();
            }
        });

        ListChangeListener<KeyValueRow> matchTableListener = change -> {
            if (!loading && current != null) {
                current.query = matchQueryTable.getItems();
                current.headers = matchHeadersTable.getItems();
                markEdited();
                updateSourceBadge(current);
                applyFilter(current.id);
                onChange.run();
            }
        };
        ListChangeListener<KeyValueRow> responseTableListener = change -> {
            if (!loading && current != null) {
                markEdited();
                onChange.run();
            }
        };
        matchQueryTable.getRows().addListener(matchTableListener);
        matchHeadersTable.getRows().addListener(matchTableListener);
        responseHeadersTable.getRows().addListener(responseTableListener);
        absentHeadersField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                current.absentHeaders = parseHeaderNames(text);
                markEdited();
                refreshShadows();
                onChange.run();
            }
        });

        statusField.textProperty().addListener((obs, old, text) -> onResponseEdited());
        delayField.textProperty().addListener((obs, old, text) -> onResponseEdited());
        failureCombo.valueProperty().addListener((obs, old, choice) -> {
            syncResponseMode();
            onResponseEdited();
        });
        bodyLanguageCombo.valueProperty().addListener((obs, old, lang) -> {
            if (lang != null) {
                bodyEditor.setLanguage(lang);
                bodyEditor.setDiagnosticsProvider(new BodyDiagnosticsProvider(() -> lang, VARIABLE_DIAGNOSTICS));
                beautifyButton.setDisable(!canBeautify(lang));
            }
        });
        bodyEditor.textProperty().addListener((obs, old, text) -> {
            updateSecretWarning(text);
            onResponseEdited();
        });
    }

    public void dispose() {
        if (matchQueryTable != null) {
            tables.release(matchQueryTable);
            matchQueryTable = null;
        }
        if (matchHeadersTable != null) {
            tables.release(matchHeadersTable);
            matchHeadersTable = null;
        }
        if (responseHeadersTable != null) {
            tables.release(responseHeadersTable);
            responseHeadersTable = null;
        }
    }

    public HBox getRoot() {
        return root;
    }

    public void setOnChange(Runnable next) {
        onChange = next == null ? () -> {
        } : next;
    }

    public ReadOnlyStringProperty selectedIdProperty() {
        return selectedId.getReadOnlyProperty();
    }

    public String selectedId() {
        return selectedId.get();
    }

    public void setFilter(String filter) {
        String raw = filter == null ? "" : filter;
        if (searchField != null && !Objects.equals(searchField.getText(), raw)) {
            searchField.setText(raw);
            return;
        }
        filterText = raw.trim().toLowerCase(Locale.ROOT);
        updateListPlaceholder(raw.trim());
        applyFilter(selectedId.get());
    }

    public void clearFilter() {
        boolean resetChip = selectedRuleFilter() != RuleFilter.ALL;
        if (resetChip && !ruleFilterGroup.getToggles().isEmpty()) {
            ruleFilterGroup.selectToggle(ruleFilterGroup.getToggles().get(0));
        }
        if (searchField != null && searchField.getText() != null && !searchField.getText().isEmpty()) {
            searchField.clear();
            return;
        }
        if (!filterText.isEmpty() || resetChip) {
            filterText = "";
            updateListPlaceholder("");
            applyFilter(selectedId.get());
        }
    }

    public void addRuleFromHit(String rawMethod, String rawPath) {
        clearFilter();
        HttpMethod method = MockFilter.parseMethod(rawMethod);
        String path = MockFilter.normalizeHitPath(rawPath);
        String name = MockFilter.defaultRuleNameForHit(rawMethod, rawPath);
        MockRule created = MockRule.of(name, MockMatch.of(method, path), MockResponse.of(200, "{}"));
        Entry entry = Entry.from(created);
        allEntries.add(entry);
        applyFilter(entry.id);
        nameField.requestFocus();
        nameField.selectAll();
        onChange.run();
    }

    @FXML
    private void onClearSearch() {
        searchField.clear();
        searchField.requestFocus();
    }

    private void setupRuleFilterChips() {
        if (ruleFilterBar == null) {
            return;
        }
        ruleFilterBar.getChildren().clear();
        for (RuleFilter filter : RuleFilter.values()) {
            ToggleButton chip = new ToggleButton(filter.label());
            chip.getStyleClass().add("filter-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(ruleFilterGroup);
            chip.setUserData(filter);
            chip.setFocusTraversable(false);
            chip.setOnAction(event -> {
                chip.setSelected(true);
                updateListPlaceholder(searchField == null ? "" : searchField.getText().trim());
                applyFilter(selectedId.get());
            });
            if (filter == RuleFilter.ISSUES) {
                issuesFilterChip = chip;
            }
            ruleFilterBar.getChildren().add(chip);
        }
        if (!ruleFilterGroup.getToggles().isEmpty()) {
            ruleFilterGroup.selectToggle(ruleFilterGroup.getToggles().get(0));
        }
    }

    private RuleFilter selectedRuleFilter() {
        Toggle selected = ruleFilterGroup.getSelectedToggle();
        return selected != null && selected.getUserData() instanceof RuleFilter filter ? filter : RuleFilter.ALL;
    }

    private void updateRuleSummary() {
        List<MockRule> rules = allEntries.stream().map(Entry::toRule).toList();
        RuleSummary summary = MockFilter.summarizeRules(rules, shadowedRules.keySet());
        if (issuesFilterChip != null) {
            issuesFilterChip.setText(summary.issueRules() > 0
                    ? "Issues (" + summary.issueRules() + ")"
                    : "Issues");
            issuesFilterChip.getStyleClass().remove("filter-chip-warning");
            if (summary.issueRules() > 0) {
                issuesFilterChip.getStyleClass().add("filter-chip-warning");
            }
        }
        if (ruleSummaryLabel != null) {
            if (summary.totalRules() == 0) {
                ruleSummaryLabel.setText("0 rules");
            } else {
                String base = summary.totalRules() + (summary.totalRules() == 1 ? " rule" : " rules")
                        + " · " + summary.enabledRules() + " enabled";
                String issues = summary.issueRules() > 0
                        ? " · " + summary.issueRules() + (summary.issueRules() == 1 ? " issue" : " issues")
                        : "";
                ruleSummaryLabel.setText(base + issues);
            }
        }
    }

    private void updateListPlaceholder(String rawQuery) {
        RuleFilter chipFilter = selectedRuleFilter();
        if ((rawQuery == null || rawQuery.isBlank()) && chipFilter == RuleFilter.ALL) {
            listPlaceholder.setText("No mock rules yet");
        } else if (rawQuery != null && !rawQuery.isBlank()) {
            listPlaceholder.setText("No rules match \"" + rawQuery + "\"");
        } else {
            listPlaceholder.setText("No " + chipFilter.label().toLowerCase(Locale.ROOT) + " rules");
        }
    }

    public void selectRule(String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        for (EndpointGroup group : visibleGroups) {
            for (Entry entry : group.cases()) {
                if (entry.id.equals(id)) {
                    updatingList = true;
                    try {
                        list.getSelectionModel().select(group);
                    } finally {
                        updatingList = false;
                    }
                    list.scrollTo(group);
                    selectGroup(group, entry);
                    return;
                }
            }
        }
    }

    public void setRules(List<MockRule> rules) {
        String keepId = selectedId.get();
        current = null;
        currentGroup = null;
        allEntries.clear();
        if (rules != null) {
            rules.forEach(rule -> allEntries.add(Entry.from(rule)));
        }
        applyFilter(keepId);
    }

    public List<MockRule> getRules() {
        store();
        return allEntries.stream().map(Entry::toRule).toList();
    }

    @FXML
    private void onAdd() {
        clearFilter();
        MockRule created = MockRule.of("New mock rule", MockMatch.of(HttpMethod.GET, "/"),
                MockResponse.of(200, "{}"));
        Entry entry = Entry.from(created);
        allEntries.add(entry);
        applyFilter(entry.id);
        nameField.requestFocus();
        nameField.selectAll();
        onChange.run();
    }

    @FXML
    private void onNewCase() {
        if (currentGroup == null) {
            onAdd();
            return;
        }
        store();
        EndpointKey key = currentGroup.key();
        MockRule created = MockRule.of("New case", MockMatch.of(key.method(), key.path()),
                MockResponse.of(200, "{}"));
        Entry entry = Entry.from(created);
        allEntries.add(entry);
        applyFilter(entry.id);
        nameField.requestFocus();
        nameField.selectAll();
        onChange.run();
    }

    @FXML
    private void onDuplicate() {
        if (current == null) {
            return;
        }
        store();
        MockRule base = current.toRule();
        MockRule copy = new MockRule(null, base.name().isBlank() ? "Mock rule copy" : base.name() + " copy",
                base.enabled(), base.priority(), MockRule.Source.MANUAL, "",
                base.match(), base.responses(), "", false);
        Entry entry = Entry.from(copy);
        int idx = allEntries.indexOf(current);
        allEntries.add(idx < 0 ? allEntries.size() : idx + 1, entry);
        applyFilter(entry.id);
        nameField.requestFocus();
        nameField.selectAll();
        onChange.run();
    }

    @FXML
    private void onDelete() {
        Entry target = current;
        if (target == null) {
            return;
        }
        String nextId = nextIdAfterDelete(target);
        current = null;
        allEntries.remove(target);
        applyFilter(nextId);
        onChange.run();
    }

    private String nextIdAfterDelete(Entry target) {
        if (currentGroup != null) {
            List<Entry> cases = currentGroup.cases();
            int caseIdx = cases.indexOf(target);
            if (caseIdx >= 0 && cases.size() > 1) {
                int fallback = caseIdx >= cases.size() - 1 ? caseIdx - 1 : caseIdx + 1;
                return cases.get(fallback).id;
            }
            int groupIdx = visibleGroups.indexOf(currentGroup);
            if (groupIdx >= 0 && visibleGroups.size() > 1) {
                int nextGroupIdx = groupIdx >= visibleGroups.size() - 1 ? groupIdx - 1 : groupIdx + 1;
                EndpointGroup nextGroup = visibleGroups.get(nextGroupIdx);
                if (!nextGroup.cases().isEmpty()) {
                    return nextGroup.cases().get(0).id;
                }
            }
        }
        return "";
    }

    @FXML
    private void onMoveUp() {
        moveGroup(-1);
    }

    @FXML
    private void onMoveDown() {
        moveGroup(1);
    }

    private void moveGroup(int delta) {
        if (currentGroup == null || !filterText.isEmpty()) {
            return;
        }
        int idx = allGroups.indexOf(currentGroup);
        int nextIdx = idx + delta;
        if (idx < 0 || nextIdx < 0 || nextIdx >= allGroups.size()) {
            return;
        }
        store();
        String keepId = current == null ? "" : current.id;
        List<EndpointGroup> reordered = new ArrayList<>(allGroups);
        EndpointGroup moving = reordered.get(idx);
        EndpointGroup other = reordered.get(nextIdx);
        reordered.set(idx, other);
        reordered.set(nextIdx, moving);

        Map<EndpointKey, List<Entry>> entriesByKey = new LinkedHashMap<>();
        for (Entry entry : allEntries) {
            entriesByKey.computeIfAbsent(keyOf(entry), ignored -> new ArrayList<>()).add(entry);
        }
        allEntries.clear();
        for (EndpointGroup group : reordered) {
            List<Entry> grouped = entriesByKey.get(group.key());
            if (grouped != null) {
                allEntries.addAll(grouped);
            }
        }
        applyFilter(keepId);
        onChange.run();
    }

    @FXML
    private void onMoveCaseEarlier() {
        moveCase(-1);
    }

    @FXML
    private void onMoveCaseLater() {
        moveCase(1);
    }

    private void moveCase(int delta) {
        if (currentGroup == null || current == null) {
            return;
        }
        store();
        List<Entry> cases = currentGroup.cases();
        int idx = cases.indexOf(current);
        int nextIdx = idx + delta;
        if (idx < 0 || nextIdx < 0 || nextIdx >= cases.size()) {
            return;
        }
        Entry neighbor = cases.get(nextIdx);
        if (CASE_ORDER.compare(current, neighbor) != 0) {
            return;
        }
        int posCurrent = allEntries.indexOf(current);
        int posNeighbor = allEntries.indexOf(neighbor);
        if (posCurrent < 0 || posNeighbor < 0) {
            return;
        }
        allEntries.set(posCurrent, neighbor);
        allEntries.set(posNeighbor, current);
        applyFilter(current.id);
        onChange.run();
    }

    @FXML
    private void onFixShadow() {
        if (current == null) {
            return;
        }
        MockRule blocker = shadowedRules.get(current.id);
        if (blocker == null) {
            return;
        }
        store();
        int targetPriority = blocker.priority() > Integer.MIN_VALUE
                ? blocker.priority() - 1
                : Integer.MIN_VALUE;
        current.priority = targetPriority;
        loading = true;
        try {
            priorityField.setText(Integer.toString(targetPriority));
        } finally {
            loading = false;
        }
        markEdited();
        applyFilter(current.id);
        onChange.run();
    }

    @FXML
    private void onViewDiff() {
        if (current == null || current.drift != MockRule.Drift.OUT_OF_DATE || current.latestManifest == null) {
            return;
        }
        store();
        Stage owner = root.getScene() != null && root.getScene().getWindow() instanceof Stage stage ? stage : null;
        MockDiffDialog.show(owner, current.toRule(), this::onRegenerate);
    }

    @FXML
    private void onRegenerate() {
        if (current == null || current.latestManifest == null) {
            return;
        }
        store();
        MockRule regenerated = current.toRule().regenerated();
        current.name = regenerated.name();
        current.source = regenerated.source();
        current.endpointId = regenerated.endpointId();
        current.generatedHash = regenerated.generatedHash();
        current.edited = false;
        current.drift = MockRule.Drift.NONE;
        current.latestManifest = null;
        current.method = regenerated.match().method();
        current.path = regenerated.match().path();
        current.query = new ArrayList<>(regenerated.match().query());
        current.headers = new ArrayList<>(regenerated.match().headers());
        current.absentHeaders = new ArrayList<>(regenerated.match().absentHeaders());
        current.bodyConditions = new ArrayList<>(regenerated.match().body());
        current.responses = new ArrayList<>(regenerated.responses());

        loading = true;
        try {
            nameField.setText(current.name);
            methodCombo.setValue(methodChoice(current.method));
            pathField.setText(current.path);
            matchQueryTable.setItems(current.query);
            matchHeadersTable.setItems(current.headers);
            absentHeadersField.setText(String.join(", ", current.absentHeaders));
            setBodyConditions(current.bodyConditions);
            responseIndex = 0;
            loadCurrentResponse();
        } finally {
            loading = false;
        }
        updateSourceBadge(current);
        updateDriftWarning();
        applyFilter(current.id);
        onChange.run();
    }

    @FXML
    private void onConvertToManual() {
        if (current == null) {
            return;
        }
        store();
        current.source = MockRule.Source.MANUAL;
        current.endpointId = "";
        current.generatedHash = "";
        current.edited = false;
        current.drift = MockRule.Drift.NONE;
        current.latestManifest = null;
        updateSourceBadge(current);
        updateDriftWarning();
        refreshActiveCaseVisuals();
        onChange.run();
    }

    @FXML
    private void onAddBodyCondition() {
        if (current == null) {
            return;
        }
        addBodyConditionRow(new Assertion(Assertion.Source.JSON_PATH, "$.id", Assertion.Operator.EQUALS, ""));
        storeBodyConditions();
        markEdited();
        applyFilter(current.id);
        onChange.run();
    }

    @FXML
    private void onPrevResponse() {
        if (current == null || responseIndex <= 0) {
            return;
        }
        storeResponse();
        responseIndex--;
        loadCurrentResponse();
    }

    @FXML
    private void onNextResponse() {
        if (current == null || responseIndex >= current.responses.size() - 1) {
            return;
        }
        storeResponse();
        responseIndex++;
        loadCurrentResponse();
    }

    @FXML
    private void onAddResponse() {
        if (current == null) {
            return;
        }
        storeResponse();
        current.responses.add(MockResponse.of(200, "{}"));
        responseIndex = current.responses.size() - 1;
        loadCurrentResponse();
        markEdited();
        refreshActiveCaseVisuals();
        onChange.run();
    }

    @FXML
    private void onRemoveResponse() {
        if (current == null || current.responses.isEmpty()) {
            return;
        }
        current.responses.remove(responseIndex);
        if (responseIndex >= current.responses.size()) {
            responseIndex = Math.max(0, current.responses.size() - 1);
        }
        loadCurrentResponse();
        markEdited();
        refreshActiveCaseVisuals();
        onChange.run();
    }

    @FXML
    private void onBeautify() {
        if ("xml".equals(bodyLanguageCombo.getValue())) {
            XmlPretty.format(bodyEditor.getText()).ifPresent(bodyEditor::setText);
            return;
        }
        CodeFormatter formatter = BuiltInFormatters.forLanguage(bodyEditor.getLanguageDefinition());
        if (formatter == null) {
            return;
        }
        bodyEditor.applyEdits(formatter.format(bodyEditor.getText(),
                new FormatOptions(bodyEditor.getTabSize(), bodyEditor.isInsertSpaces())));
    }

    private static boolean canBeautify(String lang) {
        return "json".equals(lang) || "xml".equals(lang);
    }

    private void rebuildGroups() {
        if (current != null && !loading) {
            current.query = matchQueryTable.getItems();
            current.headers = matchHeadersTable.getItems();
            current.absentHeaders = parseHeaderNames(absentHeadersField.getText());
            storeBodyConditions();
        }
        shadowedRules = MockRules.shadowedBy(allEntries.stream().map(Entry::toRule).toList());
        Map<EndpointKey, List<Entry>> grouped = new LinkedHashMap<>();
        for (Entry entry : allEntries) {
            grouped.computeIfAbsent(keyOf(entry), ignored -> new ArrayList<>()).add(entry);
        }
        allGroups.clear();
        grouped.forEach((key, entries) -> {
            entries.sort(CASE_ORDER);
            allGroups.add(new EndpointGroup(key, List.copyOf(entries)));
        });
    }

    private void applyFilter(String preferRuleId) {
        rebuildGroups();
        List<EndpointGroup> filtered = allGroups.stream().filter(this::matchesGroupFilter).toList();

        EndpointGroup targetGroup = null;
        Entry targetCase = null;
        if (preferRuleId != null && !preferRuleId.isBlank()) {
            for (EndpointGroup group : filtered) {
                for (Entry entry : group.cases()) {
                    if (entry.id.equals(preferRuleId)) {
                        targetGroup = group;
                        targetCase = entry;
                        break;
                    }
                }
                if (targetGroup != null) {
                    break;
                }
            }
        }
        if (targetGroup == null && currentGroup != null) {
            EndpointKey previousKey = currentGroup.key();
            for (EndpointGroup group : filtered) {
                if (group.key().equals(previousKey)) {
                    targetGroup = group;
                    targetCase = group.cases().isEmpty() ? null : group.cases().get(0);
                    break;
                }
            }
        }
        if (targetGroup == null && !filtered.isEmpty()) {
            targetGroup = filtered.get(0);
            targetCase = targetGroup.cases().isEmpty() ? null : targetGroup.cases().get(0);
        }

        updatingList = true;
        try {
            visibleGroups.setAll(filtered);
            if (targetGroup != null) {
                list.getSelectionModel().select(targetGroup);
            } else {
                list.getSelectionModel().clearSelection();
            }
        } finally {
            updatingList = false;
        }
        selectGroup(targetGroup, targetCase);
        updateRuleSummary();
    }

    private void onGroupSelected(EndpointGroup nextGroup) {
        if (nextGroup == null) {
            selectGroup(null, null);
            return;
        }
        Entry preferred = current != null && nextGroup.cases().contains(current)
                ? current
                : (nextGroup.cases().isEmpty() ? null : nextGroup.cases().get(0));
        selectGroup(nextGroup, preferred);
    }

    private void selectGroup(EndpointGroup group, Entry caseEntry) {
        currentGroup = group;
        if (group == null) {
            caseBar.setVisible(false);
            caseBar.setManaged(false);
            caseTabsBox.getChildren().clear();
            caseTabGroup.getToggles().clear();
            selectCase(null);
            updateOrderButtons();
            updateCaseOrderButtons();
            return;
        }
        caseBar.setVisible(true);
        caseBar.setManaged(true);
        applyMethodTag(groupMethodLabel, group.key().method());
        groupPathLabel.setText(group.key().path());
        Entry chosen = caseEntry != null && group.cases().contains(caseEntry)
                ? caseEntry
                : (group.cases().isEmpty() ? null : group.cases().get(0));
        if (current != chosen) {
            selectCase(chosen);
        } else {
            updateShadowWarning();
        }
        rebuildCaseTabs(group, chosen);
        list.refresh();
        updateOrderButtons();
        updateCaseOrderButtons();
    }

    private void rebuildCaseTabs(EndpointGroup group, Entry selectedCase) {
        updatingTabs = true;
        try {
            caseTabsBox.getChildren().clear();
            caseTabGroup.getToggles().clear();
            for (Entry entry : group.cases()) {
                ToggleButton tab = createCaseTab(entry);
                tab.setToggleGroup(caseTabGroup);
                if (entry == selectedCase) {
                    tab.setSelected(true);
                }
                caseTabsBox.getChildren().add(tab);
            }
        } finally {
            updatingTabs = false;
        }
    }

    private ToggleButton createCaseTab(Entry entry) {
        Label nameLabel = new Label();
        nameLabel.getStyleClass().add("mock-case-tab-name");
        nameLabel.setMinWidth(0);
        nameLabel.setMaxWidth(220);
        Label statusLabel = new Label();
        statusLabel.getStyleClass().add("mock-case-tab-status");
        statusLabel.setMinWidth(Region.USE_PREF_SIZE);
        Label shadowDot = new Label("!");
        shadowDot.getStyleClass().add("mock-case-tab-shadow");
        shadowDot.setMinWidth(Region.USE_PREF_SIZE);
        HBox box = new HBox(6, shadowDot, nameLabel, statusLabel);
        box.setAlignment(Pos.CENTER_LEFT);

        ToggleButton tab = new ToggleButton();
        tab.getStyleClass().add("mock-case-tab");
        tab.setGraphic(box);
        tab.setUserData(entry);
        updateCaseTabNode(tab, entry);

        tab.setOnAction(event -> {
            if (updatingTabs) {
                return;
            }
            if (!tab.isSelected()) {
                tab.setSelected(true);
                return;
            }
            if (current != entry) {
                selectCase(entry);
                updateShadowWarning();
                updateCaseOrderButtons();
                list.refresh();
            }
        });
        return tab;
    }

    private void updateCaseTabNode(ToggleButton tab, Entry entry) {
        if (!(tab.getGraphic() instanceof HBox box) || box.getChildren().size() < 3) {
            return;
        }
        Label shadowDot = (Label) box.getChildren().get(0);
        Label nameLabel = (Label) box.getChildren().get(1);
        Label statusLabel = (Label) box.getChildren().get(2);

        String title = entry.name.isBlank() ? "Case" : entry.name;
        nameLabel.setText(title);
        statusLabel.setText(entry.enabled ? responseSummary(entry.responses) : "OFF");
        boolean shadowed = shadowedRules.containsKey(entry.id);
        boolean drifted = entry.drift != MockRule.Drift.NONE;
        boolean warn = shadowed || drifted;
        shadowDot.setVisible(warn);
        shadowDot.setManaged(warn);
        if (drifted && shadowed) {
            shadowDot.setTooltip(new Tooltip(driftText(entry.drift) + " and shadowed"));
        } else if (drifted) {
            shadowDot.setTooltip(new Tooltip(driftText(entry.drift)));
        } else if (shadowed) {
            shadowDot.setTooltip(new Tooltip("Shadowed by another rule"));
        } else {
            shadowDot.setTooltip(null);
        }

        tab.getStyleClass().remove("mock-case-tab-disabled");
        if (!entry.enabled) {
            tab.getStyleClass().add("mock-case-tab-disabled");
        }
    }

    private void refreshActiveCaseVisuals() {
        for (Node node : caseTabsBox.getChildren()) {
            if (node instanceof ToggleButton tab && tab.getUserData() instanceof Entry entry) {
                updateCaseTabNode(tab, entry);
            }
        }
        list.refresh();
    }

    private boolean matchesGroupFilter(EndpointGroup group) {
        RuleFilter chipFilter = selectedRuleFilter();
        boolean matchesChip = chipFilter == RuleFilter.ALL || group.cases().stream()
                .anyMatch(entry -> MockFilter.matchesRuleFilter(entry.toRule(),
                        shadowedRules.containsKey(entry.id), chipFilter));
        if (!matchesChip) {
            return false;
        }
        if (filterText.isEmpty()) {
            return true;
        }
        String method = group.key().method() == null ? "any" : group.key().method().name().toLowerCase(Locale.ROOT);
        if (group.key().path().toLowerCase(Locale.ROOT).contains(filterText) || method.contains(filterText)) {
            return true;
        }
        return group.cases().stream().anyMatch(this::matchesFilter);
    }

    private boolean matchesFilter(Entry entry) {
        if (filterText.isEmpty()) {
            return true;
        }
        String method = entry.method == null ? "any" : entry.method.name().toLowerCase(Locale.ROOT);
        String sourceLabel = entry.source == MockRule.Source.MANIFEST
                ? "manifest generated"
                : entry.source.name().toLowerCase(Locale.ROOT);
        String driftLabel = switch (entry.drift) {
            case NONE -> "";
            case OUT_OF_DATE -> "out of date out_of_date drift";
            case ENDPOINT_REMOVED -> "endpoint removed endpoint_removed";
        };
        String caseHeader = caseHeaderOf(entry).orElse("").toLowerCase(Locale.ROOT);
        if (entry.name.toLowerCase(Locale.ROOT).contains(filterText)
                || entry.path.toLowerCase(Locale.ROOT).contains(filterText)
                || method.contains(filterText)
                || sourceLabel.contains(filterText)
                || driftLabel.contains(filterText)
                || (!caseHeader.isEmpty() && ("forced".contains(filterText) || caseHeader.contains(filterText)))) {
            return true;
        }
        for (MockResponse response : entry.responses) {
            if (Integer.toString(response.status()).contains(filterText)) {
                return true;
            }
            if (response.failure() != null && response.failure().name().toLowerCase(Locale.ROOT).contains(filterText)) {
                return true;
            }
        }
        return false;
    }

    private void selectCase(Entry next) {
        store();
        current = next;
        responseIndex = 0;
        loading = true;
        try {
            editor.setDisable(next == null);
            if (next == null) {
                enabledCheck.setSelected(false);
                updateSourceBadge(null);
                priorityField.setText("");
                nameField.setText("");
                methodCombo.setValue(methodChoice(null));
                pathField.setText("");
                matchQueryTable.setItems(List.of());
                matchHeadersTable.setItems(List.of());
                absentHeadersField.setText("");
                setBodyConditions(List.of());
                loadCurrentResponse();
            } else {
                enabledCheck.setSelected(next.enabled);
                updateSourceBadge(next);
                priorityField.setText(Integer.toString(next.priority));
                nameField.setText(next.name);
                methodCombo.setValue(methodChoice(next.method));
                pathField.setText(next.path);
                matchQueryTable.setItems(next.query);
                matchHeadersTable.setItems(next.headers);
                absentHeadersField.setText(String.join(", ", next.absentHeaders));
                setBodyConditions(next.bodyConditions);
                loadCurrentResponse();
                scroll.setVvalue(0);
            }
        } finally {
            loading = false;
        }
        selectedId.set(next == null ? "" : next.id);
        updateShadowWarning();
        updateDriftWarning();
    }

    private void loadCurrentResponse() {
        boolean prevLoading = loading;
        loading = true;
        try {
            int total = current == null ? 0 : current.responses.size();
            boolean hasResponse = current != null && total > 0;
            if (!hasResponse) {
                responseIndex = 0;
                responseIndexLabel.setText("Response 0 of 0");
                prevResponseButton.setDisable(true);
                nextResponseButton.setDisable(true);
                removeResponseButton.setDisable(true);
                statusField.setText("200");
                delayField.setText("0");
                failureCombo.setValue(failureChoice(null));
                responseHeadersTable.setItems(List.of());
                bodyEditor.setText("");
                updateSecretWarning("");
            } else {
                responseIndex = Math.max(0, Math.min(responseIndex, total - 1));
                MockResponse resp = current.responses.get(responseIndex);
                responseIndexLabel.setText("Response " + (responseIndex + 1) + " of " + total);
                prevResponseButton.setDisable(responseIndex <= 0);
                nextResponseButton.setDisable(responseIndex >= total - 1);
                removeResponseButton.setDisable(false);
                statusField.setText(Integer.toString(resp.status()));
                delayField.setText(Long.toString(resp.delayMillis()));
                failureCombo.setValue(failureChoice(resp.failure()));
                responseHeadersTable.setItems(resp.headers());
                String lang = detectLanguage(resp);
                bodyLanguageCombo.setValue(lang);
                bodyEditor.setLanguage(lang);
                bodyEditor.setDiagnosticsProvider(new BodyDiagnosticsProvider(() -> lang, VARIABLE_DIAGNOSTICS));
                beautifyButton.setDisable(!canBeautify(lang));
                bodyEditor.setText(resp.body());
                updateSecretWarning(resp.body());
            }
            syncResponseMode();
        } finally {
            loading = prevLoading;
        }
    }

    private void syncResponseMode() {
        boolean hasResponse = current != null && !current.responses.isEmpty();
        FailureChoice failure = failureCombo.getValue();
        boolean failed = failure != null && failure.kind() != null;
        statusField.setDisable(!hasResponse || failed);
        delayField.setDisable(!hasResponse);
        failureCombo.setDisable(!hasResponse);
        responseHeadersTable.getRoot().setDisable(!hasResponse || failed);
        bodyLanguageCombo.setDisable(!hasResponse || failed);
        beautifyButton.setDisable(!hasResponse || failed || !canBeautify(bodyLanguageCombo.getValue()));
        bodyEditor.setDisable(!hasResponse || failed);
    }

    private void onResponseEdited() {
        if (loading || current == null || current.responses.isEmpty()) {
            return;
        }
        storeResponse();
        markEdited();
        refreshActiveCaseVisuals();
        onChange.run();
    }

    private void store() {
        if (current == null) {
            return;
        }
        current.enabled = enabledCheck.isSelected();
        current.name = nameField.getText() == null ? "" : nameField.getText();
        Integer p = tryParseInt(priorityField.getText());
        if (p != null) {
            current.priority = p;
        }
        MethodChoice methodChoice = methodCombo.getValue();
        current.method = methodChoice == null ? null : methodChoice.method();
        current.path = pathField.getText() == null ? "" : pathField.getText();
        current.query = matchQueryTable.getItems();
        current.headers = matchHeadersTable.getItems();
        current.absentHeaders = parseHeaderNames(absentHeadersField.getText());
        storeBodyConditions();
        storeResponse();
    }

    private void storeResponse() {
        if (current == null || current.responses.isEmpty()) {
            return;
        }
        if (responseIndex < 0 || responseIndex >= current.responses.size()) {
            return;
        }
        MockResponse existing = current.responses.get(responseIndex);
        int status = parsePositiveInt(statusField.getText(), existing.status());
        long delay = parseNonNegativeLong(delayField.getText(), existing.delayMillis());
        FailureChoice failureChoice = failureCombo.getValue();
        FailureKind failure = failureChoice == null ? null : failureChoice.kind();
        List<KeyValue> headers = responseHeadersTable.getItems();
        String editedBody = bodyEditor.getText() == null ? "" : bodyEditor.getText();
        String body = MockRules.normalizeLineEndings(editedBody)
                .equals(MockRules.normalizeLineEndings(existing.body()))
                ? existing.body()
                : editedBody;
        current.responses.set(responseIndex, new MockResponse(status, headers, body, delay, failure));
    }

    private void storeBodyConditions() {
        if (current == null) {
            return;
        }
        current.bodyConditions = bodyConditionRows.stream()
                .map(BodyConditionRow::value)
                .toList();
    }

    private void setBodyConditions(List<Assertion> conditions) {
        matchBodyBox.getChildren().clear();
        bodyConditionRows.clear();
        if (conditions != null) {
            conditions.forEach(this::addBodyConditionRow);
        }
    }

    private void addBodyConditionRow(Assertion assertion) {
        BodyConditionRow row = new BodyConditionRow(assertion);
        bodyConditionRows.add(row);
        matchBodyBox.getChildren().add(row.box);
    }

    private static List<String> parseHeaderNames(String text) {
        List<String> names = new ArrayList<>();
        if (text != null) {
            for (String part : text.split(",")) {
                String name = part.trim();
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private void markEdited() {
        if (current != null && current.source == MockRule.Source.MANIFEST && !current.edited) {
            current.edited = true;
            updateSourceBadge(current);
        }
    }

    private void updateSourceBadge(Entry entry) {
        if (entry == null) {
            sourceBadge.setText("");
            sourceBadge.setVisible(false);
            sourceBadge.setManaged(false);
            driftBadge.setText("");
            driftBadge.setVisible(false);
            driftBadge.setManaged(false);
            caseHeaderBadge.setText("");
            caseHeaderBadge.setTooltip(null);
            caseHeaderBadge.setVisible(false);
            caseHeaderBadge.setManaged(false);
            return;
        }
        String text = switch (entry.source) {
            case MANUAL -> "Manual";
            case CAPTURED -> "Captured";
            case MANIFEST -> entry.edited ? "Generated (edited)" : "Generated";
        };
        sourceBadge.setText(text);
        sourceBadge.setVisible(true);
        sourceBadge.setManaged(true);

        driftBadge.getStyleClass().removeAll("mock-drift-pill", "mock-drift-removed-pill");
        if (entry.drift == MockRule.Drift.OUT_OF_DATE) {
            driftBadge.setText("Out of date");
            driftBadge.getStyleClass().add("mock-drift-pill");
            driftBadge.setVisible(true);
            driftBadge.setManaged(true);
        } else if (entry.drift == MockRule.Drift.ENDPOINT_REMOVED) {
            driftBadge.setText("Endpoint removed");
            driftBadge.getStyleClass().addAll("mock-drift-pill", "mock-drift-removed-pill");
            driftBadge.setVisible(true);
            driftBadge.setManaged(true);
        } else {
            driftBadge.setText("");
            driftBadge.setVisible(false);
            driftBadge.setManaged(false);
        }

        Optional<String> caseHeader = caseHeaderOf(entry);
        if (caseHeader.isPresent()) {
            caseHeaderBadge.setText("Forced by header: " + caseHeader.get());
            caseHeaderBadge.setTooltip(new Tooltip("Matches when header X-Mock-Case is " + caseHeader.get()));
            caseHeaderBadge.setVisible(true);
            caseHeaderBadge.setManaged(true);
        } else {
            caseHeaderBadge.setText("");
            caseHeaderBadge.setTooltip(null);
            caseHeaderBadge.setVisible(false);
            caseHeaderBadge.setManaged(false);
        }
    }

    private static Optional<String> caseHeaderOf(Entry entry) {
        if (entry == null || entry.headers == null) {
            return Optional.empty();
        }
        for (KeyValue header : entry.headers) {
            if (header.enabled() && "X-Mock-Case".equalsIgnoreCase(header.key().trim())
                    && !header.value().isBlank()) {
                return Optional.of(header.value().trim());
            }
        }
        return Optional.empty();
    }

    private void updateOrderButtons() {
        int idx = currentGroup == null ? -1 : allGroups.indexOf(currentGroup);
        boolean unfiltered = filterText.isEmpty();
        upButton.setDisable(!unfiltered || idx <= 0);
        downButton.setDisable(!unfiltered || idx < 0 || idx >= allGroups.size() - 1);
    }

    private void updateCaseOrderButtons() {
        boolean canMoveEarlier = false;
        boolean canMoveLater = false;
        if (currentGroup != null && current != null) {
            List<Entry> cases = currentGroup.cases();
            int idx = cases.indexOf(current);
            if (idx > 0 && CASE_ORDER.compare(cases.get(idx - 1), current) == 0) {
                canMoveEarlier = true;
            }
            if (idx >= 0 && idx < cases.size() - 1 && CASE_ORDER.compare(current, cases.get(idx + 1)) == 0) {
                canMoveLater = true;
            }
        }
        casePrevButton.setDisable(!canMoveEarlier);
        caseNextButton.setDisable(!canMoveLater);
    }

    private void updateSecretWarning(String body) {
        Optional<String> warning = MockRules.looksLikeSecret(body);
        secretWarningLabel.setText(warning.orElse(""));
        secretWarningLabel.setVisible(warning.isPresent());
        secretWarningLabel.setManaged(warning.isPresent());
    }

    private void refreshShadows() {
        if (current != null && !loading) {
            current.query = matchQueryTable.getItems();
            current.headers = matchHeadersTable.getItems();
            current.absentHeaders = parseHeaderNames(absentHeadersField.getText());
            storeBodyConditions();
        }
        shadowedRules = MockRules.shadowedBy(allEntries.stream().map(Entry::toRule).toList());
        updateShadowWarning();
        refreshActiveCaseVisuals();
        updateRuleSummary();
    }

    private void updateShadowWarning() {
        if (current == null) {
            shadowWarningLabel.setText("");
            shadowWarningBox.setVisible(false);
            shadowWarningBox.setManaged(false);
            return;
        }
        MockRule blocker = shadowedRules.get(current.id);
        if (blocker == null) {
            shadowWarningLabel.setText("");
            shadowWarningBox.setVisible(false);
            shadowWarningBox.setManaged(false);
            return;
        }
        String blockerName = blocker.name().isBlank() ? blocker.match().path() : blocker.name();
        shadowWarningLabel.setText("Shadowed by \"" + blockerName
                + "\": add Query/Header/Body conditions or lower the priority number so this rule can match.");
        shadowWarningBox.setVisible(true);
        shadowWarningBox.setManaged(true);
    }

    private void updateDriftWarning() {
        if (current == null || current.drift == MockRule.Drift.NONE) {
            driftWarningLabel.setText("");
            driftWarningBox.getStyleClass().remove("mock-drift-removed");
            driftWarningBox.setVisible(false);
            driftWarningBox.setManaged(false);
            return;
        }
        driftWarningBox.getStyleClass().remove("mock-drift-removed");
        if (current.drift == MockRule.Drift.OUT_OF_DATE) {
            driftWarningLabel.setText(
                    "Manifest changed after this rule was edited. Review the diff, regenerate to adopt the latest contract, or convert to manual.");
            boolean hasSnapshot = current.latestManifest != null;
            viewDiffButton.setVisible(hasSnapshot);
            viewDiffButton.setManaged(hasSnapshot);
            regenerateButton.setVisible(hasSnapshot);
            regenerateButton.setManaged(hasSnapshot);
            keepManualButton.setVisible(true);
            keepManualButton.setManaged(true);
        } else {
            driftWarningBox.getStyleClass().add("mock-drift-removed");
            driftWarningLabel.setText(
                    "Endpoint no longer exists in the manifest. Kept in your project; convert to manual to detach or delete if unused.");
            viewDiffButton.setVisible(false);
            viewDiffButton.setManaged(false);
            regenerateButton.setVisible(false);
            regenerateButton.setManaged(false);
            keepManualButton.setVisible(true);
            keepManualButton.setManaged(true);
        }
        driftWarningBox.setVisible(true);
        driftWarningBox.setManaged(true);
    }

    private static String driftText(MockRule.Drift drift) {
        return switch (drift) {
            case OUT_OF_DATE -> "Out of date with manifest";
            case ENDPOINT_REMOVED -> "Endpoint removed from manifest";
            case NONE -> "";
        };
    }

    private static void applyMethodTag(Label label, HttpMethod method) {
        label.getStyleClass().removeIf(cls -> cls.startsWith("method-") && !cls.equals("method-tag"));
        label.getStyleClass().remove("mock-method-any");
        if (method == null) {
            label.setText("ANY");
            label.getStyleClass().add("mock-method-any");
        } else {
            label.setText(method.shortLabel());
            label.getStyleClass().add("method-" + method.name().toLowerCase(Locale.ROOT));
        }
    }

    private static String responseSummary(List<MockResponse> responses) {
        if (responses.isEmpty()) {
            return "—";
        }
        MockResponse first = responses.get(0);
        String base = first.failure() != null ? first.failure().name() : Integer.toString(first.status());
        return responses.size() > 1 ? base + " +" + (responses.size() - 1) : base;
    }

    private static EndpointKey keyOf(Entry entry) {
        return new EndpointKey(entry.method, MockRules.normalizeTargetPath(entry.path));
    }

    private MethodChoice methodChoice(HttpMethod method) {
        return methodCombo.getItems().stream()
                .filter(choice -> choice.method() == method)
                .findFirst()
                .orElse(methodCombo.getItems().get(0));
    }

    private FailureChoice failureChoice(FailureKind kind) {
        return failureCombo.getItems().stream()
                .filter(choice -> choice.kind() == kind)
                .findFirst()
                .orElse(failureCombo.getItems().get(0));
    }

    public static String detectLanguage(MockResponse response) {
        for (KeyValue header : response.headers()) {
            if ("content-type".equalsIgnoreCase(header.key())) {
                String value = header.value().toLowerCase(Locale.ROOT);
                if (value.contains("json")) {
                    return "json";
                }
                if (value.contains("xml")) {
                    return "xml";
                }
                if (value.contains("html")) {
                    return "html";
                }
                if (value.contains("text/plain")) {
                    return "plaintext";
                }
            }
        }
        String trimmed = response.body().trim();
        if (trimmed.isEmpty() || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return "json";
        }
        if (trimmed.startsWith("<")) {
            return trimmed.toLowerCase(Locale.ROOT).contains("<html") ? "html" : "xml";
        }
        return "plaintext";
    }

    private static Integer tryParseInt(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int parsePositiveInt(String text, int fallback) {
        Integer parsed = tryParseInt(text);
        return parsed != null && parsed > 0 ? parsed : fallback;
    }

    private static long parseNonNegativeLong(String text, long fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(0L, Long.parseLong(text.trim()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private record EndpointKey(HttpMethod method, String path) {
    }

    private record EndpointGroup(EndpointKey key, List<Entry> cases) {
    }

    private record MethodChoice(HttpMethod method) {
        @Override
        public String toString() {
            return method == null ? "ANY" : method.name();
        }
    }

    private record FailureChoice(FailureKind kind, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private final class BodyConditionRow {

        final ComboBox<Assertion.Source> source = new ComboBox<>(
                FXCollections.observableArrayList(Assertion.Source.JSON_PATH, Assertion.Source.BODY,
                        Assertion.Source.HEADER));
        final TextField expression = new TextField();
        final ComboBox<Assertion.Operator> operator = new ComboBox<>(
                FXCollections.observableArrayList(Assertion.Operator.values()));
        final VariableField expected = new VariableField();
        final Button remove = new Button();
        final VBox box;

        BodyConditionRow(Assertion assertion) {
            if (!source.getItems().contains(assertion.source())) {
                source.getItems().add(assertion.source());
            }
            source.setValue(assertion.source());
            expression.setText(assertion.expression());
            operator.setValue(assertion.operator());
            expected.setText(assertion.expected());
            expression.getStyleClass().add("kv-field");
            expected.getStyleClass().add("kv-field");
            source.getStyleClass().add("field-combo");
            operator.getStyleClass().add("field-combo");
            source.setMinWidth(BODY_CONDITION_LEFT_WIDTH);
            source.setPrefWidth(BODY_CONDITION_LEFT_WIDTH);
            source.setMaxWidth(BODY_CONDITION_LEFT_WIDTH);
            operator.setMinWidth(BODY_CONDITION_LEFT_WIDTH);
            operator.setPrefWidth(BODY_CONDITION_LEFT_WIDTH);
            operator.setMaxWidth(BODY_CONDITION_LEFT_WIDTH);
            expression.setMinWidth(0);
            expected.setMinWidth(0);
            Region closeIcon = new Region();
            closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            remove.setGraphic(closeIcon);
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            HBox.setHgrow(expression, Priority.ALWAYS);
            HBox.setHgrow(expected, Priority.ALWAYS);
            HBox first = new HBox(8, source, expression, remove);
            Region gap = new Region();
            gap.setMinWidth(ICON_BUTTON_SM_WIDTH);
            gap.setPrefWidth(ICON_BUTTON_SM_WIDTH);
            gap.setMaxWidth(ICON_BUTTON_SM_WIDTH);
            HBox second = new HBox(8, operator, expected, gap);
            first.setAlignment(Pos.CENTER_LEFT);
            second.setAlignment(Pos.CENTER_LEFT);
            box = new VBox(4, first, second);
            box.getStyleClass().add("assertion-row");
            syncEnabled();

            source.valueProperty().addListener((obs, oldValue, newValue) -> {
                syncEnabled();
                onConditionChange();
            });
            operator.valueProperty().addListener((obs, oldValue, newValue) -> {
                syncEnabled();
                onConditionChange();
            });
            expression.textProperty().addListener((obs, oldValue, newValue) -> onConditionChange());
            expected.valueProperty().addListener((obs, oldValue, newValue) -> onConditionChange());
            remove.setOnAction(event -> {
                bodyConditionRows.remove(this);
                matchBodyBox.getChildren().remove(box);
                onConditionChange();
            });
        }

        private void onConditionChange() {
            if (!loading && current != null) {
                storeBodyConditions();
                markEdited();
                applyFilter(current.id);
                onChange.run();
            }
        }

        private void syncEnabled() {
            Assertion.Source currentSource = source.getValue();
            expression.setDisable(currentSource != Assertion.Source.JSON_PATH && currentSource != Assertion.Source.HEADER);
            if (currentSource == Assertion.Source.JSON_PATH) {
                expression.setPromptText("$.field.path");
            } else if (currentSource == Assertion.Source.HEADER) {
                expression.setPromptText("Header name");
            } else {
                expression.setPromptText("");
            }
            Assertion.Operator op = operator.getValue();
            expected.setDisable(op == Assertion.Operator.EXISTS || op == Assertion.Operator.NOT_EXISTS);
        }

        Assertion value() {
            return new Assertion(source.getValue(), expression.getText(), operator.getValue(), expected.getText());
        }
    }

    private final class EndpointCell extends ListCell<EndpointGroup> {

        private final Label methodLabel = new Label();
        private final Label pathLabel = new Label();
        private final Label driftLabel = new Label();
        private final Label shadowLabel = new Label("SHADOWED");
        private final Label statusLabel = new Label();
        private final Label metaLabel = new Label();
        private final VBox card;

        private EndpointCell() {
            setPrefWidth(0);
            methodLabel.getStyleClass().add("method-tag");
            methodLabel.setMinWidth(Region.USE_PREF_SIZE);
            pathLabel.getStyleClass().add("mock-rule-name");
            pathLabel.setMinWidth(0);
            pathLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(pathLabel, Priority.ALWAYS);
            driftLabel.getStyleClass().add("mock-drift-pill");
            driftLabel.setMinWidth(Region.USE_PREF_SIZE);
            driftLabel.setVisible(false);
            driftLabel.setManaged(false);
            shadowLabel.getStyleClass().add("mock-shadow-pill");
            shadowLabel.setMinWidth(Region.USE_PREF_SIZE);
            shadowLabel.setVisible(false);
            shadowLabel.setManaged(false);
            statusLabel.getStyleClass().add("mock-status-pill");
            statusLabel.setMinWidth(Region.USE_PREF_SIZE);
            HBox top = new HBox(6, methodLabel, pathLabel, driftLabel, shadowLabel, statusLabel);
            top.setAlignment(Pos.CENTER_LEFT);
            top.setMinWidth(0);
            metaLabel.getStyleClass().add("mock-rule-meta");
            metaLabel.setMinWidth(0);
            metaLabel.setMaxWidth(Double.MAX_VALUE);
            card = new VBox(2, top, metaLabel);
            card.setMinWidth(0);
            card.getStyleClass().add("mock-rule-cell");
        }

        @Override
        protected void updateItem(EndpointGroup item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(null);
            applyMethodTag(methodLabel, item.key().method());
            pathLabel.setText(item.key().path());

            List<Entry> cases = item.cases();
            boolean anyOutOfDate = cases.stream().anyMatch(entry -> entry.drift == MockRule.Drift.OUT_OF_DATE);
            boolean anyRemoved = cases.stream().anyMatch(entry -> entry.drift == MockRule.Drift.ENDPOINT_REMOVED);
            driftLabel.getStyleClass().remove("mock-drift-removed-pill");
            if (anyOutOfDate) {
                driftLabel.setText("OUT OF DATE");
                driftLabel.setVisible(true);
                driftLabel.setManaged(true);
            } else if (anyRemoved) {
                driftLabel.setText("REMOVED");
                driftLabel.getStyleClass().add("mock-drift-removed-pill");
                driftLabel.setVisible(true);
                driftLabel.setManaged(true);
            } else {
                driftLabel.setVisible(false);
                driftLabel.setManaged(false);
            }

            boolean anyShadowed = cases.stream().anyMatch(entry -> shadowedRules.containsKey(entry.id));
            shadowLabel.setVisible(anyShadowed);
            shadowLabel.setManaged(anyShadowed);

            boolean anyEnabled = cases.stream().anyMatch(entry -> entry.enabled);
            if (cases.size() == 1) {
                Entry only = cases.get(0);
                statusLabel.setText(only.enabled ? responseSummary(only.responses) : "OFF");
                String title = only.name.isBlank() ? "(unnamed rule)" : only.name;
                String sourceText = only.source == MockRule.Source.MANIFEST
                        ? (only.edited ? "generated (edited)" : "generated")
                        : only.source.name().toLowerCase(Locale.ROOT);
                metaLabel.setText(title + "  •  #" + only.priority + "  •  " + sourceText);
            } else {
                statusLabel.setText(anyEnabled ? cases.size() + " cases" : "OFF");
                long enabledCount = cases.stream().filter(entry -> entry.enabled).count();
                String codes = cases.stream()
                        .filter(entry -> entry.enabled)
                        .map(entry -> responseSummary(entry.responses))
                        .distinct()
                        .limit(4)
                        .collect(Collectors.joining(", "));
                if (codes.isEmpty()) {
                    codes = "All disabled";
                } else if (enabledCount < cases.size()) {
                    codes = codes + "  •  " + enabledCount + "/" + cases.size() + " active";
                }
                metaLabel.setText(codes);
            }

            card.getStyleClass().remove("mock-rule-disabled");
            if (!anyEnabled) {
                card.getStyleClass().add("mock-rule-disabled");
            }
            setGraphic(card);
        }
    }

    private static final class Entry {

        private final String id;
        private MockRule.Source source;
        private String endpointId;
        private String generatedHash;
        private final String originalName;
        private boolean edited;
        private MockRule.Drift drift;
        private MockRule.ManifestSnapshot latestManifest;
        private String name;
        private boolean enabled;
        private int priority;
        private HttpMethod method;
        private String path;
        private List<KeyValue> query;
        private List<KeyValue> headers;
        private List<String> absentHeaders;
        private List<Assertion> bodyConditions;
        private List<MockResponse> responses;

        private Entry(String id, String name, boolean enabled, int priority, MockRule.Source source,
                      String endpointId, String generatedHash, boolean edited,
                      MockRule.Drift drift, MockRule.ManifestSnapshot latestManifest,
                      HttpMethod method, String path,
                      List<KeyValue> query, List<KeyValue> headers, List<String> absentHeaders,
                      List<Assertion> bodyConditions,
                      List<MockResponse> responses) {
            this.id = id;
            this.originalName = name;
            this.name = name;
            this.enabled = enabled;
            this.priority = priority;
            this.source = source;
            this.endpointId = endpointId;
            this.generatedHash = generatedHash;
            this.edited = edited;
            this.drift = drift == null ? MockRule.Drift.NONE : drift;
            this.latestManifest = latestManifest;
            this.method = method;
            this.path = path;
            this.query = new ArrayList<>(query);
            this.headers = new ArrayList<>(headers);
            this.absentHeaders = new ArrayList<>(absentHeaders);
            this.bodyConditions = new ArrayList<>(bodyConditions);
            this.responses = new ArrayList<>(responses);
        }

        private static Entry from(MockRule rule) {
            MockMatch match = rule.match();
            return new Entry(rule.id(), rule.name(), rule.enabled(), rule.priority(), rule.source(),
                    rule.endpointId(), rule.generatedHash(), rule.edited(), rule.drift(), rule.latestManifest(),
                    match.method(), match.path(),
                    match.query(), match.headers(), match.absentHeaders(), match.body(), rule.responses());
        }

        private MockRule toRule() {
            String rawName = Objects.requireNonNullElse(name, "");
            String savedName = rawName.equals(originalName) ? rawName : rawName.trim();
            MockMatch match = new MockMatch(method, path, query, headers, bodyConditions, absentHeaders);
            return new MockRule(id, savedName, enabled, priority, source, endpointId, match,
                    responses, generatedHash, edited, drift, latestManifest);
        }
    }
}
