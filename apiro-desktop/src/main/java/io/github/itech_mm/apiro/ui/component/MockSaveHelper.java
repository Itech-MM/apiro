package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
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
import javafx.stage.Stage;

public final class MockSaveHelper {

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
        Optional<MockRule> existing = MockRules.findSameTarget(project.mocks(), baseRule.match());
        if (existing.isEmpty()) {
            commitNew(target, baseRule, createdPrefix + baseRule.name(), status, owner, null);
            return;
        }

        MockRule found = existing.get();
        String methodLabel = found.match().method() == null ? "ANY" : found.match().method().name();
        String existingName = found.name().isBlank() ? found.match().path() : found.name();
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
                .addButton("New case", () -> {
                    MockRule caseRule = MockRules.fromRequestCase(request, lastResult, baseUrl, resolver::resolve,
                            source);
                    commitNew(target, caseRule, "Created mock case: " + caseRule.name(), status, owner, () -> {
                        if (mocksDraft != null) {
                            mocksDraft.requestTarget(target.id(), caseRule.id());
                        }
                        if (navigation != null) {
                            navigation.go(Pages.MOCKS);
                        }
                    });
                })
                .addButton("Add response", () -> {
                    MockResponse captured = baseRule.responses().get(0);
                    MockRule updated = MockRules.withAppendedResponse(found, captured);
                    commitUpdated(target, updated, captured.body(),
                            "Added response to mock rule: " + existingName, status, owner);
                })
                .addButton("Replace", () -> {
                    MockResponse captured = baseRule.responses().get(0);
                    MockRule updated = MockRules.withReplacedResponse(found, captured);
                    commitUpdated(target, updated, captured.body(),
                            "Updated mock rule: " + existingName, status, owner);
                })
                .addButton("Cancel", null)
                .build()
                .showAsync();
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
}
