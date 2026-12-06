package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.mock.MockEngine;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.page.mocks.MocksDraft;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

public final class MockSaveHelper {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";

    private MockSaveHelper() {
    }

    public static void saveFromRequest(OpenProject target, RequestItem request, ExchangeResult lastResult,
                                       MockRule.Source source, String createdPrefix, MocksDraft mocksDraft,
                                       Navigation navigation, AppStatus status, Stage owner) {
        if (target == null || request == null) {
            return;
        }
        Project project = target.project();
        String envId = target.environmentIdProperty().get();
        VariableResolver resolver = VariableResolver.forItem(project, envId, request.id());
        String baseUrl = resolver.value("baseUrl").map(resolver::resolve).orElse("");
        MockRule baseRule = MockRules.fromRequest(request, lastResult, baseUrl, source);
        List<MockRule> candidates = MockRules.findSameTargetCandidates(project.mocks(), baseRule.match());
        if (candidates.isEmpty()) {
            commitNew(target, baseRule, createdPrefix + baseRule.name(), status, owner, null);
            return;
        }

        Runnable createNewCase = () -> {
            MockRule caseRule = MockRules.fromRequestCase(request, lastResult, baseUrl, resolver::resolve, source);
            commitNew(target, caseRule, "Created mock case: " + caseRule.name(), status, owner, () -> {
                if (mocksDraft != null) {
                    mocksDraft.requestTarget(target.id(), caseRule.id());
                }
                if (navigation != null) {
                    navigation.go(Pages.MOCKS);
                }
            });
        };

        if (candidates.size() == 1) {
            MockRule found = candidates.get(0);
            String methodLabel = found.match().method() == null ? "ANY" : found.match().method().name();
            String existingName = displayName(found);
            String message = "A rule for " + methodLabel + " " + found.match().path()
                    + " (\"" + existingName + "\") already exists.\n\n"
                    + "• New case — create a conditional rule matching this request's inputs and open it in Mocks\n"
                    + "• Add response — append this response to \"" + existingName + "\" to cycle on repeated calls\n"
                    + "• Replace — update \"" + existingName + "\" with this response";

            AlertDialog.builder()
                    .level(AlertDialog.Level.INFO)
                    .title("Mock rule already exists")
                    .message(message)
                    .addOwner(owner)
                    .addButton("New case", createNewCase)
                    .addButton("Add response", () -> appendToRule(target, found, baseRule, status, owner))
                    .addButton("Replace", () -> replaceRuleResponses(target, found, baseRule, status, owner))
                    .addButton("Cancel", null)
                    .build()
                    .showAsync();
            return;
        }

        MockRule preselected = MockRules.findSameTarget(candidates, baseRule.match()).orElse(candidates.get(0));
        SaveCaseDialog.show(owner, baseRule.match().method() == null ? "ANY" : baseRule.match().method().name(),
                MockRules.normalizeTargetPath(baseRule.match().path()), candidates, preselected,
                createNewCase,
                selected -> appendToRule(target, selected, baseRule, status, owner),
                selected -> replaceRuleResponses(target, selected, baseRule, status, owner));
    }

    private static void appendToRule(OpenProject target, MockRule selected, MockRule baseRule, AppStatus status,
                                     Stage owner) {
        MockResponse captured = baseRule.responses().get(0);
        MockRule updated = MockRules.withAppendedResponse(selected, captured);
        commitUpdated(target, updated, captured.body(),
                "Added response to mock rule: " + displayName(selected), status, owner);
    }

    private static void replaceRuleResponses(OpenProject target, MockRule selected, MockRule baseRule,
                                             AppStatus status, Stage owner) {
        MockResponse captured = baseRule.responses().get(0);
        MockRule updated = MockRules.withReplacedResponse(selected, captured);
        commitUpdated(target, updated, captured.body(),
                "Updated mock rule: " + displayName(selected), status, owner);
    }

    private static String displayName(MockRule rule) {
        return rule.name().isBlank() ? rule.match().path() : rule.name();
    }

    private static void commitNew(OpenProject target, MockRule rule, String statusText, AppStatus status,
                                  Stage owner, Runnable afterCommit) {
        String body = rule.responses().isEmpty() ? "" : rule.responses().get(0).body();
        confirmSecret(body, owner, () -> {
            target.updateProject(current -> {
                List<MockRule> next = new ArrayList<>(current.mocks());
                next.add(rule);
                return current.withMocks(next);
            });
            status.show(statusText);
            if (afterCommit != null) {
                afterCommit.run();
            }
        });
    }

    private static void commitUpdated(OpenProject target, MockRule updated, String body, String statusText,
                                      AppStatus status, Stage owner) {
        confirmSecret(body, owner, () -> {
            target.updateProject(current -> current.withMocks(MockRules.replaceRule(current.mocks(), updated)));
            status.show(statusText);
        });
    }

    private static void confirmSecret(String body, Stage owner, Runnable commit) {
        Optional<String> warning = MockRules.looksLikeSecret(body);
        if (warning.isPresent()) {
            AlertDialog.builder()
                    .level(AlertDialog.Level.WARNING)
                    .title("Possible secret in mock body")
                    .message(warning.get())
                    .addOwner(owner)
                    .addButton("Save anyway", commit)
                    .addButton("Cancel", null)
                    .build()
                    .showAsync();
        } else {
            commit.run();
        }
    }

    private static final class SaveCaseDialog extends AbstractFxDialog {

        private final ComboBox<MockRule> caseCombo = new ComboBox<>();
        private final Label detailLabel = new Label();
        private double dragOffsetX;
        private double dragOffsetY;

