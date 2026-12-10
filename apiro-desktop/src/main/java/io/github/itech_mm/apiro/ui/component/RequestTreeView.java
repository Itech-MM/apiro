package io.github.itech_mm.apiro.ui.component;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.core.annotations.methods.PreDestroy;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxComponent;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.annotations.components.Root;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_framework.java_fx.ui.dialog.ModalDialog;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestRunService;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.session.ProjectSlot;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.OpenRequests;
import io.github.itech_mm.apiro.ui.WorkspaceViewState;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.page.mocks.MocksDraft;
import io.github.itech_mm.apiro.ui.settings.ImportManifestDialog;
import io.github.itech_mm.apiro.ui.settings.FolderSettingsDialog;
import io.github.itech_mm.apiro.ui.settings.ProjectSettingsDialog;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

@FxComponent("/views/components/request-tree.fxml")
public class RequestTreeView {

    private static final String DANGER_BUTTON = "alert-danger-button";

    private static final String CLOSE_BUTTON = "dialog-close-button";

    private static final String DIALOG_STYLESHEET = RequestTreeView.class.getResource("/static/css/dialog.css")
            .toExternalForm();

    private static final KeyCodeCombination DUPLICATE_KEYS = new KeyCodeCombination(KeyCode.D,
            KeyCombination.SHORTCUT_DOWN);

    private enum Zone {
        NONE, BEFORE, AFTER, INTO
    }

    private record Drop(String parentId, String anchorId, boolean after, Zone zone) {
    }

    @FXML
    @Root
    private VBox root;

    @FXML
    private Label panelTitleLabel;

    @FXML
    private Button addRequestButton;

    @FXML
    private Button addFolderButton;

    @FXML
    private Button collapseAllButton;

    @FXML
    private TreeView<ProjectItem> requestTree;

    @Use
    private ProjectSession session;

    @Use
    private OpenRequests openRequests;

    @Use
    private AppCommands commands;

    @Use
    private AppStatus status;

    @Use
    private WorkspaceViewState viewState;

    @Use
    private AppSettings appSettings;

    @Use
    private RequestRunService runService;

    @Use
    private Navigation navigation;

    @Use
    private MocksDraft mocksDraft;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<AuthEditorView> authEditors;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<KeyValueTableView> keyValueTables;

    @FxUse(scope = FxScope.PROTOTYPE)
    private FxProvider<EnvironmentEditorView> environmentEditors;

    private final Subscriptions subscriptions = new Subscriptions();
    private final Runnable newRequestCommand = this::onAddRequest;
    private final Runnable newFolderCommand = this::onAddFolder;
    private final Runnable collapseAllCommand = this::onCollapseAll;

    private boolean rebuilding;
    private boolean syncingSelection;
    private Object owner;

    private String draggedId;

    @OnInit
    private void init() {
        addRequestButton.setTooltip(new Tooltip("New request"));
        addFolderButton.setTooltip(new Tooltip("New folder"));
        collapseAllButton.setTooltip(new Tooltip("Collapse all"));
        setupRequestTree();
    }

    public void connect(Object next) {
        if (owner != null) {
            release();
        }
        owner = next;
        watchSelection();
        subscriptions.on(session.treeVersionProperty(), (obs, oldValue, newValue) -> rebuild());
        subscriptions.on(session.projectProperty(), (obs, oldValue, newValue) -> refreshValues(newValue));
        subscriptions.on(viewState.revealItemIdProperty(), (obs, oldValue, newValue) -> revealItem(newValue));
        commands.register(Command.NEW_REQUEST, newRequestCommand);
        commands.register(Command.NEW_FOLDER, newFolderCommand);
        commands.register(Command.COLLAPSE_ALL, collapseAllCommand);
        rebuild();
        revealItem(viewState.revealItemIdProperty().get());
    }

    public void disconnect(Object previous) {
        if (owner == null || owner != previous) {
            return;
        }
        release();
        owner = null;
    }

    private void release() {
        subscriptions.close();
        commands.unregister(Command.NEW_REQUEST, newRequestCommand);
        commands.unregister(Command.NEW_FOLDER, newFolderCommand);
        commands.unregister(Command.COLLAPSE_ALL, collapseAllCommand);
    }

    @PreDestroy
    private void destroy() {
        release();
        owner = null;
        requestTree.setRoot(null);
    }

    public VBox getRoot() {
        return root;
    }

