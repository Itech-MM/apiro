package io.github.itech_mm.apiro.ui.settings;

import java.util.List;

import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.ui.component.EnvironmentEditorView;
import io.github.itech_mm.apiro.ui.component.KeyValueTableView;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class ProjectSettingsDialog {

	private static final String APP_STYLESHEET = "/static/css/app.css";

	private static final String STYLESHEET = "/static/css/settings.css";

	private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";

	private ProjectSettingsDialog() {
	}

	public static void open(Window owner, ProjectSession session, FxProvider<AuthEditorView> authEditors,
			FxProvider<KeyValueTableView> tables, FxProvider<EnvironmentEditorView> environmentEditors) {
		open(owner, session, authEditors, tables, environmentEditors, null);
	}

	public static void open(Window owner, ProjectSession session, FxProvider<AuthEditorView> authEditors,
			FxProvider<KeyValueTableView> tables, FxProvider<EnvironmentEditorView> environmentEditors,
			RequestSettings defaultSettings) {
		Project project = session.project();
		if (project == null) {
			return;
		}
		ProjectDraft draft = new ProjectDraft(project);
		OverviewPage overview = new OverviewPage(draft, session.fileProperty().get());
		AuthorizationPage authorization = new AuthorizationPage(draft, authEditors.create());
		HeadersPage headers = new HeadersPage(draft, tables.create());
		VariablesPage variables = new VariablesPage(draft, tables.create());
		EnvironmentsPage environments = new EnvironmentsPage(draft, environmentEditors.create());
		List<SettingsPage> pages = List.of(overview.page(), authorization.page(), headers.page(), variables.page(),
				environments.page(), new RequestDefaultsPage(draft, defaultSettings).page());
		String projectName = project.name() == null || project.name().isBlank() ? "Untitled" : project.name();
		SettingsShell shell = new SettingsShell("Project Settings", projectName, pages);
		SettingsModal.create(owner instanceof Stage stage ? stage : null,
				List.of(ProjectSettingsDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
						ProjectSettingsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
						ProjectSettingsDialog.class.getResource(STYLESHEET).toExternalForm()),
				shell, "Save", () -> SettingsSave.run(owner, session, pages, shell,
						() -> session.updateProject(draft::applyTo)),
				"Cancel").show();
	}
}
