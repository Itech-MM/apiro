package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.prerequisite.Prerequisites;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.ui.component.KeyValueTableView;
import java.util.List;
import java.util.Optional;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class FolderSettingsDialog {

    private static final String APP_STYLESHEET = "/static/css/app.css";

    private static final String STYLESHEET = "/static/css/settings.css";

    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";

    private static final String SECTION = "FOLDER";

    private static final String AUTH_HINT = "Used by every request in this folder that is set to Inherit. Choose "
            + "Inherit to use the authorization of the project or of the folder above. Values are saved in the "
            + "project file as typed, so use a variable such as ${token} for secrets.";

    private static final String HEADERS_HINT = "Sent with every request in this folder, on top of the project "
            + "headers. A folder header replaces a header with the same name from above, a request can replace "
            + "it again, and a disabled row switches that name off.";

    private static final String VARIABLES_HINT = "Available to every request in this folder. They win over "
            + "variables with the same name in the selected environment and in the project, and a variable in an "
            + "inner folder wins over this one. If a name appears twice here, the first enabled row is used. "
            + "Reference one as ${name}. Values are saved in the project file as typed, so keep secrets in an "
            + "environment variable marked secret.";

    private FolderSettingsDialog() {
    }

    public static void open(Window owner, ProjectSession session, String folderId,
            FxProvider<AuthEditorView> authEditors, FxProvider<KeyValueTableView> tables) {
        Project project = session.project();
        Optional<Folder> found = project == null ? Optional.empty() : project.findItem(folderId)
                .filter(Folder.class::isInstance).map(Folder.class::cast);
        if (found.isEmpty()) {
            return;
        }
        Folder folder = found.get();
        FolderDraft draft = new FolderDraft(folder);
        List<SettingsPage> pages = List.of(
                new VariablesPage(draft, tables.create(), VARIABLES_HINT).page(),
                new HeadersPage(draft, tables.create(), HEADERS_HINT).page(),
                new AuthorizationPage(draft, authEditors.create(), true, AUTH_HINT).page(),
                new BeforeSendPage(draft, Prerequisites.choices(project)).page());
        String name = folder.name().isBlank() ? "Untitled" : folder.name();
        SettingsShell shell = new SettingsShell("Folder Settings", name, SECTION, pages);
        SettingsModal.create(owner instanceof Stage stage ? stage : null,
                List.of(FolderSettingsDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                        FolderSettingsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                        FolderSettingsDialog.class.getResource(STYLESHEET).toExternalForm()),
                shell, "Save", () -> SettingsSave.run(owner, session, pages, shell,
                        () -> session.updateProject(current -> apply(current, folderId, draft))),
                "Cancel").show();
    }

    private static Project apply(Project current, String folderId, FolderDraft draft) {
        return current.findItem(folderId).filter(Folder.class::isInstance).map(Folder.class::cast)
                .map(latest -> ProjectTree.withFolder(current, draft.applyTo(latest))).orElse(current);
    }
}
