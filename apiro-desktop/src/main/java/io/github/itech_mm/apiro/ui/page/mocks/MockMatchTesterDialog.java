package io.github.itech_mm.apiro.ui.page.mocks;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.mock.MockEngine;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.ui.EditorStyle;
import io.github.itech_mm.apiro.ui.editor.BodyDiagnosticsProvider;
import io.github.itech_mm.apiro.ui.editor.VariableDiagnosticsProvider;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

final class MockMatchTesterDialog extends AbstractFxDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private final List<MockRule> rules;
    private final VariableResolver resolver;
    private final String baseUrl;

    private final ComboBox<HttpMethod> methodCombo = new ComboBox<>(
            FXCollections.observableArrayList(HttpMethod.values()));
    private final TextField pathField = new TextField();
    private final CodeEditor headersEditor = new CodeEditor();
    private final ComboBox<BodyType> bodyTypeCombo = new ComboBox<>(
            FXCollections.observableArrayList(BodyType.JSON, BodyType.FORM, BodyType.TEXT, BodyType.NONE));
    private final CodeEditor bodyEditor = new CodeEditor();

    private final VBox resultBox = new VBox(4);
    private final Label resultTitle = new Label();
    private final Label resultBadge = new Label();
    private final Label resultMeta = new Label();
    private final Button jumpButton = new Button("Jump to rule");

    private MockRule lastMatched;
    private double dragOffsetX;
    private double dragOffsetY;

    private MockMatchTesterDialog(Stage owner, List<MockRule> rules, MockRule seedRule, VariableResolver resolver,
                                  AtomicReference<String> jumpTargetId) {
        super(owner, 0);
        this.rules = rules == null ? List.of() : List.copyOf(rules);
        this.resolver = resolver;
        this.baseUrl = resolver == null ? "" : resolver.value("baseUrl").map(resolver::resolve).orElse("");

        HBox header = buildHeader();

        Label hint = new Label(
                "Simulate an incoming request against the current enabled mock rules without sending network traffic.");
        hint.getStyleClass().add("settings-page-hint");
        hint.setWrapText(true);

        methodCombo.setPrefWidth(112);
        methodCombo.setMinWidth(112);
        methodCombo.getStyleClass().add("field-combo");
        pathField.setPromptText("/login?mode=strict or ${baseUrl}/pets/1");
        pathField.getStyleClass().add("mock-field");
        pathField.setMinWidth(0);
        HBox.setHgrow(pathField, Priority.ALWAYS);
        HBox requestRow = new HBox(8, methodCombo, pathField);
        requestRow.setAlignment(Pos.CENTER_LEFT);

        Label headersLabel = new Label("Headers (Key: Value per line, optional)");
        headersLabel.getStyleClass().add("settings-field-label");
        EditorStyle.applyInset(headersEditor);
        headersEditor.getStyleClass().add("override-editor");
        headersEditor.setLanguage("plaintext");
        headersEditor.setPrefHeight(74);
        headersEditor.setMinHeight(74);

        Label bodyLabel = new Label("Request body (optional)");
        bodyLabel.getStyleClass().add("settings-field-label");
        bodyTypeCombo.setPrefWidth(120);
        bodyTypeCombo.getStyleClass().add("field-combo");
        Region bodySpacer = new Region();
        HBox.setHgrow(bodySpacer, Priority.ALWAYS);
        HBox bodyHeader = new HBox(8, bodyLabel, bodySpacer, bodyTypeCombo);
        bodyHeader.setAlignment(Pos.CENTER_LEFT);

        EditorStyle.applyInset(bodyEditor);
        bodyEditor.getStyleClass().add("override-editor");
        bodyEditor.setLanguage("json");
        bodyEditor.setPrefHeight(130);
        bodyEditor.setMinHeight(110);

        resultTitle.getStyleClass().add("mock-rule-name");
        resultTitle.setMinWidth(0);
        HBox.setHgrow(resultTitle, Priority.ALWAYS);
        resultBadge.getStyleClass().add("mock-status-pill");
        resultBadge.setMinWidth(Region.USE_PREF_SIZE);
        HBox resultTop = new HBox(8, resultTitle, resultBadge);
        resultTop.setAlignment(Pos.CENTER_LEFT);
        resultMeta.getStyleClass().add("settings-page-hint");
        resultMeta.setWrapText(true);
        resultBox.getChildren().addAll(resultTop, resultMeta);
        resultBox.getStyleClass().add("mock-test-result");

        seedInputs(seedRule);

        methodCombo.valueProperty().addListener((obs, oldV, newV) -> evaluate());
        pathField.textProperty().addListener((obs, oldV, newV) -> evaluate());
        headersEditor.textProperty().addListener((obs, oldV, newV) -> evaluate());
        bodyTypeCombo.valueProperty().addListener((obs, oldV, newV) -> {
            syncBodyEditorMode(newV);
            evaluate();
        });
        bodyEditor.textProperty().addListener((obs, oldV, newV) -> evaluate());
        syncBodyEditorMode(bodyTypeCombo.getValue());
        evaluate();

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("dialog-close-button");
        closeButton.setOnAction(event -> close());

        jumpButton.getStyleClass().add("dialog-action-button");
        jumpButton.setOnAction(event -> {
            if (lastMatched != null) {
                jumpTargetId.set(lastMatched.id());
                close();
            }
        });

        HBox buttons = new HBox(8, closeButton, jumpButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox content = new VBox(10,
                hint,
                requestRow,
                new VBox(4, headersLabel, headersEditor),
                new VBox(4, bodyHeader, bodyEditor),
                resultBox);
        content.getStyleClass().add("settings-content");

        VBox shell = new VBox(header, content);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(620);
        shell.setMaxWidth(680);

        VBox container = new VBox(shell, buttons);
        container.getStyleClass().add("alert-container");
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                MockMatchTesterDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                MockMatchTesterDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                MockMatchTesterDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
    }

    static void show(Stage owner, List<MockRule> rules, MockRule seedRule, VariableResolver resolver,
                     Consumer<String> onJumpToRule) {
        AtomicReference<String> jumpTargetId = new AtomicReference<>();
        FxThread.call(() -> {
            MockMatchTesterDialog dialog = new MockMatchTesterDialog(owner, rules, seedRule, resolver, jumpTargetId);
            dialog.showAndWait();
            return null;
        });
        String targetId = jumpTargetId.get();
        if (targetId != null && onJumpToRule != null) {
            onJumpToRule.accept(targetId);
        }
    }

    private HBox buildHeader() {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-mock");
        Label title = new Label("Test Mock Match");
        title.getStyleClass().add("settings-header-title");
        Label subtitle = new Label(rules.size() + (rules.size() == 1 ? " rule" : " rules"));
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

    private void seedInputs(MockRule seed) {
        if (seed == null) {
            methodCombo.setValue(HttpMethod.GET);
            pathField.setText("/");
            bodyTypeCombo.setValue(BodyType.JSON);
            bodyEditor.setText("");
            return;
        }
        methodCombo.setValue(seed.match().method() != null ? seed.match().method() : HttpMethod.GET);
        pathField.setText(seedPathWithQuery(seed));
        StringBuilder hdr = new StringBuilder();
        for (KeyValue header : seed.match().headers()) {
            if (!header.enabled() || header.key().isBlank()) {
                continue;
            }
            if (!hdr.isEmpty()) {
                hdr.append('\n');
            }
            String value = header.value().isEmpty() ? "value" : resolveText(header.value());
            hdr.append(header.key()).append(": ").append(value);
        }
        headersEditor.setText(hdr.toString());
        bodyTypeCombo.setValue(BodyType.JSON);
        bodyEditor.setText(seedBodyText(seed.match().body()));
    }

    private String seedPathWithQuery(MockRule seed) {
        StringBuilder path = new StringBuilder(seed.match().path().isBlank() ? "/" : seed.match().path());
        boolean hasQuery = path.indexOf("?") >= 0;
        for (KeyValue query : seed.match().query()) {
            if (!query.enabled() || query.key().isBlank()) {
                continue;
            }
            path.append(hasQuery ? '&' : '?');
            hasQuery = true;
            String value = query.value().isEmpty() ? "value" : resolveText(query.value());
            path.append(URLEncoder.encode(query.key(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
        return path.toString();
    }

    private String seedBodyText(List<Assertion> assertions) {
        if (assertions == null || assertions.isEmpty()) {
            return "";
        }
        JsonObject root = new JsonObject();
        for (Assertion assertion : assertions) {
            if (assertion.source() == Assertion.Source.BODY && assertion.operator() == Assertion.Operator.EQUALS) {
                return resolveText(assertion.expected());
            }
            if (assertion.source() == Assertion.Source.JSON_PATH && assertion.expression().startsWith("$.")) {
                String path = assertion.expression().substring(2);
                String[] parts = path.split("\\.");
                JsonObject cursor = root;
                boolean ok = parts.length > 0;
                for (int i = 0; i < parts.length - 1; i++) {
                    String part = parts[i].trim();
                    if (part.isEmpty() || part.contains("[")) {
                        ok = false;
                        break;
                    }
                    if (!cursor.has(part)) {
                        JsonObject child = new JsonObject();
                        cursor.add(part, child);
                        cursor = child;
                    } else if (cursor.get(part).isJsonObject()) {
                        cursor = cursor.getAsJsonObject(part);
                    } else {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    String leaf = parts[parts.length - 1].trim();
                    if (!leaf.isEmpty() && !leaf.contains("[")) {
                        cursor.addProperty(leaf, resolveText(assertion.expected()));
                    }
                }
            }
        }
        return root.size() > 0 ? new GsonBuilder().setPrettyPrinting().create().toJson(root) : "";
    }

    private void syncBodyEditorMode(BodyType type) {
        boolean disabled = type == null || type == BodyType.NONE;
        bodyEditor.setDisable(disabled);
        String language = type == null ? "plaintext" : switch (type) {
            case JSON -> "json";
            case XML -> "xml";
            case HTML -> "html";
            default -> "plaintext";
        };
        bodyEditor.setLanguage(language);
        bodyEditor.setDiagnosticsProvider(new BodyDiagnosticsProvider(() -> language,
                new VariableDiagnosticsProvider()));
    }

    private void evaluate() {
        HttpMethod method = methodCombo.getValue() != null ? methodCombo.getValue() : HttpMethod.GET;
        String rawUrl = pathField.getText() == null ? "/" : pathField.getText().trim();
        String resolvedUrl = resolveText(rawUrl.isEmpty() ? "/" : rawUrl);
        List<KeyValue> headers = parseHeaders(headersEditor.getText());
        RequestBody body = buildRequestBody();
        PreparedRequest request = new PreparedRequest(method, resolvedUrl, headers, body, null, List.of());

        MockEngine engine = new MockEngine(rules, baseUrl, this::resolveText, null);
        Optional<MockRule> found = engine.find(request);
        resultBox.getStyleClass().removeAll("mock-test-result-matched", "mock-test-result-miss");
        if (found.isPresent()) {
            MockRule rule = found.get();
            lastMatched = rule;
            resultBox.getStyleClass().add("mock-test-result-matched");
            String name = rule.name().isBlank() ? rule.match().path() : rule.name();
            String matchMethod = rule.match().method() == null ? "ANY" : rule.match().method().name();
            resultTitle.setText("Matched: " + name);
            resultBadge.setText(responseSummary(rule.responses()));
            resultMeta.setText(matchMethod + " " + rule.match().path()
                    + "  •  priority #" + rule.priority()
                    + "  •  " + MockEngine.conditionCount(rule.match()) + " conditions");
            jumpButton.setDisable(false);
        } else {
            lastMatched = null;
            resultBox.getStyleClass().add("mock-test-result-miss");
            resultTitle.setText("404 — No enabled mock rule matched");
            resultBadge.setText("404");
            resultMeta.setText("Check enabled toggle, HTTP method, path segments, or query/header/body conditions.");
            jumpButton.setDisable(true);
        }
    }

    private List<KeyValue> parseHeaders(String text) {
        List<KeyValue> parsed = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return parsed;
        }
        for (String line : text.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = resolveText(line.substring(0, colon)).trim();
            String value = resolveText(line.substring(colon + 1)).trim();
            if (!key.isEmpty()) {
                parsed.add(KeyValue.of(key, value));
            }
        }
        return parsed;
    }

    private RequestBody buildRequestBody() {
        BodyType type = bodyTypeCombo.getValue();
        String text = bodyEditor.getText() == null ? "" : bodyEditor.getText();
        if (type == null || type == BodyType.NONE) {
            return RequestBody.none();
        }
        if (type == BodyType.FORM) {
            List<KeyValue> form = new ArrayList<>();
            for (String line : text.split("\\R")) {
                int split = line.indexOf('=');
                if (split < 0) {
                    split = line.indexOf(':');
                }
                if (split <= 0) {
                    continue;
                }
                String key = resolveText(line.substring(0, split)).trim();
                String value = resolveText(line.substring(split + 1)).trim();
                if (!key.isEmpty()) {
                    form.add(KeyValue.of(key, value));
                }
            }
            return new RequestBody(BodyType.FORM, "", null, null, form, null, null);
        }
        return RequestBody.of(type, resolveText(text));
    }

    private String resolveText(String text) {
        if (text == null) {
            return "";
        }
        return resolver == null ? text : resolver.resolve(text);
    }

    private static String responseSummary(List<MockResponse> responses) {
        if (responses == null || responses.isEmpty()) {
            return "—";
        }
        MockResponse first = responses.get(0);
        String base = first.failure() != null ? first.failure().name() : Integer.toString(first.status());
        return responses.size() > 1 ? base + " +" + (responses.size() - 1) : base;
    }
}
