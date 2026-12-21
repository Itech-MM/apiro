package io.github.itech_mm.apiro.ui.component;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.code_editor.formatting.CodeFormatter;
import io.github.itech_framework.code_editor.formatting.FormatOptions;
import io.github.itech_framework.code_editor.internal.BuiltInFormatters;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.BodyDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableCompletionProvider;
import io.github.itech_mm.apiro.ui.editor.VariableDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableStyler;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

@FxComponent("/views/components/body-editor.fxml")
public class BodyEditorView {

    @FXML
    @Root
    private VBox root;

    @FXML
    private HBox chipBox;
    
    @FXML
    private HBox header;

    @FXML
    private Button beautifyButton;

    @FXML
    private Label contentTypeLabel;

    @FXML
    private StackPane contentPane;

    @FXML
    private CodeEditor editor;

    @FXML
    private Label placeholderLabel;

    @FxUse
    private FxProvider<KeyValueTableView> formTables;

    private static final VariableCompletionProvider COMPLETION = new VariableCompletionProvider();
    private static final VariableDiagnosticsProvider VARIABLE_DIAGNOSTICS = new VariableDiagnosticsProvider();

    private final ToggleGroup group = new ToggleGroup();
    private final Map<BodyType, ToggleButton> chips = new EnumMap<>(BodyType.class);
    private final ReadOnlyStringWrapper preview = new ReadOnlyStringWrapper("none");
    private KeyValueTableView formTable;
    private String currentLanguage = "plaintext";
    private BodyType loadedType = BodyType.NONE;
    private String loadedContentType = "";
    private String loadedCharset = "UTF-8";
    private List<FormPart> loadedParts = List.of();
    private String loadedFilePath = "";

    @OnInit
    private void init() {
        formTable = formTables.get();
        contentPane.getChildren().add(formTable.getRoot());
        formTable.getRoot().setPadding(new Insets(12, 16, 12, 16));
        EditorStyle.apply(editor);
        VariableStyler.install(editor);
        installVariableCompletion();
        for (BodyType type : BodyType.values()) {
            ToggleButton chip = new ToggleButton(label(type));
            chip.getStyleClass().add("chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setToggleGroup(group);
            chip.setUserData(type);
            chips.put(type, chip);
            chipBox.getChildren().add(chip);
        }
        group.selectedToggleProperty().addListener((observable, oldToggle, newToggle) -> onSelectionChanged(oldToggle, newToggle));
        group.selectToggle(chips.get(BodyType.NONE));
    }

    public VBox getRoot() {
        return root;
    }
    
    public HBox getHeader() {
        return header;
    }

    public ReadOnlyStringProperty previewProperty() {
        return preview.getReadOnlyProperty();
    }

    public String getPreview() {
        return preview.get();
    }

    public void setBody(RequestBody body) {
        loadedType = body.type();
        loadedContentType = body.contentType();
        loadedCharset = body.charset();
        loadedParts = body.parts();
        loadedFilePath = body.filePath();
        editor.setText(body.text());
        formTable.setItems(body.form());
        Toggle target = chips.get(body.type());
        if (group.getSelectedToggle() == target) {
            render();
        } else {
            group.selectToggle(target);
        }
    }

    public RequestBody getBody() {
        BodyType type = selectedType();
        String contentType = type == loadedType ? loadedContentType : "";
        return new RequestBody(type, editor.getText(), contentType, loadedCharset, formTable.getItems(),
                loadedParts, loadedFilePath);
    }

    public record ValidationError(String format, String message, BodyValidator.Issue issue) {
    }

    public static Optional<ValidationError> validateBody(RequestBody body) {
        if (body == null || body.type() == null) {
            return Optional.empty();
        }
        String language = languageFor(body.type());
        List<BodyValidator.Issue> issues = BodyValidator.validate(language, body.text());
        if (issues.isEmpty()) {
            return Optional.empty();
        }
        BodyValidator.Issue first = issues.get(0);
        String format = label(body.type());
        String message = BodyValidator.formatIssue(language, body.text(), first);
        return Optional.of(new ValidationError(format, message, first));
    }

    public void revealIssue(BodyValidator.Issue issue) {
        if (!selectedType().isText()) {
            return;
        }
        if (issue != null) {
            int len = editor.getLength();
            int pos = Math.max(0, Math.min(issue.start(), len));
            editor.moveCaret(pos);
        }
        editor.requestFocus();
    }

    private void onSelectionChanged(Toggle oldToggle, Toggle newToggle) {
        if (newToggle == null) {
            group.selectToggle(oldToggle);
            return;
        }
        render();
    }
    
    @FXML
    private void onBeautify() {
        if (selectedType() == BodyType.XML) {
            XmlPretty.format(editor.getText()).ifPresent(editor::setText);
            return;
        }
        CodeFormatter formatter = BuiltInFormatters.forLanguage(editor.getLanguageDefinition());
        if (formatter == null) {
            return;
        }
        editor.applyEdits(formatter.format(editor.getText(),
                new FormatOptions(editor.getTabSize(), editor.isInsertSpaces())));
    }

    private BodyType selectedType() {
        Toggle selected = group.getSelectedToggle();
        return selected == null ? BodyType.NONE : (BodyType) selected.getUserData();
    }

    private void render() {
        BodyType type = selectedType();
        boolean text = type.isText();
        boolean form = type == BodyType.FORM;

        show(editor, text);
        show(formTable.getRoot(), form);
        show(placeholderLabel, !text && !form);
        beautifyButton.setVisible(type == BodyType.JSON || type == BodyType.XML);
        placeholderLabel.setText(switch (type) {
            case NONE -> "This request has no body";
            case MULTIPART, BINARY -> "Not available yet";
            default -> "";
        });

        if (text) {
            currentLanguage = languageFor(type);
            editor.setLanguage(currentLanguage);
            installVariableCompletion();
        } else {
            currentLanguage = "plaintext";
        }
        String displayedContentType = effectiveContentTypeLabel(type);
        contentTypeLabel.setText(displayedContentType);
        contentTypeLabel.setTooltip(displayedContentType.isBlank() ? null : new Tooltip(displayedContentType));
        preview.set(label(type));
    }

    private void installVariableCompletion() {
        editor.setCompletionProvider(COMPLETION);
        editor.setCompletionAutoOpen(true);
        editor.setCompletionMinChars(1);
        String activeLanguage = currentLanguage;
        editor.setDiagnosticsProvider(new BodyDiagnosticsProvider(() -> activeLanguage, VARIABLE_DIAGNOSTICS));
    }

    private String effectiveContentTypeLabel(BodyType type) {
        String base = type == loadedType && !loadedContentType.isBlank()
                ? loadedContentType
                : type.defaultContentType();
        if (type.isText() && !base.isBlank()
                && !loadedCharset.equalsIgnoreCase("UTF-8")
                && !base.toLowerCase(Locale.ROOT).contains("charset=")) {
            return base + "; charset=" + loadedCharset;
        }
        return base;
    }

    private static String languageFor(BodyType type) {
        return switch (type) {
            case JSON -> "json";
            case XML -> "xml";
            case HTML -> "html";
            default -> "plaintext";
        };
    }

    private void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static String label(BodyType type) {
        return switch (type) {
            case NONE -> "none";
            case JSON -> "JSON";
            case XML -> "XML";
            case TEXT -> "Text";
            case HTML -> "HTML";
            case FORM -> "Form";
            case MULTIPART -> "Multipart";
            case BINARY -> "Binary";
        };
    }
}