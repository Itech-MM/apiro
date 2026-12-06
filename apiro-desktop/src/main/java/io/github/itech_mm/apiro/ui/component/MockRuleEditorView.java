package io.github.itech_mm.apiro.ui.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.VariableCompletionProvider;
import io.github.itech_mm.apiro.ui.editor.VariableDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import io.github.itech_mm.apiro.ui.editor.VariableStyler;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

@FxComponent("/views/components/mock-editor.fxml")
public class MockRuleEditorView {

    private static final VariableCompletionProvider COMPLETION = new VariableCompletionProvider();
    private static final VariableDiagnosticsProvider DIAGNOSTICS = new VariableDiagnosticsProvider();

    @FXML
    @Root
    private HBox root;

    @FXML
    private ListView<Entry> list;

    @FXML
    private Button duplicateButton;

    @FXML
    private Button upButton;

    @FXML
    private Button downButton;

    @FXML
    private Button deleteButton;

    @FXML
    private ScrollPane scroll;

    @FXML
    private VBox editor;

    @FXML
    private CheckBox enabledCheck;

    @FXML
    private Label sourceBadge;

    @FXML
    private TextField priorityField;

    @FXML
    private Label shadowWarningLabel;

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
    private final ObservableList<Entry> visibleEntries = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper selectedId = new ReadOnlyStringWrapper("");
    private final List<BodyConditionRow> bodyConditionRows = new ArrayList<>();

    private KeyValueTableView matchQueryTable;
    private KeyValueTableView matchHeadersTable;
    private KeyValueTableView responseHeadersTable;

    private Entry current;
    private int responseIndex;
    private String filterText = "";
    private boolean loading;
    private Map<String, MockRule> shadowedRules = Map.of();
    private Runnable onChange = () -> {
    };

