package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.ProjectDoctor;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Category;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Issue;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Report;
import io.github.itech_mm.apiro.service.project.ProjectDoctor.Severity;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.ui.AppStatus;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class DoctorDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String STYLESHEET = "/static/css/settings.css";

    private record FixField(String variableName, boolean secret, TextField input) {
    }

    private DoctorDialog() {
    }

    public static void open(Window owner, OpenProject openProject, AppStatus status, Runnable openMocks) {
        if (openProject == null) {
            return;
        }
        String envId = openProject.environmentIdProperty().get();
        List<FixField> fixFields = new ArrayList<>();

        Label headerSubtitle = new Label();
        headerSubtitle.getStyleClass().add("settings-header-subtitle");
        HBox header = buildHeader(headerSubtitle);

        Label subtitle = new Label();
        subtitle.getStyleClass().add("settings-page-hint");
        subtitle.setWrapText(true);

        Label summaryBadge = new Label();
        summaryBadge.getStyleClass().add("doctor-summary");

        VBox issuesBox = new VBox(10);
        issuesBox.setFillWidth(true);

        ScrollPane scroll = new ScrollPane(issuesBox);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(340);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Button recheckButton = new Button("Re-check");
        recheckButton.getStyleClass().add("settings-browse-button");

        Runnable render = () -> {
            fixFields.clear();
            issuesBox.getChildren().clear();
            Project project = openProject.project();
            Report report = ProjectDoctor.diagnose(project, openProject.localState(), envId);
            String envLabel = report.environmentName().isBlank() ? "project defaults" : report.environmentName();
            headerSubtitle.setText(report.projectName() + " · " + envLabel);
            subtitle.setText("Health scan for \"" + report.projectName() + "\" (" + envLabel + ").");
            if (report.issues().isEmpty()) {
                summaryBadge.setText("Healthy: 0 errors, 0 warnings");
                Label ok = new Label("All checks passed. Variables, secrets and mock rules look healthy.");
                ok.getStyleClass().add("settings-page-hint");
                ok.setWrapText(true);
                issuesBox.getChildren().add(ok);
                return;
            }
            summaryBadge.setText(report.errorCount() + " error(s), " + report.warningCount() + " warning(s)");
            for (Issue issue : report.issues()) {
                VBox card = new VBox(6);
                card.getStyleClass().add("doctor-issue-card");

                Label sev = new Label(issue.severity() == Severity.ERROR ? "ERROR" : "WARN");
                sev.getStyleClass().add(issue.severity() == Severity.ERROR
                        ? "doctor-badge-error"
                        : "doctor-badge-warning");
                Label title = new Label(issue.title());
                title.getStyleClass().add("settings-field-label");
                HBox topRow = new HBox(8, sev, title);
                topRow.setAlignment(Pos.CENTER_LEFT);
                card.getChildren().add(topRow);

                if (!issue.detail().isBlank()) {
                    Label detail = new Label(issue.detail());
                    detail.getStyleClass().add("settings-page-hint");
                    detail.setWrapText(true);
                    card.getChildren().add(detail);
                }
                if (!issue.variableName().isBlank()) {
                    boolean secret = issue.category() == Category.AUTH_SECRET;
                    TextField field = secret ? new PasswordField() : new TextField();
                    field.getStyleClass().add("mock-field");
                    field.setPromptText(secret
                            ? "Enter secret value (saved locally in .apiro state)"
                            : (Category.BASE_URL == issue.category() ? "http://localhost:8080" : "Enter value for " + issue.variableName()));
                    HBox.setHgrow(field, Priority.ALWAYS);
                    fixFields.add(new FixField(issue.variableName(), secret, field));
                    card.getChildren().add(field);
                } else if (issue.category() == Category.MOCK_SHADOW && openMocks != null) {
                    Button goMocks = new Button("Open Mocks");
                    goMocks.getStyleClass().add("link-button");
                    goMocks.setOnAction(event -> {
                        SettingsModal modal = SettingsModal.current();
                        if (modal != null) {
                            modal.close();
                        }
                        openMocks.run();
                    });
                    card.getChildren().add(goMocks);
                }
                if (!issue.suggestedCommand().isBlank()) {
                    Label cli = new Label("CLI: " + issue.suggestedCommand());
                    cli.getStyleClass().add("muted");
                    cli.setWrapText(true);
                    card.getChildren().add(cli);
                }
                issuesBox.getChildren().add(card);
            }
        };

        recheckButton.setOnAction(event -> render.run());
        render.run();

        Region summarySpacer = new Region();
        HBox.setHgrow(summarySpacer, Priority.ALWAYS);
        HBox summaryRow = new HBox(10, summaryBadge, summarySpacer, recheckButton);
        summaryRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(12, summaryRow, subtitle, scroll);
        body.getStyleClass().add("settings-content");
        VBox.setVgrow(body, Priority.ALWAYS);

        VBox shell = new VBox(header, body);
        shell.getStyleClass().add("settings-shell");
        shell.setPrefWidth(660);
        shell.setMaxWidth(720);
        shell.setPrefHeight(520);

        SettingsModal.create(
                owner instanceof Stage stage ? stage : null,
                List.of(DoctorDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                        DoctorDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                        DoctorDialog.class.getResource(STYLESHEET).toExternalForm()),
                shell,
                "Apply Fixes",
                () -> applyFixes(openProject, envId, fixFields, status, render),
                "Close")
                .show();
    }

    private static HBox buildHeader(Label subtitleLabel) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", "icon-tune");
        Label title = new Label("Project Doctor");
        title.getStyleClass().add("settings-header-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = new Button();
        close.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        close.setGraphic(closeIcon);
        close.setTooltip(new Tooltip("Close (Esc)"));
        close.setFocusTraversable(false);
        close.setOnAction(event -> {
            SettingsModal modal = SettingsModal.current();
            if (modal != null) {
                modal.close();
            }
        });
        HBox header = new HBox(8, icon, title, subtitleLabel, spacer, close);
        header.getStyleClass().add("settings-header");
        header.setAlignment(Pos.CENTER_LEFT);
        double[] dragOffset = new double[2];
        header.setOnMousePressed(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                dragOffset[0] = event.getScreenX() - window.getX();
                dragOffset[1] = event.getScreenY() - window.getY();
            }
        });
        header.setOnMouseDragged(event -> {
            Window window = header.getScene() == null ? null : header.getScene().getWindow();
            if (window != null) {
                window.setX(event.getScreenX() - dragOffset[0]);
                window.setY(event.getScreenY() - dragOffset[1]);
            }
        });
        return header;
    }

    private static void applyFixes(OpenProject openProject, String envId, List<FixField> fixFields,
                                   AppStatus status, Runnable rerender) {
        Map<String, FixField> entered = new LinkedHashMap<>();
        for (FixField field : fixFields) {
            String value = field.input().getText() == null ? "" : field.input().getText().trim();
            if (!value.isEmpty()) {
                entered.put(field.variableName(), field);
            }
        }
        if (entered.isEmpty()) {
            SettingsModal modal = SettingsModal.current();
            if (modal != null) {
                modal.close();
            }
            return;
        }
        openProject.updateProject(project -> applyVariables(project, envId, entered));
        try {
            openProject.save();
        } catch (IOException ignored) {
        }
        if (status != null) {
            status.show("Applied " + entered.size() + (entered.size() == 1 ? " fix" : " fixes"));
        }
        rerender.run();
        ProjectDoctor.Report updated = ProjectDoctor.diagnose(openProject.project(), openProject.localState(), envId);
        if (updated.isHealthy() && updated.warningCount() == 0) {
            SettingsModal modal = SettingsModal.current();
            if (modal != null) {
                modal.close();
            }
        }
    }

    private static Project applyVariables(Project project, String envId, Map<String, FixField> fixes) {
        if (envId != null && !envId.isBlank() && project.findEnvironment(envId).isPresent()) {
            List<Environment> nextEnvs = new ArrayList<>();
            for (Environment env : project.environments()) {
                if (env.id().equals(envId)) {
                    nextEnvs.add(env.withVariables(upsertVariables(env.variables(), fixes)));
                } else {
                    nextEnvs.add(env);
                }
            }
            return project.withEnvironments(nextEnvs);
        }
        return project.withVariables(upsertVariables(project.variables(), fixes));
    }

    private static List<Variable> upsertVariables(List<Variable> existing, Map<String, FixField> fixes) {
        Map<String, Variable> byKey = new LinkedHashMap<>();
        for (Variable v : existing) {
            byKey.put(v.key(), v);
        }
        for (FixField fix : fixes.values()) {
            String val = fix.input().getText().trim();
            Variable current = byKey.get(fix.variableName());
            boolean secret = fix.secret() || (current != null && current.secret());
            byKey.put(fix.variableName(), new Variable(fix.variableName(), val, true, secret));
        }
        return List.copyOf(byKey.values());
    }
}