    private void setupRequestTree() {
        requestTree.setShowRoot(false);
        requestTree.setCellFactory(tree -> new RequestTreeCell());
        requestTree.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
            if (rebuilding) {
                return;
            }
            boolean request = newValue != null
                    && (newValue.getValue() instanceof RequestItem || newValue.getValue() instanceof ScenarioItem);
            String projectId = projectIdOf(newValue);
            syncingSelection = true;
            try {
                if (projectId.isEmpty()) {
                    session.selectedRequestIdProperty().set("");
                } else if (request) {
                    session.selectRequest(projectId, openedIdOf(projectId));
                } else {
                    session.selectRequest(projectId, "");
                }
            } finally {
                syncingSelection = false;
            }
        });
        requestTree.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                openItem(requestTree.getSelectionModel().getSelectedItem());
            }
        });
        requestTree.setOnKeyPressed(event -> {
            TreeItem<ProjectItem> node = requestTree.getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER) {
                openItem(node);
                event.consume();
            } else if (event.getCode() == KeyCode.F2) {
                renameItem(node);
                event.consume();
            } else if (event.getCode() == KeyCode.DELETE) {
                deleteItem(node);
                event.consume();
            } else if (DUPLICATE_KEYS.match(event)) {
                duplicateItem(node);
                event.consume();
            }
        });
    }

    private void watchSelection() {
        subscriptions.on(session.selectedRequestIdProperty(), (obs, oldId, newId) -> {
            if (syncingSelection || rebuilding) {
                return;
            }
            if (newId == null || newId.isEmpty()) {
                requestTree.getSelectionModel().clearSelection();
            } else {
                select(newId);
            }
        });
    }

    private String openedIdOf(String projectId) {
        for (OpenProject open : session.projects()) {
            if (open.id().equals(projectId)) {
                return open.selectedRequestIdProperty().get();
            }
        }
        return "";
    }

    private void openItem(TreeItem<ProjectItem> node) {
        if (node == null || !(node.getValue() instanceof RequestItem || node.getValue() instanceof ScenarioItem)) {
            return;
        }
        String projectId = projectIdOf(node);
        if (!projectId.isEmpty()) {
            session.selectRequest(projectId, node.getValue().id());
        }
    }

    private void rebuild() {
        String selectedId = session.selectedRequestIdProperty().get();
        Set<String> expanded = expandedIds();
        TreeItem<ProjectItem> restored = null;
        rebuilding = true;
        try {
            TreeItem<ProjectItem> root = new TreeItem<>();
            for (OpenProject open : session.projects()) {
                root.getChildren().add(buildTree(open.project(), expanded));
            }
            requestTree.setRoot(root);
            root.addEventHandler(TreeItem.<ProjectItem>branchExpandedEvent(), event -> track(event.getTreeItem(), true));
            root.addEventHandler(TreeItem.<ProjectItem>branchCollapsedEvent(), event -> track(event.getTreeItem(), false));
            if (!selectedId.isEmpty()) {
                restored = find(root, selectedId);
            }
            if (restored != null) {
                for (TreeItem<ProjectItem> parent = restored.getParent(); parent != null; parent = parent.getParent()) {
                    parent.setExpanded(true);
                }
                requestTree.getSelectionModel().select(restored);
            }
        } finally {
            rebuilding = false;
        }
        if (restored == null) {
            session.selectedRequestIdProperty().set("");
        } else {
            reveal(restored);
        }
    }

    private void refreshValues(Project project) {
        TreeItem<ProjectItem> root = requestTree.getRoot();
        if (project == null || root == null) {
            return;
        }
        for (TreeItem<ProjectItem> node : root.getChildren()) {
            if (node.getValue() != null && node.getValue().id().equals(project.id())) {
                refresh(node, project);
            }
        }
    }

    private void refresh(TreeItem<ProjectItem> node, Project project) {
        ProjectItem value = node.getValue();
        if (value instanceof RequestItem) {
            project.findItem(value.id()).filter(found -> !found.equals(value)).ifPresent(node::setValue);
        }
        node.getChildren().forEach(child -> refresh(child, project));
    }

    private void track(TreeItem<ProjectItem> node, boolean expanded) {
        if (node != null && node.getValue() instanceof Folder folder) {
            viewState.setExpanded(folder.id(), expanded);
        }
    }

    private Set<String> expandedIds() {
        Set<String> ids = new HashSet<>(viewState.expandedNodes());
        TreeItem<ProjectItem> root = requestTree.getRoot();
        if (root != null) {
            root.getChildren().forEach(child -> collectExpanded(child, ids));
        }
        return ids;
    }

    private void collectExpanded(TreeItem<ProjectItem> node, Set<String> ids) {
        if (node.getValue() instanceof Folder && node.isExpanded()) {
            ids.add(node.getValue().id());
        }
        node.getChildren().forEach(child -> collectExpanded(child, ids));
    }

    private TreeItem<ProjectItem> buildTree(Project project, Set<String> expanded) {
        Folder value = new Folder(project.id(), project.name(), null, null, null, null, project.items());
        TreeItem<ProjectItem> root = new TreeItem<>(value);
        root.setExpanded(expanded.contains(project.id()));
        project.items().forEach(item -> root.getChildren().add(node(item, expanded)));
        return root;
    }

    private TreeItem<ProjectItem> node(ProjectItem item, Set<String> expanded) {
        TreeItem<ProjectItem> node = new TreeItem<>(item);
        if (item instanceof Folder folder) {
            node.setExpanded(expanded.contains(folder.id()));
            folder.items().forEach(child -> node.getChildren().add(node(child, expanded)));
        }
        return node;
    }

    private TreeItem<ProjectItem> find(TreeItem<ProjectItem> node, String id) {
        if (node.getValue() != null && node.getValue().id().equals(id)) {
            return node;
        }
        for (TreeItem<ProjectItem> child : node.getChildren()) {
            TreeItem<ProjectItem> found = find(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private void select(String id) {
        TreeItem<ProjectItem> root = requestTree.getRoot();
        TreeItem<ProjectItem> item = root == null ? null : find(root, id);
        if (item == null) {
            return;
        }
        for (TreeItem<ProjectItem> parent = item.getParent(); parent != null; parent = parent.getParent()) {
            parent.setExpanded(true);
        }
        requestTree.getSelectionModel().select(item);
        reveal(item);
    }

    private void revealItem(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        TreeItem<ProjectItem> root = requestTree.getRoot();
        TreeItem<ProjectItem> item = root == null ? null : find(root, id);
        if (item == null) {
            return;
        }
        viewState.revealItemIdProperty().set("");
        for (TreeItem<ProjectItem> parent = item.getParent(); parent != null; parent = parent.getParent()) {
            parent.setExpanded(true);
        }
        if (item.getValue() instanceof Folder) {
            item.setExpanded(true);
        }
        syncingSelection = true;
        try {
            requestTree.getSelectionModel().select(item);
        } finally {
            syncingSelection = false;
        }
        reveal(item);
    }

    private void reveal(TreeItem<ProjectItem> item) {
        int row = requestTree.getRow(item);
        if (row >= 0) {
            Platform.runLater(() -> requestTree.scrollTo(Math.max(0, row - 2)));
        }
    }

    private boolean isRoot(TreeItem<ProjectItem> node) {
        return node == null || node == requestTree.getRoot() || node.getParent() == requestTree.getRoot();
    }

    private String projectIdOf(TreeItem<ProjectItem> node) {
        TreeItem<ProjectItem> current = node;
        while (current != null && current.getParent() != null && current.getParent() != requestTree.getRoot()) {
            current = current.getParent();
        }
        if (current == null || current.getParent() == null || current.getValue() == null) {
            return "";
        }
        return current.getValue().id();
    }

    private void activateOwner(TreeItem<ProjectItem> node) {
        String projectId = projectIdOf(node);
        if (!projectId.isEmpty()) {
            session.activateProject(projectId);
        }
    }

    private TreeItem<ProjectItem> targetNode() {
        TreeItem<ProjectItem> selected = requestTree.getSelectionModel().getSelectedItem();
        if (selected != null) {
            return selected;
        }
        TreeItem<ProjectItem> root = requestTree.getRoot();
        Project active = session.project();
        if (root == null || active == null) {
            return null;
        }
        return find(root, active.id());
    }

    private String folderFor(TreeItem<ProjectItem> node) {
        if (isRoot(node)) {
            return "";
        }
        ProjectItem value = node.getValue();
        if (value instanceof Folder) {
            return value.id();
        }
        return ProjectTree.parentOf(session.project(), value.id()).orElse("");
    }

    private Stage owner() {
        return root.getScene() != null && root.getScene().getWindow() instanceof Stage stage ? stage : null;
    }

    private Optional<String> ask(String title, String label, String initial) {
        Label heading = new Label(title);
        heading.getStyleClass().add("alert-title");
        Label caption = new Label(label);
        caption.getStyleClass().add("alert-message");
        TextField field = new TextField(initial);
        field.setPrefColumnCount(26);

        String[] answer = new String[1];
        Runnable accept = () -> {
            String text = field.getText() == null ? "" : field.getText().trim();
            if (text.isEmpty()) {
                return;
            }
            answer[0] = text;
            ModalDialog current = ModalDialog.getCurrentDialog();
            if (current != null) {
                current.close();
            }
        };
        field.setOnAction(event -> accept.run());
        Platform.runLater(() -> {
            field.requestFocus();
            field.selectAll();
        });

        ModalDialog.builder().addOwner(owner())
                .stylesheets(RequestTreeView.class.getResource("/static/css/app.css").toExternalForm(),
                        RequestTreeView.class.getResource("/static/css/dialog.css").toExternalForm())
                .addContent(new VBox(8, heading, caption, field)).addActionButton("OK", accept).addCloseButton("Cancel")
                .build().show();
        return Optional.ofNullable(answer[0]);
    }

    private void addRequest(TreeItem<ProjectItem> target) {
        if (placeholderOf(target) != null) {
            status.show("That project is not loaded");
            return;
        }
        if (!session.isOpen()) {
            status.show("Open or create a project first");
            return;
        }
        ask("New request", "Name", "new-request").ifPresent(name -> {
            RequestItem created = RequestItem.of(name, HttpMethod.GET, "");
            activateOwner(target);
            session.addItem(folderFor(target), created);
            select(created.id());
        });
    }

    private void importFromCurl(TreeItem<ProjectItem> target) {
        if (target == null || placeholderOf(target) != null) {
            status.show("That project is not loaded");
            return;
        }
        if (!session.isOpen()) {
            status.show("Open or create a project first");
            return;
        }
        CurlImportDialog.open(owner()).ifPresent(created -> {
            activateOwner(target);
            session.addItem(folderFor(target), created);
            select(created.id());
            status.show("Imported request '" + created.name() + "' from cURL");
        });
    }

    private void copyCurlItem(TreeItem<ProjectItem> node) {
        if (node == null || isRoot(node) || !(node.getValue() instanceof RequestItem request)) {
            return;
        }
        activateOwner(node);
        OpenProject target = session.activeProperty().get();
        if (target == null) {
            return;
        }
        String envId = target.environmentIdProperty().get();
        RequestSettings defaultSettings = appSettings == null ? null : appSettings.defaultRequestSettings();
        try {
            CurlCopyHelper.copyToClipboard(target.project(), envId, target.capturedLayer(envId), request.id(),
                    defaultSettings);
            status.show("Copied cURL (secrets masked)");
        } catch (RuntimeException error) {
            status.show("Could not build cURL: " + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private void addScenario(TreeItem<ProjectItem> target) {
        if (placeholderOf(target) != null) {
            status.show("That project is not loaded");
            return;
        }
        if (!session.isOpen()) {
            status.show("Open or create a project first");
            return;
        }
        ask("New scenario", "Name", "new-scenario").ifPresent(name -> {
            ScenarioItem created = ScenarioItem.of(name);
            activateOwner(target);
            session.addItem(folderFor(target), created);
            select(created.id());
        });
    }

    private void addFolder(TreeItem<ProjectItem> target) {
        if (!session.isOpen()) {
            status.show("Open or create a project first");
            return;
        }
        ask("New folder", "Name", "new-folder").ifPresent(name -> {
            Folder created = Folder.of(name, List.of());
            activateOwner(target);
            session.addItem(folderFor(target), created);
            select(created.id());
        });
    }

    private void importFromManifest(TreeItem<ProjectItem> node) {
        activateOwner(node);
        ImportManifestDialog.open(root.getScene().getWindow(), session, openRequests, status::show);
    }

    private void openProjectSettings(TreeItem<ProjectItem> node) {
        activateOwner(node);
        ProjectSettingsDialog.open(root.getScene().getWindow(), session, authEditors, keyValueTables,
                environmentEditors, appSettings == null ? null : appSettings.defaultRequestSettings());
    }

    private void openFolderSettings(TreeItem<ProjectItem> node) {
        if (isRoot(node) || !(node.getValue() instanceof Folder folder)) {
            return;
        }
        activateOwner(node);
        FolderSettingsDialog.open(root.getScene().getWindow(), session, folder.id(), authEditors, keyValueTables);
    }

    private void renameItem(TreeItem<ProjectItem> node) {
        if (isRoot(node)) {
            return;
        }
        ProjectItem item = node.getValue();
        ask("Rename", "Name", item.name()).ifPresent(name -> {
            activateOwner(node);
            session.rename(item.id(), name);
        });
    }

    private void duplicateItem(TreeItem<ProjectItem> node) {
        if (isRoot(node)) {
            return;
        }
        activateOwner(node);
        session.duplicate(node.getValue().id()).ifPresent(this::select);
    }

    private void mockRequestItem(TreeItem<ProjectItem> node) {
        if (node == null || isRoot(node) || !(node.getValue() instanceof RequestItem request)) {
            return;
        }
        activateOwner(node);
        OpenProject target = session.activeProperty().get();
        if (target == null) {
            return;
        }
        ExchangeResult lastResult = runService.lastResult(request.id())
                .map(RequestRunService.Result::outcome)
                .filter(SendOutcome.Done.class::isInstance)
                .map(outcome -> ((SendOutcome.Done) outcome).result())
                .orElse(null);
        MockRule.Source source = lastResult != null ? MockRule.Source.CAPTURED : MockRule.Source.MANUAL;
        MockSaveHelper.saveFromRequest(target, request, lastResult, source, "Created mock rule: ",
                mocksDraft, navigation, status, owner());
    }

    private void deleteItem(TreeItem<ProjectItem> node) {
        if (isRoot(node)) {
            return;
        }
        ProjectItem item = node.getValue();
        int count = ProjectTree.requestCount(item);
        String message = item instanceof Folder
                ? "Delete folder \"" + item.name() + "\" and " + count + (count == 1 ? " request" : " requests")
                        + " inside it?"
                : item instanceof ScenarioItem ? "Delete scenario \"" + item.name() + "\"?"
                        : "Delete request \"" + item.name() + "\"?";
        AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Delete").message(message).addOwner(owner())
                .addButton("Delete", () -> {
                    activateOwner(node);
                    session.delete(item.id());
                }).addButton("Cancel", null).build().showAsync();
    }

    private Drop dropFor(TreeItem<ProjectItem> node, double y, double height) {
        if (node == null || node.getValue() == null) {
            return null;
        }
        if (session.project() == null || !projectIdOf(node).equals(session.project().id())) {
            return null;
        }
        if (isRoot(node)) {
            return new Drop("", "", false, Zone.INTO);
        }
        ProjectItem item = node.getValue();
        double ratio = height <= 0 ? 0.5 : y / height;
        String parent = ProjectTree.parentOf(session.project(), item.id()).orElse("");
        if (item instanceof Folder) {
            if (ratio < 0.25) {
                return new Drop(parent, item.id(), false, Zone.BEFORE);
            }
            if (ratio > 0.75) {
                return new Drop(parent, item.id(), true, Zone.AFTER);
            }
            return new Drop(item.id(), "", false, Zone.INTO);
        }
        return ratio < 0.5 ? new Drop(parent, item.id(), false, Zone.BEFORE)
                : new Drop(parent, item.id(), true, Zone.AFTER);
    }

    private boolean acceptable(Drop drop) {
        return drop != null && draggedId != null
                && ProjectTree.isValidMove(session.project(), draggedId, drop.parentId(), drop.anchorId());
    }

    private void collapse(TreeItem<ProjectItem> item) {
        item.setExpanded(false);
        item.getChildren().forEach(this::collapse);
    }

    @FXML
    private void onAddRequest() {
        addRequest(targetNode());
    }

    @FXML
    private void onAddFolder() {
        addFolder(targetNode());
    }

    @FXML
    private void onCollapseAll() {
        TreeItem<ProjectItem> root = requestTree.getRoot();
        if (root != null) {
            root.getChildren().forEach(this::collapse);
        }
    }

    private ProjectSlot placeholderOf(TreeItem<ProjectItem> node) {
        if (node == null || node.getValue() == null || node.getParent() != requestTree.getRoot()) {
            return null;
        }
        return session.slotFor(node.getValue().id()).filter(slot -> slot.state() != ProjectSlot.State.READY)
                .orElse(null);
    }

    private void deleteProject(TreeItem<ProjectItem> node) {
        if (!isRoot(node) || placeholderOf(node) != null) {
            return;
        }
        Optional<ProjectSlot> found = session.slotFor(projectIdOf(node));
        if (found.isEmpty()) {
            return;
        }
        ProjectSlot slot = found.get();
        String message = "What should happen to \"" + slot.name() + "\"?\n\n"
                + "Remove from workspace closes the project and keeps its file on disk. Unsaved edits in its open "
                + "requests are discarded.\n\n"
                + "Delete from disk permanently deletes the project file and its local data.\n\n" + slot.file();
        AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Delete project").message(message)
                .addOwner(owner()).stylesheets(DIALOG_STYLESHEET)
                .addButton("Remove from workspace", () -> {
                    session.closeProject(slot.id());
                    status.show("Removed " + slot.name() + " from workspace");
                }).addButton("Delete from disk", DANGER_BUTTON, () -> Platform.runLater(() -> confirmDeleteFromDisk(slot)))
                .addButton("Cancel", CLOSE_BUTTON, null).build().showAsync();
    }

    private void confirmDeleteFromDisk(ProjectSlot slot) {
        String message = "Permanently delete \"" + slot.name() + "\" from disk?\n\n"
                + "The project file and the local data stored next to it in the .apiro folder are deleted. "
                + "This cannot be undone.\n\n" + slot.file();
        AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Delete from disk").message(message)
                .addOwner(owner()).stylesheets(DIALOG_STYLESHEET).addButton("Delete permanently", DANGER_BUTTON, () -> {
                    try {
                        session.deleteFromDisk(slot.id());
                        status.show("Deleted " + slot.name() + " from disk");
                    } catch (IOException e) {
                        status.show("Could not delete project: " + e.getMessage());
                        Platform.runLater(() -> showDeleteError(slot, e));
                    }
                }).addButton("Cancel", CLOSE_BUTTON, null).build().showAsync();
    }

    private void showDeleteError(ProjectSlot slot, IOException error) {
        String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Could not delete project")
                .message("\"" + slot.name() + "\" was not deleted and stays open: " + detail).addOwner(owner())
                .addButton("OK", null).build().showAsync();
    }

    private void removePlaceholder(TreeItem<ProjectItem> node) {
        ProjectSlot slot = placeholderOf(node);
        if (slot == null) {
            return;
        }
        String message = "Remove \"" + slot.name() + "\" from the workspace? The project file is not deleted:\n"
                + slot.file();
        AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Remove project").message(message)
                .addOwner(owner()).addButton("Remove", () -> session.removePlaceholder(slot.id()))
                .addButton("Cancel", null).build().showAsync();
    }

    private final class RequestTreeCell extends TreeCell<ProjectItem> {

        private final ContextMenu menu = new ContextMenu();
        private final MenuItem newRequest = new MenuItem("New request");
        private final MenuItem importCurl = new MenuItem("Import from cURL...");
        private final MenuItem newScenario = new MenuItem("New scenario");
        private final MenuItem newFolder = new MenuItem("New folder");
        private final SeparatorMenuItem separator = new SeparatorMenuItem();
        private final MenuItem rename = new MenuItem("Rename");
        private final MenuItem duplicate = new MenuItem("Duplicate");
        private final MenuItem copyCurl = new MenuItem("Copy as cURL");
        private final MenuItem mockRequest = new MenuItem("Mock this request");
        private final MenuItem delete = new MenuItem("Delete");
        private final MenuItem removeFromWorkspace = new MenuItem("Remove project from workspace");

        private final SeparatorMenuItem settingsSeparator = new SeparatorMenuItem();
        private final MenuItem importEndpoints = new MenuItem("Import endpoints...");
        private final MenuItem projectSettings = new MenuItem("Project settings");
        private final MenuItem folderSettings = new MenuItem("Folder settings");
        private final SeparatorMenuItem deleteSeparator = new SeparatorMenuItem();
        private final MenuItem deleteProject = new MenuItem("Delete project...");
        private final Label tagGraphic = new Label();
        private final Region folderIcon = new Region();
        private final Region folderBadge = new Region();
        private final StackPane folderBadgeWrap = new StackPane(folderBadge);
        private final StackPane folderGraphic = new StackPane();
        private ProgressIndicator loadingIndicator;
        private String activeTagClass;
        private FolderIconClassifier.Role activeFolderRole;
        private TreeItem<ProjectItem> boundTreeItem;
        private boolean folderOpen;
        private final ChangeListener<Boolean> expandedListener = (obs, wasExpanded, expanded) ->
                applyFolderOpen(isFolderExpanded(boundTreeItem, Boolean.TRUE.equals(expanded)));

        RequestTreeCell() {
            tagGraphic.getStyleClass().add("method-text");
            folderIcon.getStyleClass().addAll("icon", "icon-folder", "icon-sm");
            folderBadge.getStyleClass().addAll("icon", "icon-folder-badge");
            folderBadgeWrap.getStyleClass().add("folder-badge-wrap");
            folderBadgeWrap.setPickOnBounds(false);
            StackPane.setAlignment(folderIcon, Pos.CENTER_LEFT);
            StackPane.setAlignment(folderBadgeWrap, Pos.BOTTOM_RIGHT);
            folderGraphic.getStyleClass().add("folder-graphic");
            folderGraphic.getChildren().addAll(folderIcon, folderBadgeWrap);
            folderGraphic.setMouseTransparent(true);
            treeItemProperty().addListener((obs, previous, current) -> {
                if (previous != null) {
                    previous.expandedProperty().removeListener(expandedListener);
                }
                boundTreeItem = current;
                if (current != null) {
                    current.expandedProperty().addListener(expandedListener);
                }
                applyFolderOpen(isFolderExpanded(current));
            });
            newRequest.setOnAction(event -> addRequest(getTreeItem()));
            importCurl.setOnAction(event -> importFromCurl(getTreeItem()));
            newScenario.setOnAction(event -> addScenario(getTreeItem()));
            newFolder.setOnAction(event -> addFolder(getTreeItem()));
            rename.setOnAction(event -> renameItem(getTreeItem()));
            duplicate.setOnAction(event -> duplicateItem(getTreeItem()));
            copyCurl.setOnAction(event -> copyCurlItem(getTreeItem()));
            mockRequest.setOnAction(event -> mockRequestItem(getTreeItem()));
            delete.setOnAction(event -> deleteItem(getTreeItem()));
            projectSettings.setOnAction(event -> openProjectSettings(getTreeItem()));
            folderSettings.setOnAction(event -> openFolderSettings(getTreeItem()));
            importEndpoints.setOnAction(event -> importFromManifest(getTreeItem()));
            deleteProject.setOnAction(event -> deleteProject(getTreeItem()));
            removeFromWorkspace.setOnAction(event -> removePlaceholder(getTreeItem()));
            newRequest.setGraphic(menuIcon("icon-plus"));
            importCurl.setGraphic(menuIcon("icon-plus"));
            newScenario.setGraphic(menuIcon("icon-plus"));
            newFolder.setGraphic(menuIcon("icon-folder-plus"));
            rename.setGraphic(menuIcon("icon-edit"));
            duplicate.setGraphic(menuIcon("icon-copy"));
            copyCurl.setGraphic(menuIcon("icon-copy"));
            mockRequest.setGraphic(menuIcon("icon-mock"));
            delete.setGraphic(menuIcon("icon-trash"));
            projectSettings.setGraphic(menuIcon("icon-settings"));
            folderSettings.setGraphic(menuIcon("icon-settings"));
            importEndpoints.setGraphic(menuIcon("icon-folder-plus"));
            deleteProject.setGraphic(menuIcon("icon-trash"));
            removeFromWorkspace.setGraphic(menuIcon("icon-close"));
            rename.setAccelerator(new KeyCodeCombination(KeyCode.F2));
            duplicate.setAccelerator(DUPLICATE_KEYS);
            delete.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));
            menu.getItems().addAll(newRequest, importCurl, newScenario, newFolder, separator, rename, duplicate, copyCurl, mockRequest, delete, settingsSeparator,
                    importEndpoints, projectSettings, folderSettings, deleteSeparator, deleteProject, removeFromWorkspace);
            setOnDragDetected(this::onDragDetected);
            setOnDragOver(this::onDragOver);
            setOnDragDropped(this::onDragDropped);
            setOnDragExited(event -> mark(Zone.NONE));
            setOnDragDone(event -> {
                draggedId = null;
                mark(Zone.NONE);
            });
        }

        @Override
        protected void updateItem(ProjectItem item, boolean empty) {
            super.updateItem(item, empty);
            mark(Zone.NONE);
            getStyleClass().removeAll("project-placeholder", "project-failed");
            setTooltip(null);
            if (empty || item == null) {
                applyFolderOpen(false);
                setText(null);
                setGraphic(null);
                setContextMenu(null);
                return;
            }
            ProjectSlot placeholder = placeholderOf(getTreeItem());
            if (placeholder != null) {
                showPlaceholder(placeholder);
                return;
            }
            boolean root = isRoot(getTreeItem());
            newRequest.setVisible(true);
            importCurl.setVisible(true);
            newScenario.setVisible(true);
            newFolder.setVisible(true);
            removeFromWorkspace.setVisible(false);
            separator.setVisible(!root);
            rename.setVisible(!root);
            duplicate.setVisible(!root);
            copyCurl.setVisible(!root && item instanceof RequestItem);
            mockRequest.setVisible(!root && item instanceof RequestItem);
            delete.setVisible(!root);
            boolean folder = !root && item instanceof Folder;
            settingsSeparator.setVisible(root || folder);
            projectSettings.setVisible(root);
            folderSettings.setVisible(folder);
            importEndpoints.setVisible(root);
            deleteSeparator.setVisible(root);
            deleteProject.setVisible(root);
            setContextMenu(menu);
            setText(item.name());
            if (item instanceof RequestItem request) {
                applyTagGraphic(request.method().shortLabel(),
                        "method-" + request.method().name().toLowerCase(Locale.ROOT));
            } else if (item instanceof ScenarioItem) {
                applyTagGraphic("SCN", "scenario-text");
            } else {
                FolderIconClassifier.Role role = root ? FolderIconClassifier.Role.ROOT
                        : FolderIconClassifier.classify(item.name());
                applyFolderGraphic(role);
            }
        }

        private void applyTagGraphic(String label, String roleClass) {
            if (!label.equals(tagGraphic.getText())) {
                tagGraphic.setText(label);
            }
            if (!roleClass.equals(activeTagClass)) {
                if (activeTagClass != null) {
                    tagGraphic.getStyleClass().remove(activeTagClass);
                }
                tagGraphic.getStyleClass().add(roleClass);
                activeTagClass = roleClass;
            }
            if (getGraphic() != tagGraphic) {
                setGraphic(tagGraphic);
            }
        }

        private void applyFolderGraphic(FolderIconClassifier.Role role) {
            if (role != activeFolderRole) {
                if (activeFolderRole != null) {
                    folderIcon.getStyleClass().remove(activeFolderRole.colorClass());
                    folderBadgeWrap.getStyleClass().remove(activeFolderRole.colorClass());
                    if (activeFolderRole.hasBadge()) {
                        folderBadge.getStyleClass().remove(activeFolderRole.badgeIconClass());
                    }
                }
                folderIcon.getStyleClass().add(role.colorClass());
                if (role.hasBadge()) {
                    folderBadgeWrap.getStyleClass().add(role.colorClass());
                    folderBadge.getStyleClass().add(role.badgeIconClass());
                    folderBadgeWrap.setVisible(true);
                } else {
                    folderBadgeWrap.setVisible(false);
                }
                activeFolderRole = role;
            }
            applyFolderOpen(isFolderExpanded(getTreeItem()));
            if (getGraphic() != folderGraphic) {
                setGraphic(folderGraphic);
            }
        }

        private static boolean isFolderExpanded(TreeItem<ProjectItem> item) {
            return item != null && isFolderExpanded(item, item.isExpanded());
        }

        private static boolean isFolderExpanded(TreeItem<ProjectItem> item, boolean expanded) {
            return item != null && expanded && !item.isLeaf();
        }

        private void applyFolderOpen(boolean open) {
            if (open == folderOpen) {
                return;
            }
            folderOpen = open;
            List<String> styles = folderIcon.getStyleClass();
            if (open) {
                styles.remove("icon-folder");
                if (!styles.contains("icon-folder-open")) {
                    styles.add("icon-folder-open");
                }
            } else {
                styles.remove("icon-folder-open");
                if (!styles.contains("icon-folder")) {
                    styles.add("icon-folder");
                }
            }
        }

        private StackPane menuIcon(String shape) {
            Region icon = new Region();
            icon.getStyleClass().addAll("icon", shape);
            StackPane slot = new StackPane(icon);
            slot.getStyleClass().add("menu-icon");
            return slot;
        }

        private void showPlaceholder(ProjectSlot slot) {
            newRequest.setVisible(false);
            importCurl.setVisible(false);
            newScenario.setVisible(false);
            newFolder.setVisible(false);
            separator.setVisible(false);
            rename.setVisible(false);
            duplicate.setVisible(false);
            copyCurl.setVisible(false);
            mockRequest.setVisible(false);
            delete.setVisible(false);
            settingsSeparator.setVisible(false);
            projectSettings.setVisible(false);
            folderSettings.setVisible(false);
            importEndpoints.setVisible(false);
            deleteSeparator.setVisible(false);
            deleteProject.setVisible(false);
            removeFromWorkspace.setVisible(true);
            setText(slot.name());
            getStyleClass().add("project-placeholder");
            if (slot.state() == ProjectSlot.State.FAILED) {
                getStyleClass().add("project-failed");
                applyFolderGraphic(FolderIconClassifier.Role.DEFAULT);
                Tooltip tip = new Tooltip(slot.message());
                tip.getStyleClass().add("project-error-tooltip");
                tip.setWrapText(true);
                tip.setMaxWidth(360);
                tip.setShowDelay(Duration.millis(250));
                tip.setHideDelay(Duration.millis(100));
                tip.setShowDuration(Duration.INDEFINITE);
                setTooltip(tip);
                setContextMenu(menu);
            } else {
                if (loadingIndicator == null) {
                    loadingIndicator = new ProgressIndicator();
                    loadingIndicator.setPrefSize(14, 14);
                    loadingIndicator.setMaxSize(14, 14);
                    loadingIndicator.getStyleClass().add("project-loading");
                }
                if (getGraphic() != loadingIndicator) {
                    setGraphic(loadingIndicator);
                }
                setContextMenu(null);
            }
        }

        private void onDragDetected(MouseEvent event) {
            TreeItem<ProjectItem> node = getTreeItem();
            if (isRoot(node)) {
                return;
            }
            Dragboard board = startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(node.getValue().id());
            board.setContent(content);
            draggedId = node.getValue().id();
            event.consume();
        }

        private void onDragOver(DragEvent event) {
            Drop drop = dropFor(getTreeItem(), event.getY(), getHeight());
            if (acceptable(drop)) {
                event.acceptTransferModes(TransferMode.MOVE);
                mark(drop.zone());
            } else {
                mark(Zone.NONE);
            }
            event.consume();
        }

        private void onDragDropped(DragEvent event) {
            Drop drop = dropFor(getTreeItem(), event.getY(), getHeight());
            boolean done = acceptable(drop);
            if (done) {
                session.move(draggedId, drop.parentId(), drop.anchorId(), drop.after());
            }
            event.setDropCompleted(done);
            event.consume();
        }

        private void mark(Zone zone) {
            setStyle(switch (zone) {
            case BEFORE -> "-fx-border-color: -fx-primary transparent transparent transparent; -fx-border-width: 2 0 0 0;";
            case AFTER -> "-fx-border-color: transparent transparent -fx-primary transparent; -fx-border-width: 0 0 2 0;";
            case INTO -> "-fx-background-color: -app-accent-wash-strong;";
            case NONE -> "";
            });
        }
    }
}
