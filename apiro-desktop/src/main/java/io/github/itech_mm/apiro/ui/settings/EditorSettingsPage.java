package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.diagnostics.Diagnostic;
import io.github.itech_framework.code_editor.diagnostics.DiagnosticSeverity;
import io.github.itech_framework.code_editor.language.LanguageRegistry;
import io.github.itech_framework.code_editor.theme.ThemeTokens;
import io.github.itech_mm.apiro.service.editor.EditorConfig;
import io.github.itech_mm.apiro.service.editor.EditorConfig.ColorToken;
import io.github.itech_mm.apiro.service.editor.EditorConfig.LanguageConfig;
import io.github.itech_mm.apiro.service.editor.EditorConfigStore;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.EditorConfigManager;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

public final class EditorSettingsPage {

    private final TextField fontFamilyField = new TextField();
    private final Spinner<Integer> fontSizeSpinner = new Spinner<>(9, 32, 13);
    private final Spinner<Integer> tabSizeSpinner = new Spinner<>(1, 16, 2);
    private final CheckBox insertSpacesCheck = new CheckBox("Insert spaces instead of tabs");
    private final CheckBox lineNumbersCheck = new CheckBox("Show line numbers");
    private final CheckBox highlightLineCheck = new CheckBox("Highlight current line");

    private final Map<String, TextField> colorFields = new LinkedHashMap<>();
    private final Map<String, ColorPicker> colorPickers = new LinkedHashMap<>();
    private final Map<String, Button> colorResetButtons = new LinkedHashMap<>();
    private final Map<String, LanguageConfig> languageDrafts = new LinkedHashMap<>();

    private final ComboBox<String> languageCombo = new ComboBox<>();
    private final ComboBox<String> formatterCombo = new ComboBox<>();
    private final TextField langTabSizeField = new TextField();
    private final ComboBox<String> langSpacesCombo = new ComboBox<>();
    private final TextField langKeywordsField = new TextField();
    private final Label customLangStatus = new Label();
    private final Label overrideSummary = new Label();

    private final CodeEditor jsonEditor = new CodeEditor();
    private final Label jsonStatus = new Label();
    private final ToggleGroup tabGroup = new ToggleGroup();
    private final ToggleButton formTabBtn = new ToggleButton("Form");
    private final ToggleButton jsonTabBtn = new ToggleButton("JSON (settings)");
    private final StackPane tabContent = new StackPane();
    private final Node formPane;
    private final Node jsonPane;

    private String selectedLanguage;
    private boolean loading;
    private boolean jsonActive;
    private int highlightSeq;

    public EditorSettingsPage() {
        EditorConfig initial = EditorConfigManager.get().active();
        languageDrafts.putAll(initial.languages());

        formPane = buildFormPane();
        jsonPane = buildJsonPane();

        tabContent.getChildren().setAll(formPane);
        VBox.setVgrow(tabContent, Priority.ALWAYS);

        loadIntoForm(initial);
        jsonEditor.setText(initial.toJson());
        validateJsonText();

        formTabBtn.getStyleClass().add("plugin-tab");
        formTabBtn.setToggleGroup(tabGroup);
        formTabBtn.setSelected(true);
        formTabBtn.setOnAction(e -> {
            if (!formTabBtn.isSelected()) {
                formTabBtn.setSelected(true);
                return;
            }
            switchToForm();
        });

        jsonTabBtn.getStyleClass().add("plugin-tab");
        jsonTabBtn.setToggleGroup(tabGroup);
        jsonTabBtn.setOnAction(e -> {
            if (!jsonTabBtn.isSelected()) {
                jsonTabBtn.setSelected(true);
                return;
            }
            switchToJson();
        });
    }

