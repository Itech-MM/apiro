package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.session.ProjectSession;
import java.io.IOException;
import java.util.List;
import javafx.stage.Stage;
import javafx.stage.Window;

final class SettingsSave {

    private SettingsSave() {
    }

    static void run(Window owner, ProjectSession session, List<SettingsPage> pages, SettingsShell shell,
            Runnable apply) {
        for (SettingsPage page : pages) {
            if (!page.problem().get().isEmpty()) {
                shell.select(page);
                return;
            }
        }
        pages.forEach(page -> page.commit().run());
        apply.run();
        try {
            session.saveProject();
        } catch (IOException e) {
            closeCurrent();
            showSaveError(owner, e);
            return;
        }
        closeCurrent();
    }

    private static void showSaveError(Window owner, IOException error) {
        String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Settings applied, file not saved")
                .message("The settings are applied in the open project, but writing the file failed: " + detail
                        + ". Press Ctrl+S to try again.")
                .addOwner(owner instanceof Stage stage ? stage : null).addButton("OK", null).build().showAsync();
    }

    private static void closeCurrent() {
        SettingsModal dialog = SettingsModal.current();
        if (dialog != null) {
            dialog.close();
        }
    }
}