        private SaveCaseDialog(Stage owner, String methodLabel, String path, List<MockRule> candidates,
                               MockRule preselected, AtomicReference<Runnable> nextAction,
                               Runnable onNewCase, Consumer<MockRule> onAppend, Consumer<MockRule> onReplace) {
            super(owner, 0);
            configureAnimation(0.99, 0);
            if (owner != null && owner.getScene() != null
                    && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
                rootPane.getStyleClass().add("dark-mode");
            }

            HBox header = buildHeader(methodLabel + " " + path, candidates.size() + " cases");

            Label hint = new Label(
                    "Multiple mock cases already exist for this endpoint. Create a new conditional case, or choose an existing case to update.");
            hint.getStyleClass().add("settings-page-hint");
            hint.setWrapText(true);

            Label targetLabel = new Label("Target existing case");
            targetLabel.getStyleClass().add("settings-field-label");

            caseCombo.setItems(FXCollections.observableArrayList(candidates));
            caseCombo.setMaxWidth(Double.MAX_VALUE);
            caseCombo.getStyleClass().add("field-combo");
            caseCombo.setConverter(new StringConverter<>() {
                @Override
                public String toString(MockRule rule) {
                    return rule == null ? "" : caseOptionLabel(rule);
                }

                @Override
                public MockRule fromString(String string) {
                    return null;
                }
            });
            caseCombo.valueProperty().addListener((obs, oldValue, next) -> updateDetails(next));
            caseCombo.setValue(preselected != null ? preselected : candidates.get(0));

            detailLabel.getStyleClass().add("settings-page-hint");
            detailLabel.setWrapText(true);

            VBox content = new VBox(10, hint, new VBox(4, targetLabel, caseCombo, detailLabel));
            content.getStyleClass().add("settings-content");

            VBox shell = new VBox(header, content);
            shell.getStyleClass().add("settings-shell");
            shell.setPrefWidth(540);
            shell.setMaxWidth(600);

            Button cancelButton = new Button("Cancel");
            cancelButton.getStyleClass().add("dialog-close-button");
            cancelButton.setOnAction(event -> close());

            Button replaceButton = new Button("Replace");
            replaceButton.getStyleClass().add("dialog-close-button");
            replaceButton.setOnAction(event -> {
                MockRule chosen = caseCombo.getValue();
                if (chosen != null) {
                    nextAction.set(() -> onReplace.accept(chosen));
                }
                close();
            });

            Button addButton = new Button("Add response");
            addButton.getStyleClass().add("dialog-close-button");
            addButton.setOnAction(event -> {
                MockRule chosen = caseCombo.getValue();
                if (chosen != null) {
                    nextAction.set(() -> onAppend.accept(chosen));
                }
                close();
            });

            Button newCaseButton = new Button("New case");
            newCaseButton.getStyleClass().add("dialog-action-button");
            newCaseButton.setOnAction(event -> {
                nextAction.set(onNewCase);
                close();
            });

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox buttons = new HBox(8, cancelButton, spacer, replaceButton, addButton, newCaseButton);
            buttons.setAlignment(Pos.CENTER_RIGHT);

            VBox container = new VBox(shell, buttons);
            container.getStyleClass().add("alert-container");
            rootPane.getChildren().add(container);

            applyStylesheets(List.of(
                    MockSaveHelper.class.getResource(APP_STYLESHEET).toExternalForm(),
                    MockSaveHelper.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                    MockSaveHelper.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));
        }

        static void show(Stage owner, String methodLabel, String path, List<MockRule> candidates,
                         MockRule preselected, Runnable onNewCase,
                         Consumer<MockRule> onAppend, Consumer<MockRule> onReplace) {
            AtomicReference<Runnable> nextAction = new AtomicReference<>();
            FxThread.call(() -> {
                SaveCaseDialog dialog = new SaveCaseDialog(owner, methodLabel, path, candidates, preselected,
                        nextAction, onNewCase, onAppend, onReplace);
                dialog.showAndWait();
                return null;
            });
            Runnable action = nextAction.get();
            if (action != null) {
                action.run();
            }
        }

        private HBox buildHeader(String endpointTitle, String countLabel) {
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", "icon-mock");
            Label title = new Label("Mock cases for " + endpointTitle);
            title.getStyleClass().add("settings-header-title");
            Label subtitle = new Label(countLabel);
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

        private void updateDetails(MockRule rule) {
            if (rule == null) {
                detailLabel.setText("");
                return;
            }
            int conditions = MockEngine.conditionCount(rule.match());
            int responses = rule.responses().size();
            String condText = conditions == 0
                    ? "fallback (no extra conditions)"
                    : conditions + (conditions == 1 ? " condition" : " conditions");
            String respText = responses + (responses == 1 ? " response" : " responses");
            String stateText = rule.enabled() ? "" : "  •  disabled";
            detailLabel.setText(condText + "  •  " + respText + "  •  priority #" + rule.priority() + stateText);
        }

        private static String caseOptionLabel(MockRule rule) {
            String name = displayName(rule);
            String status = "—";
            if (!rule.responses().isEmpty()) {
                MockResponse first = rule.responses().get(0);
                status = first.failure() != null ? first.failure().name() : Integer.toString(first.status());
                if (rule.responses().size() > 1) {
                    status = status + " +" + (rule.responses().size() - 1);
                }
            }
            int conditions = MockEngine.conditionCount(rule.match());
            String condBadge = conditions == 0 ? "fallback" : conditions + " cond";
            return name + "  [" + (rule.enabled() ? status : "OFF") + ", " + condBadge + "]";
        }
    }
}