    @OnInit
    private void init() {
        root.getStylesheets().add(getClass().getResource("/static/css/settings.css").toExternalForm());

        matchQueryTable = tables.create();
        matchHeadersTable = tables.create();
        responseHeadersTable = tables.create();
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
        bodyEditor.setDiagnosticsProvider(DIAGNOSTICS);
        VariableStyler.install(bodyEditor);

        list.setItems(visibleEntries);
        list.setCellFactory(view -> new RuleCell());
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, next) -> select(next));

        duplicateButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        deleteButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());

        wireListeners();
        editor.setDisable(true);
        updateOrderButtons();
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
                list.refresh();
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
                refreshShadows();
                onChange.run();
            }
        });
        methodCombo.valueProperty().addListener((obs, old, choice) -> {
            if (!loading && current != null && choice != null) {
                current.method = choice.method();
                markEdited();
                refreshShadows();
                onChange.run();
            }
        });
        pathField.textProperty().addListener((obs, old, text) -> {
            if (!loading && current != null) {
                current.path = text == null ? "" : text;
                markEdited();
                refreshShadows();
                onChange.run();
            }
        });

        ListChangeListener<KeyValueRow> matchTableListener = change -> {
            if (!loading && current != null) {
                markEdited();
                refreshShadows();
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

        statusField.textProperty().addListener((obs, old, text) -> onResponseEdited());
        delayField.textProperty().addListener((obs, old, text) -> onResponseEdited());
        failureCombo.valueProperty().addListener((obs, old, choice) -> {
            syncResponseMode();
            onResponseEdited();
        });
        bodyLanguageCombo.valueProperty().addListener((obs, old, lang) -> {
            if (lang != null) {
                bodyEditor.setLanguage(lang);
                beautifyButton.setDisable(!"json".equals(lang));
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
        filterText = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        applyFilter(selectedId.get());
    }

    public void selectRule(String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        for (Entry entry : visibleEntries) {
            if (entry.id.equals(id)) {
                list.getSelectionModel().select(entry);
                list.scrollTo(entry);
                return;
            }
        }
    }

    public void setRules(List<MockRule> rules) {
        String keepId = selectedId.get();
        current = null;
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
        onChange.run();
    }

    @FXML
    private void onDelete() {
        Entry target = current;
        if (target == null) {
            return;
        }
        int visibleIdx = visibleEntries.indexOf(target);
        current = null;
        allEntries.remove(target);
        String nextId = "";
        if (!visibleEntries.isEmpty() && visibleEntries.size() > 1) {
            int fallback = visibleIdx >= visibleEntries.size() - 1 ? visibleIdx - 1 : visibleIdx + 1;
            if (fallback >= 0 && fallback < visibleEntries.size()) {
                nextId = visibleEntries.get(fallback).id;
            }
        }
        applyFilter(nextId);
        onChange.run();
    }

    @FXML
    private void onMoveUp() {
        moveSelected(-1);
    }

    @FXML
    private void onMoveDown() {
        moveSelected(1);
    }

    private void moveSelected(int delta) {
        if (current == null || !filterText.isEmpty()) {
            return;
        }
        int idx = allEntries.indexOf(current);
        int nextIdx = idx + delta;
        if (idx < 0 || nextIdx < 0 || nextIdx >= allEntries.size()) {
            return;
        }
        store();
        Entry moving = allEntries.get(idx);
        Entry other = allEntries.get(nextIdx);
        allEntries.set(idx, other);
        allEntries.set(nextIdx, moving);
        if (delta < 0 && moving.priority >= other.priority) {
            int p = other.priority;
            other.priority = moving.priority == p ? p + 1 : moving.priority;
            moving.priority = p;
        } else if (delta > 0 && moving.priority <= other.priority) {
            int p = other.priority;
            other.priority = moving.priority == p ? p - 1 : moving.priority;
            moving.priority = p;
        }
        loading = true;
        try {
            priorityField.setText(Integer.toString(moving.priority));
        } finally {
            loading = false;
        }
        applyFilter(moving.id);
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
        refreshShadows();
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
        list.refresh();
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
        list.refresh();
        onChange.run();
    }

    @FXML
    private void onBeautify() {
        CodeFormatter formatter = BuiltInFormatters.forLanguage(bodyEditor.getLanguageDefinition());
        if (formatter == null) {
            return;
        }
        bodyEditor.applyEdits(formatter.format(bodyEditor.getText(),
                new FormatOptions(bodyEditor.getTabSize(), bodyEditor.isInsertSpaces())));
    }

    private void applyFilter(String preferId) {
        visibleEntries.setAll(allEntries.stream().filter(this::matchesFilter).toList());
        Entry match = null;
        if (preferId != null && !preferId.isBlank()) {
            match = visibleEntries.stream().filter(entry -> entry.id.equals(preferId)).findFirst().orElse(null);
        }
        if (match == null && !visibleEntries.isEmpty()) {
            match = visibleEntries.get(0);
        }
        if (match == null) {
            list.getSelectionModel().clearSelection();
            select(null);
        } else {
            list.getSelectionModel().select(match);
            if (current != match) {
                select(match);
            }
        }
        refreshShadows();
        updateOrderButtons();
    }

    private boolean matchesFilter(Entry entry) {
        if (filterText.isEmpty()) {
            return true;
        }
        String method = entry.method == null ? "any" : entry.method.name().toLowerCase(Locale.ROOT);
        return entry.name.toLowerCase(Locale.ROOT).contains(filterText)
                || entry.path.toLowerCase(Locale.ROOT).contains(filterText)
                || method.contains(filterText)
                || entry.source.name().toLowerCase(Locale.ROOT).contains(filterText);
    }

    private void select(Entry next) {
        store();
        current = next;
        responseIndex = 0;
        loading = true;
        try {
            editor.setDisable(next == null);
            if (next == null) {
                enabledCheck.setSelected(false);
                sourceBadge.setText("");
                sourceBadge.setVisible(false);
                sourceBadge.setManaged(false);
                priorityField.setText("");
                nameField.setText("");
                methodCombo.setValue(methodChoice(null));
                pathField.setText("");
                matchQueryTable.setItems(List.of());
                matchHeadersTable.setItems(List.of());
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
                setBodyConditions(next.bodyConditions);
                loadCurrentResponse();
                scroll.setVvalue(0);
            }
        } finally {
            loading = false;
        }
        selectedId.set(next == null ? "" : next.id);
        refreshShadows();
        updateOrderButtons();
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
                beautifyButton.setDisable(!"json".equals(lang));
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
        beautifyButton.setDisable(!hasResponse || failed || !"json".equals(bodyLanguageCombo.getValue()));
        bodyEditor.setDisable(!hasResponse || failed);
    }

    private void onResponseEdited() {
        if (loading || current == null || current.responses.isEmpty()) {
            return;
        }
        storeResponse();
        markEdited();
        list.refresh();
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

    private void markEdited() {
        if (current != null && current.source == MockRule.Source.MANIFEST && !current.edited) {
            current.edited = true;
            updateSourceBadge(current);
        }
    }

    private void updateSourceBadge(Entry entry) {
        if (entry == null) {
            sourceBadge.setVisible(false);
            sourceBadge.setManaged(false);
            return;
        }
        String text = switch (entry.source) {
            case MANUAL -> "Manual";
            case CAPTURED -> "Captured";
            case MANIFEST -> entry.edited ? "Manifest (edited)" : "Manifest";
        };
        sourceBadge.setText(text);
        sourceBadge.setVisible(true);
        sourceBadge.setManaged(true);
    }

    private void updateOrderButtons() {
        int idx = current == null ? -1 : allEntries.indexOf(current);
        boolean unfiltered = filterText.isEmpty();
        upButton.setDisable(!unfiltered || idx <= 0);
        downButton.setDisable(!unfiltered || idx < 0 || idx >= allEntries.size() - 1);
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
            storeBodyConditions();
        }
        shadowedRules = MockRules.shadowedBy(allEntries.stream().map(Entry::toRule).toList());
        updateShadowWarning();
        list.refresh();
    }

    private void updateShadowWarning() {
        if (current == null) {
            shadowWarningLabel.setText("");
            shadowWarningLabel.setVisible(false);
            shadowWarningLabel.setManaged(false);
            return;
        }
        MockRule blocker = shadowedRules.get(current.id);
        if (blocker == null) {
            shadowWarningLabel.setText("");
            shadowWarningLabel.setVisible(false);
            shadowWarningLabel.setManaged(false);
            return;
        }
        String blockerName = blocker.name().isBlank() ? blocker.match().path() : blocker.name();
        shadowWarningLabel.setText("Shadowed by \"" + blockerName
                + "\": add Query/Header/Body conditions or set a lower priority number so this rule can match.");
        shadowWarningLabel.setVisible(true);
        shadowWarningLabel.setManaged(true);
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

    private static String detectLanguage(MockResponse response) {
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
        final Button remove = new Button("×");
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
            source.setPrefWidth(135);
            source.setMinWidth(Region.USE_PREF_SIZE);
            operator.setPrefWidth(155);
            operator.setMinWidth(Region.USE_PREF_SIZE);
            remove.getStyleClass().addAll("icon-button", "icon-button-sm");
            expression.setPromptText("$.field or header");
            HBox.setHgrow(expression, Priority.ALWAYS);
            HBox.setHgrow(expected, Priority.ALWAYS);
            HBox first = new HBox(4, source, expression, remove);
            Region gap = new Region();
            gap.setMinWidth(26);
            gap.setPrefWidth(26);
            gap.setMaxWidth(26);
            HBox second = new HBox(4, operator, expected, gap);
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
                refreshShadows();
                onChange.run();
            }
        }

        private void syncEnabled() {
            Assertion.Source currentSource = source.getValue();
            expression.setDisable(currentSource != Assertion.Source.JSON_PATH && currentSource != Assertion.Source.HEADER);
            Assertion.Operator op = operator.getValue();
            expected.setDisable(op == Assertion.Operator.EXISTS || op == Assertion.Operator.NOT_EXISTS);
        }

        Assertion value() {
            return new Assertion(source.getValue(), expression.getText(), operator.getValue(), expected.getText());
        }
    }

    private final class RuleCell extends ListCell<Entry> {

        private final Label methodLabel = new Label();
        private final Label nameLabel = new Label();
        private final Label shadowLabel = new Label("SHADOWED");
        private final Label statusLabel = new Label();
        private final Label metaLabel = new Label();
        private final VBox card;

        private RuleCell() {
            methodLabel.getStyleClass().add("method-tag");
            methodLabel.setMinWidth(Region.USE_PREF_SIZE);
            nameLabel.getStyleClass().add("mock-rule-name");
            nameLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(nameLabel, Priority.ALWAYS);
            shadowLabel.getStyleClass().add("mock-shadow-pill");
            shadowLabel.setMinWidth(Region.USE_PREF_SIZE);
            shadowLabel.setVisible(false);
            shadowLabel.setManaged(false);
            statusLabel.getStyleClass().add("mock-status-pill");
            statusLabel.setMinWidth(Region.USE_PREF_SIZE);
            HBox top = new HBox(6, methodLabel, nameLabel, shadowLabel, statusLabel);
            top.setAlignment(Pos.CENTER_LEFT);
            metaLabel.getStyleClass().add("mock-rule-meta");
            metaLabel.setMaxWidth(Double.MAX_VALUE);
            card = new VBox(2, top, metaLabel);
            card.getStyleClass().add("mock-rule-cell");
        }

        @Override
        protected void updateItem(Entry item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(null);
            methodLabel.getStyleClass().removeIf(cls -> cls.startsWith("method-") && !cls.equals("method-tag"));
            methodLabel.getStyleClass().remove("mock-method-any");
            if (item.method == null) {
                methodLabel.setText("ANY");
                methodLabel.getStyleClass().add("mock-method-any");
            } else {
                methodLabel.setText(item.method.shortLabel());
                methodLabel.getStyleClass().add("method-" + item.method.name().toLowerCase(Locale.ROOT));
            }
            String title = item.name.isBlank() ? (item.path.isBlank() ? "(unnamed rule)" : item.path) : item.name;
            nameLabel.setText(title);
            boolean shadowed = shadowedRules.containsKey(item.id);
            shadowLabel.setVisible(shadowed);
            shadowLabel.setManaged(shadowed);
            statusLabel.setText(item.enabled ? responseSummary(item.responses) : "OFF");
            String pathText = item.path.isBlank() ? "/" : item.path;
            metaLabel.setText(pathText + "  •  #" + item.priority + "  •  " + item.source.name().toLowerCase(Locale.ROOT));
            card.getStyleClass().remove("mock-rule-disabled");
            if (!item.enabled) {
                card.getStyleClass().add("mock-rule-disabled");
            }
            setGraphic(card);
        }

        private static String responseSummary(List<MockResponse> responses) {
            if (responses.isEmpty()) {
                return "—";
            }
            MockResponse first = responses.get(0);
            String base = first.failure() != null ? first.failure().name() : Integer.toString(first.status());
            return responses.size() > 1 ? base + " +" + (responses.size() - 1) : base;
        }
    }

    private static final class Entry {

        private final String id;
        private final MockRule.Source source;
        private final String endpointId;
        private final String generatedHash;
        private final String originalName;
        private boolean edited;
        private String name;
        private boolean enabled;
        private int priority;
        private HttpMethod method;
        private String path;
        private List<KeyValue> query;
        private List<KeyValue> headers;
        private List<Assertion> bodyConditions;
        private List<MockResponse> responses;

        private Entry(String id, String name, boolean enabled, int priority, MockRule.Source source,
                      String endpointId, String generatedHash, boolean edited, HttpMethod method, String path,
                      List<KeyValue> query, List<KeyValue> headers, List<Assertion> bodyConditions,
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
            this.method = method;
            this.path = path;
            this.query = new ArrayList<>(query);
            this.headers = new ArrayList<>(headers);
            this.bodyConditions = new ArrayList<>(bodyConditions);
            this.responses = new ArrayList<>(responses);
        }

        private static Entry from(MockRule rule) {
            MockMatch match = rule.match();
            return new Entry(rule.id(), rule.name(), rule.enabled(), rule.priority(), rule.source(),
                    rule.endpointId(), rule.generatedHash(), rule.edited(), match.method(), match.path(),
                    match.query(), match.headers(), match.body(), rule.responses());
        }

        private MockRule toRule() {
            String rawName = Objects.requireNonNullElse(name, "");
            String savedName = rawName.equals(originalName) ? rawName : rawName.trim();
            MockMatch match = new MockMatch(method, path, query, headers, bodyConditions);
            return new MockRule(id, savedName, enabled, priority, source, endpointId, match,
                    responses, generatedHash, edited);
        }
    }
}