    public SettingsPage page() {
        Label subtitle = new Label("Customize typography, indentation, language formatters, custom keywords, and color overrides.");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(Double.MAX_VALUE);
        subtitle.setMinHeight(Region.USE_PREF_SIZE);
        subtitle.getStyleClass().add("settings-page-hint");

        Label pathBadge = new Label(EditorConfigStore.configFile().getFileName().toString());
        pathBadge.getStyleClass().add("editor-settings-path");
        pathBadge.setTooltip(new Tooltip(EditorConfigStore.configFile().toString()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox tabBar = new HBox(2, formTabBtn, jsonTabBtn, spacer, pathBadge);
        tabBar.setAlignment(Pos.CENTER_LEFT);
        tabBar.getStyleClass().addAll("plugin-tabs", "editor-settings-tabs");

        VBox root = new VBox(12, subtitle, tabBar, tabContent);
        root.setFillWidth(true);
        root.getStyleClass().addAll("settings-page", "editor-settings-page");
        return new SettingsPage("Editor", root, this::commit, this::problem);
    }

    public String problem() {
        if (jsonActive) {
            return validateJsonText();
        }
        String tabProblem = languageTabSizeProblem();
        if (!tabProblem.isEmpty()) {
            return tabProblem;
        }
        commitCurrentLanguageDraft();
        return EditorConfig.validate(buildConfigFromForm(), ThemeTokens.names());
    }

    public void commit() {
        EditorConfig next;
        if (jsonActive) {
            next = EditorConfig.fromJson(jsonEditor.getText());
        } else {
            commitCurrentLanguageDraft();
            next = buildConfigFromForm();
        }
        try {
            EditorConfigManager.get().applyAndSave(next);
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("Cannot save editor settings: " + error.getMessage(), error);
        }
    }

    private void switchToForm() {
        if (!jsonActive) {
            return;
        }
        try {
            EditorConfig parsed = EditorConfig.fromJson(jsonEditor.getText());
            String problem = EditorConfig.validate(parsed, ThemeTokens.names());
            if (!problem.isEmpty()) {
                setJsonStatus(problem, false);
                jsonTabBtn.setSelected(true);
                return;
            }
            loadIntoForm(parsed);
        } catch (RuntimeException error) {
            String msg = error.getMessage() == null ? "Invalid JSON" : error.getMessage();
            setJsonStatus(msg, false);
            jsonTabBtn.setSelected(true);
            return;
        }
        jsonActive = false;
        tabContent.getChildren().setAll(formPane);
    }

    private void switchToJson() {
        if (jsonActive) {
            return;
        }
        commitCurrentLanguageDraft();
        jsonActive = true;
        tabContent.getChildren().setAll(jsonPane);
        jsonEditor.setText(buildConfigFromForm().toJson());
        validateJsonText();
        scheduleJsonHighlight();
    }

    private void scheduleJsonHighlight() {
        int seq = ++highlightSeq;
        Platform.runLater(() -> {
            if (!jsonActive || seq != highlightSeq) {
                return;
            }
            EditorStyle.reapply(jsonEditor, true);
            EditorStyle.refreshLanguage(jsonEditor);
            jsonEditor.requestLayout();
        });
    }

    private Node buildFormPane() {
        VBox box = new VBox(12);
        box.setFillWidth(true);
        box.setPadding(new Insets(2, 6, 8, 0));

        box.getChildren().addAll(
                buildDefaultsCard(),
                buildLanguagesCard(),
                buildColorsCard("Syntax colors",
                        "Override syntax token colors on top of the active theme. Blank fields inherit the theme default.",
                        syntaxTokens()),
                buildColorsCard("Editor UI colors",
                        "Override surface, caret, selection, current line, and line-number colors.",
                        uiTokens()),
                buildFooterRow());

        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        return scroll;
    }

    private Node buildDefaultsCard() {
        fontFamilyField.setPromptText("Theme default");
        fontFamilyField.getStyleClass().add("editor-settings-field");
        fontFamilyField.setPrefWidth(210);
        fontFamilyField.setMaxWidth(Double.MAX_VALUE);

        fontSizeSpinner.setEditable(true);
        fontSizeSpinner.getStyleClass().add("editor-settings-spinner");
        fontSizeSpinner.setPrefWidth(110);

        tabSizeSpinner.setEditable(true);
        tabSizeSpinner.getStyleClass().add("editor-settings-spinner");
        tabSizeSpinner.setPrefWidth(110);

        GridPane fields = new GridPane();
        fields.setHgap(12);
        fields.setVgap(8);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(88);
        ColumnConstraints valueCol = new ColumnConstraints();
        valueCol.setHgrow(Priority.ALWAYS);
        fields.getColumnConstraints().addAll(labelCol, valueCol);
        addLabeledControl(fields, 0, "Font family", fontFamilyField);
        addLabeledControl(fields, 1, "Font size (px)", fontSizeSpinner);
        addLabeledControl(fields, 2, "Default tab size", tabSizeSpinner);
        GridPane.setHgrow(fontFamilyField, Priority.ALWAYS);

        VBox toggles = new VBox(10, insertSpacesCheck, lineNumbersCheck, highlightLineCheck);
        toggles.setAlignment(Pos.CENTER_LEFT);
        toggles.setMinWidth(220);

        HBox body = new HBox(28, fields, toggles);
        body.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(fields, Priority.ALWAYS);

        return card("Editor defaults", null, body);
    }

    private Node buildLanguagesCard() {
        List<String> langIds = new ArrayList<>(LanguageRegistry.getDefault().ids());
        languageCombo.setItems(FXCollections.observableArrayList(langIds));
        languageCombo.setMaxWidth(Double.MAX_VALUE);
        formatterCombo.setItems(FXCollections.observableArrayList(EditorConfig.FORMATTER_CHOICES));
        formatterCombo.setMaxWidth(Double.MAX_VALUE);

        langTabSizeField.setPromptText("Inherit default");
        langTabSizeField.getStyleClass().add("editor-settings-field");
        langSpacesCombo.setItems(FXCollections.observableArrayList("Inherit default", "Spaces", "Tabs"));
        langSpacesCombo.setMaxWidth(Double.MAX_VALUE);

        langKeywordsField.setPromptText("Comma or space separated, e.g. SELECT, FROM, customToken");
        langKeywordsField.getStyleClass().add("editor-settings-field");

        languageCombo.valueProperty().addListener((obs, prev, next) -> {
            if (loading) {
                return;
            }
            commitLanguageDraft(prev);
            selectedLanguage = next;
            loadLanguageDraft(next);
        });

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        ColumnConstraints l1 = new ColumnConstraints();
        l1.setMinWidth(88);
        ColumnConstraints v1 = new ColumnConstraints();
        v1.setPercentWidth(34);
        ColumnConstraints l2 = new ColumnConstraints();
        l2.setMinWidth(104);
        ColumnConstraints v2 = new ColumnConstraints();
        v2.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(l1, v1, l2, v2);

        grid.add(fieldLabel("Language"), 0, 0);
        grid.add(languageCombo, 1, 0);
        grid.add(fieldLabel("Formatter"), 2, 0);
        grid.add(formatterCombo, 3, 0);

        grid.add(fieldLabel("Tab size"), 0, 1);
        grid.add(langTabSizeField, 1, 1);
        grid.add(fieldLabel("Indentation"), 2, 1);
        grid.add(langSpacesCombo, 3, 1);

        grid.add(fieldLabel("Extra keywords"), 0, 2);
        grid.add(langKeywordsField, 1, 2, 3, 1);
        GridPane.setHgrow(langKeywordsField, Priority.ALWAYS);

        Button openFolderBtn = new Button("Open folder");
        openFolderBtn.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
        openFolderBtn.setOnAction(e -> openLanguagesFolder());

        Button reloadLangsBtn = new Button("Reload custom");
        reloadLangsBtn.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
        reloadLangsBtn.setOnAction(e -> reloadCustomLanguages());

        HBox actions = new HBox(6, openFolderBtn, reloadLangsBtn);
        actions.setAlignment(Pos.CENTER_RIGHT);

        customLangStatus.setWrapText(true);
        customLangStatus.setMinHeight(Region.USE_PREF_SIZE);
        customLangStatus.getStyleClass().add("editor-settings-card-hint");
        customLangStatus.setManaged(false);
        customLangStatus.setVisible(false);

        VBox content = new VBox(8, grid, customLangStatus);
        return card("Languages, formatters & keywords",
                "Add extra keywords or custom JSON language templates in ~/.apiro/languages/.",
                actions, content);
    }

    private Node buildColorsCard(String title, String description, List<ColorToken> tokens) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(5);
        ColumnConstraints colA = new ColumnConstraints();
        colA.setPercentWidth(50);
        colA.setHgrow(Priority.ALWAYS);
        ColumnConstraints colB = new ColumnConstraints();
        colB.setPercentWidth(50);
        colB.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(colA, colB);

        for (int i = 0; i < tokens.size(); i++) {
            ColorToken token = tokens.get(i);
            Node row = buildColorRow(token);
            grid.add(row, i % 2, i / 2);
            GridPane.setHgrow(row, Priority.ALWAYS);
        }

        return card(title, description, grid);
    }

    private Node buildColorRow(ColorToken token) {
        String displayLabel = token.label().startsWith("Editor ")
                ? token.label().substring("Editor ".length())
                : token.label();
        Label label = new Label(displayLabel);
        label.getStyleClass().add("settings-field-label");
        label.setMinWidth(98);
        label.setPrefWidth(98);

        ColorPicker picker = new ColorPicker(resolveThemeColor(token.key()));
        picker.getStyleClass().add("editor-color-picker");
        picker.setTooltip(new Tooltip("Pick override for " + token.key()));

        TextField hex = new TextField();
        hex.getStyleClass().addAll("editor-settings-field", "editor-settings-mono");
        String defaultHex = resolveThemeHex(token.key());
        hex.setPromptText(defaultHex.isEmpty() ? "Theme default" : defaultHex);
        hex.setMinWidth(82);
        HBox.setHgrow(hex, Priority.ALWAYS);

        Button clear = new Button("Reset");
        clear.getStyleClass().add("editor-color-reset");
        clear.setTooltip(new Tooltip("Reset to theme default"));
        clear.setMinWidth(Region.USE_PREF_SIZE);
        clear.setDisable(true);

        picker.setOnAction(e -> {
            if (!loading) {
                hex.setText(toHex(picker.getValue()));
            }
        });
        hex.textProperty().addListener((obs, oldVal, newVal) -> {
            if (loading) {
                return;
            }
            String trimmed = newVal == null ? "" : newVal.trim();
            boolean hasOverride = !trimmed.isEmpty();
            clear.setDisable(!hasOverride);
            if (!hasOverride) {
                picker.setValue(resolveThemeColor(token.key()));
            } else {
                try {
                    picker.setValue(Color.web(trimmed));
                } catch (IllegalArgumentException ignored) {
                }
            }
            updateOverrideSummary();
        });
        clear.setOnAction(e -> {
            hex.clear();
            picker.setValue(resolveThemeColor(token.key()));
            clear.setDisable(true);
            updateOverrideSummary();
        });

        HBox row = new HBox(5, label, picker, hex, clear);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("editor-settings-color-row");

        colorFields.put(token.key(), hex);
        colorPickers.put(token.key(), picker);
        colorResetButtons.put(token.key(), clear);
        return row;
    }

    private Node buildFooterRow() {
        overrideSummary.getStyleClass().add("editor-settings-card-hint");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button resetAll = new Button("Reset all to defaults");
        resetAll.getStyleClass().add("settings-browse-button");
        resetAll.setOnAction(e -> loadIntoForm(EditorConfig.defaults()));
        HBox footer = new HBox(10, overrideSummary, spacer, resetAll);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("editor-settings-footer");
        return footer;
    }

    private Node buildJsonPane() {
        EditorStyle.applyInset(jsonEditor);
        jsonEditor.getStyleClass().add("override-editor");
        jsonEditor.setLanguage("json");
        jsonEditor.setDiagnosticsProvider(text -> {
            if (text == null || text.isEmpty()) {
                return List.of();
            }
            List<BodyValidator.Issue> issues = BodyValidator.validate("json", text);
            if (issues.isEmpty()) {
                return List.of();
            }
            List<Diagnostic> result = new ArrayList<>(issues.size());
            for (BodyValidator.Issue issue : issues) {
                result.add(new Diagnostic(issue.start(), issue.end(), DiagnosticSeverity.ERROR, issue.message()));
            }
            return result;
        });
        jsonEditor.setMinHeight(240);
        VBox.setVgrow(jsonEditor, Priority.ALWAYS);

        jsonEditor.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            if (newSkin != null && jsonActive) {
                scheduleJsonHighlight();
            }
        });
        jsonEditor.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null && jsonActive) {
                scheduleJsonHighlight();
            }
        });

        Button formatBtn = new Button("Format JSON");
        formatBtn.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
        formatBtn.setOnAction(e -> EditorConfigManager.get().format(jsonEditor, "json"));

        Button reloadBtn = new Button("Reload from form");
        reloadBtn.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
        reloadBtn.setOnAction(e -> {
            commitCurrentLanguageDraft();
            jsonEditor.setText(buildConfigFromForm().toJson());
            validateJsonText();
            scheduleJsonHighlight();
        });

        Button copyBtn = new Button("Copy JSON");
        copyBtn.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
        copyBtn.setOnAction(e -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(jsonEditor.getText());
            Clipboard.getSystemClipboard().setContent(content);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        jsonStatus.setWrapText(true);
        jsonStatus.setMinHeight(Region.USE_PREF_SIZE);

        jsonEditor.textProperty().addListener((obs, oldVal, newVal) -> validateJsonText());

        HBox toolbar = new HBox(8, formatBtn, reloadBtn, copyBtn, spacer, jsonStatus);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.getStyleClass().add("editor-json-toolbar");

        VBox pane = new VBox(8, toolbar, jsonEditor);
        pane.setFillWidth(true);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return pane;
    }

    private void reloadCustomLanguages() {
        List<String> errors = EditorConfigManager.get().reloadCustomLanguages();
        List<String> refreshed = new ArrayList<>(LanguageRegistry.getDefault().ids());
        String current = languageCombo.getValue();
        loading = true;
        languageCombo.setItems(FXCollections.observableArrayList(refreshed));
        languageCombo.setValue(refreshed.contains(current) ? current : (refreshed.isEmpty() ? null : refreshed.get(0)));
        selectedLanguage = languageCombo.getValue();
        loadLanguageDraft(selectedLanguage);
        loading = false;
        showCustomLangStatus(errors.isEmpty()
                ? "Loaded " + refreshed.size() + " languages from " + EditorConfigStore.languagesDirectory()
                : String.join("; ", errors));
    }

    private void showCustomLangStatus(String text) {
        boolean visible = text != null && !text.isBlank();
        customLangStatus.setText(visible ? text : "");
        customLangStatus.setVisible(visible);
        customLangStatus.setManaged(visible);
    }

    private String validateJsonText() {
        try {
            EditorConfig parsed = EditorConfig.fromJson(jsonEditor.getText());
            String problem = EditorConfig.validate(parsed, ThemeTokens.names());
            if (problem.isEmpty()) {
                setJsonStatus("Valid JSON", true);
            } else {
                setJsonStatus(problem, false);
            }
            return problem;
        } catch (RuntimeException error) {
            String msg = error.getMessage() == null ? "Invalid JSON" : error.getMessage();
            setJsonStatus(msg, false);
            return msg;
        }
    }

    private void setJsonStatus(String text, boolean ok) {
        jsonStatus.setText(text);
        jsonStatus.getStyleClass().removeAll("editor-status-ok", "editor-status-err", "settings-error");
        jsonStatus.getStyleClass().add(ok ? "editor-status-ok" : "editor-status-err");
    }

    private void loadIntoForm(EditorConfig config) {
        loading = true;
        try {
            fontFamilyField.setText(config.fontFamily());
            fontSizeSpinner.getValueFactory().setValue((int) Math.round(config.fontSize()));
            tabSizeSpinner.getValueFactory().setValue(config.tabSize());
            insertSpacesCheck.setSelected(config.insertSpaces());
            lineNumbersCheck.setSelected(config.showLineNumbers());
            highlightLineCheck.setSelected(config.highlightCurrentLine());

            for (ColorToken token : EditorConfig.COLOR_TOKENS) {
                String value = config.colors().getOrDefault(token.key(), "");
                TextField field = colorFields.get(token.key());
                ColorPicker picker = colorPickers.get(token.key());
                Button reset = colorResetButtons.get(token.key());
                field.setText(value);
                boolean hasOverride = !value.isBlank();
                reset.setDisable(!hasOverride);
                if (hasOverride) {
                    try {
                        picker.setValue(Color.web(value));
                    } catch (IllegalArgumentException ignored) {
                        picker.setValue(resolveThemeColor(token.key()));
                    }
                } else {
                    picker.setValue(resolveThemeColor(token.key()));
                }
            }

            languageDrafts.clear();
            languageDrafts.putAll(config.languages());
            if (!languageCombo.getItems().isEmpty()) {
                selectedLanguage = selectedLanguage != null && languageCombo.getItems().contains(selectedLanguage)
                        ? selectedLanguage
                        : languageCombo.getItems().contains("json") ? "json" : languageCombo.getItems().get(0);
                languageCombo.setValue(selectedLanguage);
                loadLanguageDraft(selectedLanguage);
            }
            updateOverrideSummary();
        } finally {
            loading = false;
        }
    }

    private void updateOverrideSummary() {
        long count = colorFields.values().stream()
                .map(TextField::getText)
                .filter(v -> v != null && !v.isBlank())
                .count();
        if (count == 0) {
            overrideSummary.setText("Using active theme colors (no overrides)");
        } else {
            overrideSummary.setText(count + (count == 1 ? " color override active" : " color overrides active"));
        }
    }

    private void loadLanguageDraft(String languageId) {
        LanguageConfig lang = languageId == null
                ? LanguageConfig.EMPTY
                : languageDrafts.getOrDefault(languageId, LanguageConfig.EMPTY);
        formatterCombo.setValue(lang.formatter());
        langTabSizeField.setText(lang.tabSize() == null ? "" : Integer.toString(lang.tabSize()));
        if (lang.insertSpaces() == null) {
            langSpacesCombo.setValue("Inherit default");
        } else {
            langSpacesCombo.setValue(lang.insertSpaces() ? "Spaces" : "Tabs");
        }
        langKeywordsField.setText(String.join(", ", lang.keywords()));
    }

    private void commitCurrentLanguageDraft() {
        commitLanguageDraft(languageCombo.getValue());
    }

    private String languageTabSizeProblem() {
        String rawTab = langTabSizeField.getText() == null ? "" : langTabSizeField.getText().trim();
        if (rawTab.isEmpty()) {
            return "";
        }
        try {
            int parsed = Integer.parseInt(rawTab);
            if (parsed < 1 || parsed > 16) {
                return "Language tab size override must be between 1 and 16";
            }
            return "";
        } catch (NumberFormatException ignored) {
            return "Language tab size override must be an integer between 1 and 16";
        }
    }

    private void commitLanguageDraft(String languageId) {
        if (languageId == null || languageId.isBlank()) {
            return;
        }
        Integer tabOverride = null;
        String rawTab = langTabSizeField.getText() == null ? "" : langTabSizeField.getText().trim();
        if (!rawTab.isEmpty()) {
            try {
                tabOverride = Integer.parseInt(rawTab);
            } catch (NumberFormatException ignored) {
            }
        }
        Boolean spacesOverride = switch (langSpacesCombo.getValue() == null ? "" : langSpacesCombo.getValue()) {
            case "Spaces" -> Boolean.TRUE;
            case "Tabs" -> Boolean.FALSE;
            default -> null;
        };
        LanguageConfig next = new LanguageConfig(
                formatterCombo.getValue(),
                tabOverride,
                spacesOverride,
                EditorConfig.parseKeywords(langKeywordsField.getText()));
        if (next.isEmpty()) {
            languageDrafts.remove(languageId);
        } else {
            languageDrafts.put(languageId, next);
        }
    }

    private static int spinnerValue(Spinner<Integer> spinner, int min, int max) {
        try {
            String text = spinner.getEditor().getText();
            if (text != null && !text.isBlank()) {
                int parsed = Integer.parseInt(text.trim());
                return Math.max(min, Math.min(max, parsed));
            }
        } catch (NumberFormatException ignored) {
        }
        return spinner.getValue();
    }

    private EditorConfig buildConfigFromForm() {
        Map<String, String> colors = new LinkedHashMap<>();
        colorFields.forEach((key, field) -> {
            String value = field.getText() == null ? "" : field.getText().trim();
            if (!value.isEmpty()) {
                colors.put(key, value);
            }
        });
        return new EditorConfig(
                EditorConfig.CURRENT_VERSION,
                fontFamilyField.getText(),
                spinnerValue(fontSizeSpinner, 9, 32),
                spinnerValue(tabSizeSpinner, 1, 16),
                insertSpacesCheck.isSelected(),
                lineNumbersCheck.isSelected(),
                highlightLineCheck.isSelected(),
                colors,
                languageDrafts);
    }

    private void openLanguagesFolder() {
        Path dir = EditorConfigStore.languagesDirectory();
        try {
            Files.createDirectories(dir);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
            } else {
                showCustomLangStatus("Languages folder: " + dir);
            }
        } catch (IOException | RuntimeException error) {
            showCustomLangStatus("Cannot open " + dir + ": " + error.getMessage());
        }
    }

    private static List<ColorToken> syntaxTokens() {
        List<ColorToken> list = new ArrayList<>();
        for (ColorToken token : EditorConfig.COLOR_TOKENS) {
            if (token.key().startsWith("token-")) {
                list.add(token);
            }
        }
        return list;
    }

    private static List<ColorToken> uiTokens() {
        List<ColorToken> list = new ArrayList<>();
        for (ColorToken token : EditorConfig.COLOR_TOKENS) {
            if (!token.key().startsWith("token-")) {
                list.add(token);
            }
        }
        return list;
    }

    private static String resolveThemeHex(String tokenKey) {
        ThemeDefinition theme = ThemeManager.get().active();
        if (theme == null) {
            return "";
        }
        String value = theme.editor().get(tokenKey);
        if (value == null || value.isBlank()) {
            ThemeDefinition fallback = ThemeManager.get().catalog().fallback(theme.base());
            value = fallback == null ? null : fallback.editor().get(tokenKey);
        }
        return value == null ? "" : value.trim();
    }

    private static Color resolveThemeColor(String tokenKey) {
        String hex = resolveThemeHex(tokenKey);
        if (!hex.isEmpty()) {
            try {
                return Color.web(hex);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Color.web("#6c7086");
    }

    private static String toHex(Color color) {
        int r = (int) Math.round(color.getRed() * 255);
        int g = (int) Math.round(color.getGreen() * 255);
        int b = (int) Math.round(color.getBlue() * 255);
        if (color.getOpacity() < 0.999) {
            int a = (int) Math.round(color.getOpacity() * 255);
            return String.format("#%02x%02x%02x%02x", r, g, b, a);
        }
        return String.format("#%02x%02x%02x", r, g, b);
    }

    private static Node card(String title, String description, Node body) {
        return card(title, description, null, body);
    }

    private static Node card(String title, String description, Node headerActions, Node body) {
        VBox headerText = new VBox(2);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("editor-settings-card-title");
        headerText.getChildren().add(titleLabel);
        if (description != null && !description.isBlank()) {
            Label descLabel = new Label(description);
            descLabel.setWrapText(true);
            descLabel.setMinHeight(Region.USE_PREF_SIZE);
            descLabel.getStyleClass().add("editor-settings-card-hint");
            headerText.getChildren().add(descLabel);
        }
        HBox.setHgrow(headerText, Priority.ALWAYS);

        VBox card = new VBox(10);
        card.getStyleClass().add("editor-settings-card");
        card.setFillWidth(true);
        if (headerActions != null) {
            HBox header = new HBox(10, headerText, headerActions);
            header.setAlignment(Pos.CENTER_LEFT);
            card.getChildren().addAll(header, body);
        } else {
            card.getChildren().addAll(headerText, body);
        }
        return card;
    }

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("settings-field-label");
        return label;
    }

    private static void addLabeledControl(GridPane grid, int row, String title, Node field) {
        grid.add(fieldLabel(title), 0, row);
        grid.add(field, 1, row);
    }
}
