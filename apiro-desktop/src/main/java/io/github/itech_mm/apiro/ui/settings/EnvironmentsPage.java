package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.ui.component.EnvironmentEditorView;

public final class EnvironmentsPage {

    private final ProjectDraft draft;

    private final EnvironmentEditorView editor;

    public EnvironmentsPage(ProjectDraft draft, EnvironmentEditorView editor) {
        this.draft = draft;
        this.editor = editor;
        editor.setEnvironments(draft.getEnvironments());
    }

    public SettingsPage page() {
        return new SettingsPage("Environments", editor.getRoot(),
                () -> draft.setEnvironments(editor.getEnvironments()));
    }
}