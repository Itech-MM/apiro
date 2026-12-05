package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.ui.component.ComputedVariablesView;
import io.github.itech_mm.apiro.ui.component.PrerequisitesView;
import java.util.Map;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

public final class BeforeSendPage {

    private final FolderDraft draft;

    private final ComputedVariablesView view = new ComputedVariablesView();

    private final PrerequisitesView first = new PrerequisitesView();

    private final VBox root;

    public BeforeSendPage(FolderDraft draft, Map<String, String> choices) {
        this.draft = draft;
        view.setPreviewVisible(false);
        view.setItems(draft.getComputed());
        first.setChoices(choices);
        first.setItems(draft.getPrerequisites());
        Label hint = new Label("Values generated before each request in this folder is sent, on top of the project "
                + "rows. A row with the same name as a project row replaces it, and a request row replaces it "
                + "again. Reference one as ${name}. To see the values, open a request in this folder and use "
                + "Preview values in Quick settings.");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-page-hint");
        ScrollPane scroll = new ScrollPane(new VBox(16, first.getRoot(), view.getRoot()));
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        root = new VBox(12, hint, scroll);
    }

    public SettingsPage page() {
        return new SettingsPage("Before send", root, this::commit);
    }

    private void commit() {
        draft.setComputed(view.getItems());
        draft.setPrerequisites(first.getItems());
    }
}
