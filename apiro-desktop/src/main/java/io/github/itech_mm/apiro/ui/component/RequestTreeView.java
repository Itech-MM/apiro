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
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.RunCommand;
import io.github.itech_mm.apiro.ui.WorkspaceViewState;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.page.mocks.MocksDraft;
import io.github.itech_mm.apiro.ui.settings.DoctorDialog;
import io.github.itech_mm.apiro.ui.settings.ImportManifestDialog;
import io.github.itech_mm.apiro.ui.settings.FolderSettingsDialog;
import io.github.itech_mm.apiro.ui.settings.ProjectSettingsDialog;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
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
    private static final KeyCodeCombination FIND_KEYS = new KeyCodeCombination(KeyCode.F,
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
    private Button locateButton;
    @FXML
    private Button collapseAllButton;
    @FXML
    private Button moreButton;
    @FXML
    private HBox searchBar;
    @FXML
    private TextField filterField;
    @FXML
    private Button clearFilterButton;
    @FXML
    private Button filterButton;
    @FXML
    private TreeView<ProjectItem> requestTree;
    @FXML
    private VBox emptyPlaceholder;
    @FXML
    private Label emptyLabel;
    @FXML
    private Button emptyClearButton;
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
    private RunCommand runCommand;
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
    private final PauseTransition filterDebounce = new PauseTransition(Duration.millis(90));
    private ContextMenu filterMenu;
    private ContextMenu moreMenu;
    private String filterQuery = "";
    private TreeFilter.ItemType filterType = TreeFilter.ItemType.ALL;
    private HttpMethod filterMethod;
    private TreeFilter.SortMode sortMode = TreeFilter.SortMode.DEFAULT;
    private boolean rebuilding;
    private boolean syncingSelection;
    private Object owner;
    private String draggedId;

    @OnInit
    private void init() {
        addRequestButton.setTooltip(new Tooltip("New request (" + Command.NEW_REQUEST.shortcutText() + ")"));
        addFolderButton.setTooltip(new Tooltip("New folder"));
        locateButton.setTooltip(new Tooltip("Locate active item"));
        collapseAllButton.setTooltip(new Tooltip("Collapse all"));
        moreButton.setTooltip(new Tooltip("More tree actions"));
        root.setOnKeyPressed(event -> {
            if (FIND_KEYS.match(event)) {
                filterField.requestFocus();
                filterField.selectAll();
                event.consume();
            }
        });
        setupSearchAndFilter();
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
        filterDebounce.stop();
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

    private void setupSearchAndFilter() {
        filterDebounce.setOnFinished(event -> applyFilterQuery(filterField.getText()));
        filterField.focusedProperty().addListener((obs, wasFocused, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                if (!searchBar.getStyleClass().contains("tree-search-bar-focused")) {
                    searchBar.getStyleClass().add("tree-search-bar-focused");
                }
            } else {
                searchBar.getStyleClass().remove("tree-search-bar-focused");
            }
        });
        filterField.textProperty().addListener((obs, oldValue, newValue) -> {
            String text = newValue == null ? "" : newValue;
            boolean hasText = !text.isEmpty();
            clearFilterButton.setVisible(hasText);
            clearFilterButton.setManaged(hasText);
            filterDebounce.stop();
            if (text.isBlank()) {
                applyFilterQuery("");
            } else {
                filterDebounce.playFromStart();
            }
        });
        filterField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                clearAllFilters();
                requestTree.requestFocus();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                focusFirstTreeItem();
                event.consume();
            }
        });
        refreshFilterButtonState();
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
                if (node != null && (node.getValue() instanceof RequestItem || node.getValue() instanceof ScenarioItem)) {
                    openItem(node);
                } else if (node != null && !node.isLeaf()) {
                    node.setExpanded(!node.isExpanded());
                }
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
            } else if (FIND_KEYS.match(event)) {
                filterField.requestFocus();
                filterField.selectAll();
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

    private void openCreated(TreeItem<ProjectItem> target, String itemId) {
        String projectId = projectIdOf(target);
        if (projectId.isEmpty()) {
            OpenProject active = session.activeProperty().get();
            projectId = active == null ? "" : active.id();
        }
        if (!projectId.isEmpty()) {
            session.selectRequest(projectId, itemId);
            if (navigation != null) {
                navigation.go(Pages.WORKSPACE);
            }
        }
        select(itemId);
    }

    private TreeFilter.Criteria criteria() {
        return new TreeFilter.Criteria(filterQuery, filterType, filterMethod, sortMode);
    }

    private void rebuild() {
        String selectedId = session.selectedRequestIdProperty().get();
        TreeFilter.Criteria currentCriteria = criteria();
        boolean filtering = currentCriteria.isFilterActive();
        Set<String> expanded = expandedIds();
        TreeItem<ProjectItem> restored = null;
        rebuilding = true;
        try {
            TreeItem<ProjectItem> root = new TreeItem<>();
            for (OpenProject open : session.projects()) {
                if (!filtering) {
                    root.getChildren().add(buildTree(open.project(), expanded, currentCriteria.sort()));
                } else if (TreeFilter.matchesProject(open.project(), currentCriteria)) {
                    List<ProjectItem> visibleItems = TreeFilter.projectItems(open.project(), currentCriteria);
                    root.getChildren().add(buildFilteredTree(open.project(), visibleItems));
                }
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
            updateEmptyPlaceholder(filtering, !root.getChildren().isEmpty());
        } finally {
            rebuilding = false;
        }
        if (restored == null) {
            if (!filtering) {
                session.selectedRequestIdProperty().set("");
            }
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
        if (rebuilding || criteria().isFilterActive()) {
            return;
        }
        if (node != null && node.getValue() instanceof Folder folder) {
            viewState.setExpanded(folder.id(), expanded);
        }
    }

    private Set<String> expandedIds() {
        Set<String> ids = new HashSet<>(viewState.expandedNodes());
        if (criteria().isFilterActive()) {
            return ids;
        }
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

    private TreeItem<ProjectItem> buildTree(Project project, Set<String> expanded, TreeFilter.SortMode sort) {
        List<ProjectItem> ordered = TreeFilter.sortItems(project.items(), sort);
        Folder value = new Folder(project.id(), project.name(), null, null, null, null, ordered);
        TreeItem<ProjectItem> root = new TreeItem<>(value);
        root.setExpanded(expanded.contains(project.id()));
        ordered.forEach(item -> root.getChildren().add(node(item, expanded, sort)));
        return root;
    }

    private TreeItem<ProjectItem> node(ProjectItem item, Set<String> expanded, TreeFilter.SortMode sort) {
        TreeItem<ProjectItem> node = new TreeItem<>(item);
        if (item instanceof Folder folder) {
            node.setExpanded(expanded.contains(folder.id()));
            TreeFilter.sortItems(folder.items(), sort)
                    .forEach(child -> node.getChildren().add(node(child, expanded, sort)));
        }
        return node;
    }

    private TreeItem<ProjectItem> buildFilteredTree(Project project, List<ProjectItem> items) {
        Folder value = new Folder(project.id(), project.name(), null, null, null, null, items);
        TreeItem<ProjectItem> root = new TreeItem<>(value);
        root.setExpanded(!items.isEmpty());
        items.forEach(item -> root.getChildren().add(filteredNode(item)));
        return root;
    }

    private TreeItem<ProjectItem> filteredNode(ProjectItem item) {
        TreeItem<ProjectItem> node = new TreeItem<>(item);
        if (item instanceof Folder folder) {
            node.setExpanded(!folder.items().isEmpty());
            folder.items().forEach(child -> node.getChildren().add(filteredNode(child)));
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
            openCreated(target, created.id());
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
            openCreated(target, created.id());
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
            openCreated(target, created.id());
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
        TreeFilter.Criteria current = criteria();
        return drop != null && draggedId != null && !current.isFilterActive() && !current.isSorted()
                && ProjectTree.isValidMove(session.project(), draggedId, drop.parentId(), drop.anchorId());
    }

    private void collapse(TreeItem<ProjectItem> item) {
        if (item == null) {
            return;
        }
        item.setExpanded(false);
        item.getChildren().forEach(this::collapse);
    }

    private void expand(TreeItem<ProjectItem> item) {
        if (item == null) {
            return;
        }
        if (!item.isLeaf()) {
            item.setExpanded(true);
        }
        item.getChildren().forEach(this::expand);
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
    private void onLocateActive() {
        String targetId = activeTargetId();
        if (targetId.isEmpty()) {
            status.show("No active request or scenario to locate");
            return;
        }
        TreeItem<ProjectItem> treeRoot = requestTree.getRoot();
        TreeItem<ProjectItem> target = treeRoot == null ? null : find(treeRoot, targetId);
        if (target == null) {
            status.show(criteria().isFilterActive()
                    ? "Active item is hidden by the current tree filter"
                    : "Active item is not in the workspace tree");
            return;
        }
        for (TreeItem<ProjectItem> parent = target.getParent(); parent != null; parent = parent.getParent()) {
            parent.setExpanded(true);
        }
        syncingSelection = true;
        try {
            requestTree.getSelectionModel().select(target);
        } finally {
            syncingSelection = false;
        }
        reveal(target);
        requestTree.requestFocus();
    }

    @FXML
    private void onCollapseAll() {
        TreeItem<ProjectItem> treeRoot = requestTree.getRoot();
        if (treeRoot != null) {
            treeRoot.getChildren().forEach(this::collapse);
        }
    }

    private void onExpandAll() {
        TreeItem<ProjectItem> treeRoot = requestTree.getRoot();
        if (treeRoot != null) {
            treeRoot.getChildren().forEach(this::expand);
        }
    }

    @FXML
    private void onClearFilter() {
        filterField.clear();
        filterField.requestFocus();
    }

    @FXML
    private void onClearAllFilters() {
        clearAllFilters();
        filterField.requestFocus();
    }

    @FXML
    private void onFilterMenu() {
        ContextMenu menu = ensureFilterMenu();
        if (menu.isShowing()) {
            menu.hide();
        } else {
            menu.show(filterButton, Side.BOTTOM, 0, 2);
        }
    }

    @FXML
    private void onMoreActions() {
        ContextMenu menu = ensureMoreMenu();
        if (menu.isShowing()) {
            menu.hide();
        } else {
            menu.show(moreButton, Side.BOTTOM, 0, 2);
        }
    }

    private void applyFilterQuery(String raw) {
        String next = raw == null ? "" : raw.trim();
        if (next.equals(filterQuery)) {
            return;
        }
        filterQuery = next;
        rebuild();
        refreshFilterButtonState();
    }

    private void clearAllFilters() {
        boolean hadTypeOrMethod = filterType != TreeFilter.ItemType.ALL || filterMethod != null;
        filterType = TreeFilter.ItemType.ALL;
        filterMethod = null;
        filterQuery = "";
        filterDebounce.stop();
        if (filterField.getText() != null && !filterField.getText().isEmpty()) {
            filterField.clear();
        }
        if (hadTypeOrMethod) {
            filterMenu = null;
        }
        rebuild();
        refreshFilterButtonState();
    }

    private void refreshFilterButtonState() {
        boolean active = filterType != TreeFilter.ItemType.ALL || filterMethod != null;
        if (active) {
            if (!filterButton.getStyleClass().contains("tree-filter-active")) {
                filterButton.getStyleClass().add("tree-filter-active");
            }
        } else {
            filterButton.getStyleClass().remove("tree-filter-active");
        }
        filterButton.setTooltip(new Tooltip(filterTooltipText()));
    }

    private String filterTooltipText() {
        List<String> parts = new ArrayList<>();
        if (filterType == TreeFilter.ItemType.REQUESTS) {
            parts.add("Requests");
        } else if (filterType == TreeFilter.ItemType.SCENARIOS) {
            parts.add("Scenarios");
        }
        if (filterMethod != null) {
            parts.add(filterMethod.name());
        }
        return parts.isEmpty() ? "Filter by type or method" : "Filter: " + String.join(" / ", parts);
    }

    private void updateEmptyPlaceholder(boolean filtering, boolean hasItems) {
        boolean showEmpty = !hasItems;
        emptyPlaceholder.setVisible(showEmpty);
        emptyPlaceholder.setManaged(showEmpty);
        if (!showEmpty) {
            return;
        }
        if (filtering) {
            emptyLabel.setText("No matching requests or folders");
            emptyClearButton.setVisible(true);
            emptyClearButton.setManaged(true);
        } else if (session.projects().isEmpty()) {
            emptyLabel.setText("No projects open");
            emptyClearButton.setVisible(false);
            emptyClearButton.setManaged(false);
        } else {
            emptyLabel.setText("No items in workspace");
            emptyClearButton.setVisible(false);
            emptyClearButton.setManaged(false);
        }
    }

    private void focusFirstTreeItem() {
        TreeItem<ProjectItem> treeRoot = requestTree.getRoot();
        if (treeRoot == null || treeRoot.getChildren().isEmpty()) {
            return;
        }
        if (requestTree.getSelectionModel().isEmpty()) {
            requestTree.getSelectionModel().select(0);
        }
        requestTree.requestFocus();
    }

    private String activeTargetId() {
        String selected = session.selectedRequestIdProperty().get();
        if (selected != null && !selected.isEmpty()) {
            return selected;
        }
        OpenProject active = session.activeProperty().get();
        if (active != null) {
            String opened = active.selectedRequestIdProperty().get();
            if (opened != null && !opened.isEmpty()) {
                return opened;
            }
        }
        return "";
    }

    private ContextMenu ensureFilterMenu() {
        if (filterMenu != null) {
            return filterMenu;
        }
        ContextMenu menu = new ContextMenu();
        ToggleGroup typeGroup = new ToggleGroup();
        MenuItem allTypes = radioFilterItem("All items", typeGroup, filterType == TreeFilter.ItemType.ALL, () -> {
            filterType = TreeFilter.ItemType.ALL;
            onFilterCriteriaChanged();
        });
        MenuItem requestsOnly = radioFilterItem("Requests only", typeGroup, filterType == TreeFilter.ItemType.REQUESTS,
                () -> {
                    filterType = TreeFilter.ItemType.REQUESTS;
                    onFilterCriteriaChanged();
                });
        MenuItem scenariosOnly = radioFilterItem("Scenarios only", typeGroup,
                filterType == TreeFilter.ItemType.SCENARIOS, () -> {
                    filterType = TreeFilter.ItemType.SCENARIOS;
                    filterMethod = null;
                    filterMenu = null;
                    onFilterCriteriaChanged();
                });

        ToggleGroup methodGroup = new ToggleGroup();
        MenuItem anyMethod = radioFilterItem("Any method", methodGroup, filterMethod == null, () -> {
            filterMethod = null;
            onFilterCriteriaChanged();
        });
        List<MenuItem> methodItems = new ArrayList<>();
        for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH,
                HttpMethod.DELETE)) {
            methodItems.add(radioFilterItem(method.name(), methodGroup, filterMethod == method, () -> {
                filterMethod = method;
                if (filterType == TreeFilter.ItemType.SCENARIOS) {
                    filterType = TreeFilter.ItemType.ALL;
                    filterMenu = null;
                }
                onFilterCriteriaChanged();
            }));
        }

        MenuItem reset = new MenuItem("Reset filters");
        reset.setGraphic(menuIconItem("icon-close"));
        reset.setOnAction(event -> clearAllFilters());

        menu.getItems().addAll(allTypes, requestsOnly, scenariosOnly, new SeparatorMenuItem(), anyMethod);
        menu.getItems().addAll(methodItems);
        menu.getItems().addAll(new SeparatorMenuItem(), reset);
        filterMenu = menu;
        return menu;
    }

    private void onFilterCriteriaChanged() {
        rebuild();
        refreshFilterButtonState();
    }

    private ContextMenu ensureMoreMenu() {
        if (moreMenu != null) {
            return moreMenu;
        }
        ContextMenu menu = new ContextMenu();

        MenuItem newReq = new MenuItem("New request");
        newReq.setGraphic(menuIconItem("icon-plus"));
        newReq.setOnAction(event -> addRequest(targetNode()));

        MenuItem newFold = new MenuItem("New folder");
        newFold.setGraphic(menuIconItem("icon-folder-plus"));
        newFold.setOnAction(event -> addFolder(targetNode()));

        MenuItem newScn = new MenuItem("New scenario");
        newScn.setGraphic(menuIconItem("icon-plus"));
        newScn.setOnAction(event -> addScenario(targetNode()));

        MenuItem curlImport = new MenuItem("Import from cURL...");
        curlImport.setGraphic(menuIconItem("icon-plus"));
        curlImport.setOnAction(event -> importFromCurl(targetNode()));

        Menu sortMenu = new Menu("Sort by");
        ToggleGroup sortGroup = new ToggleGroup();
        for (TreeFilter.SortMode mode : TreeFilter.SortMode.values()) {
            sortMenu.getItems().add(radioFilterItem(mode.label(), sortGroup, sortMode == mode, () -> {
                sortMode = mode;
                rebuild();
            }));
        }

        MenuItem expandAll = new MenuItem("Expand all");
        expandAll.setGraphic(menuIconItem("icon-expand-all"));
        expandAll.setOnAction(event -> onExpandAll());

        MenuItem collapseAll = new MenuItem("Collapse all");
        collapseAll.setGraphic(menuIconItem("icon-minus"));
        collapseAll.setOnAction(event -> onCollapseAll());

        MenuItem locateActive = new MenuItem("Locate active item");
        locateActive.setGraphic(menuIconItem("icon-locate"));
        locateActive.setOnAction(event -> onLocateActive());

        MenuItem newProj = new MenuItem("New project...");
        newProj.setGraphic(menuIconItem("icon-folder-plus"));
        newProj.setOnAction(event -> commands.run(Command.NEW_PROJECT));

        MenuItem openProj = new MenuItem("Open project...");
        openProj.setGraphic(menuIconItem("icon-folder"));
        openProj.setOnAction(event -> commands.run(Command.OPEN_PROJECT));

        MenuItem importProj = new MenuItem("Import project...");
        importProj.setGraphic(menuIconItem("icon-folder-plus"));
        importProj.setOnAction(event -> commands.run(Command.IMPORT_PROJECT));

        menu.getItems().addAll(
                newReq, newFold, newScn, curlImport,
                new SeparatorMenuItem(),
                sortMenu,
                new SeparatorMenuItem(),
                expandAll, collapseAll, locateActive,
                new SeparatorMenuItem(),
                newProj, openProj, importProj);
        moreMenu = menu;
        return menu;
    }

    private static RadioMenuItem radioFilterItem(String title, ToggleGroup group, boolean selected, Runnable action) {
        RadioMenuItem item = new RadioMenuItem(title);
        item.setToggleGroup(group);
        item.setSelected(selected);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static StackPane menuIconItem(String shape) {
        Region icon = new Region();
        icon.getStyleClass().addAll("icon", shape);
        StackPane slot = new StackPane(icon);
        slot.getStyleClass().add("menu-icon");
        return slot;
    }

    private void runRequestItem(TreeItem<ProjectItem> node) {
        if (node == null || isRoot(node) || !(node.getValue() instanceof RequestItem)) {
            return;
        }
        activateOwner(node);
        openItem(node);
        if (runCommand != null) {
            Platform.runLater(runCommand::run);
        }
    }

    private void copyToClipboard(String text, String confirmation) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        status.show(confirmation);
    }

    private void copyNameItem(TreeItem<ProjectItem> node) {
        if (node == null || node.getValue() == null) {
            return;
        }
        copyToClipboard(node.getValue().name(), "Copied name");
    }

    private void copyUrlItem(TreeItem<ProjectItem> node) {
        if (node == null || !(node.getValue() instanceof RequestItem request)) {
            return;
        }
        String url = request.url() == null ? "" : request.url().trim();
        if (url.isEmpty()) {
            status.show("Request URL is empty");
            return;
        }
        copyToClipboard(url, "Copied URL");
    }

    private void copyPathItem(TreeItem<ProjectItem> node) {
        if (node == null || node.getValue() == null) {
            return;
        }
        List<String> segments = new ArrayList<>();
        TreeItem<ProjectItem> current = node;
        TreeItem<ProjectItem> treeRoot = requestTree.getRoot();
        while (current != null && current != treeRoot && current.getValue() != null) {
            segments.add(0, current.getValue().name());
            current = current.getParent();
        }
        copyToClipboard(String.join(" / ", segments), "Copied path");
    }

    private void copyFilePathItem(TreeItem<ProjectItem> node) {
        if (!isRoot(node)) {
            return;
        }
        session.slotFor(projectIdOf(node)).ifPresent(slot ->
                copyToClipboard(slot.file().toString(), "Copied project file path"));
    }

    private void openDoctor(TreeItem<ProjectItem> node) {
        if (!isRoot(node)) {
            return;
        }
        activateOwner(node);
        OpenProject openProject = session.activeProperty().get();
        if (openProject == null) {
            return;
        }
        DoctorDialog.open(root.getScene().getWindow(), openProject, status, () -> navigation.go(Pages.MOCKS));
    }

    private void closeProjectItem(TreeItem<ProjectItem> node) {
        if (!isRoot(node) || placeholderOf(node) != null) {
            return;
        }
        session.slotFor(projectIdOf(node)).ifPresent(slot -> {
            session.closeProject(slot.id());
            status.show("Closed " + slot.name());
        });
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
        private final MenuItem openItemMenu = new MenuItem("Open");
        private final MenuItem runRequest = new MenuItem("Run request");
        private final SeparatorMenuItem createSeparator = new SeparatorMenuItem();
        private final MenuItem newRequest = new MenuItem("New request");
        private final MenuItem importCurl = new MenuItem("Import from cURL...");
        private final MenuItem newScenario = new MenuItem("New scenario");
        private final MenuItem newFolder = new MenuItem("New folder");
        private final SeparatorMenuItem branchSeparator = new SeparatorMenuItem();
        private final MenuItem expandBranch = new MenuItem("Expand all");
        private final MenuItem collapseBranch = new MenuItem("Collapse all");
        private final SeparatorMenuItem separator = new SeparatorMenuItem();
        private final MenuItem rename = new MenuItem("Rename");
        private final MenuItem duplicate = new MenuItem("Duplicate");
        private final SeparatorMenuItem copySeparator = new SeparatorMenuItem();
        private final MenuItem copyName = new MenuItem("Copy name");
        private final MenuItem copyUrl = new MenuItem("Copy URL");
        private final MenuItem copyPath = new MenuItem("Copy path");
        private final MenuItem copyFilePath = new MenuItem("Copy file path");
        private final MenuItem copyCurl = new MenuItem("Copy as cURL");
        private final MenuItem mockRequest = new MenuItem("Mock this request");
        private final SeparatorMenuItem settingsSeparator = new SeparatorMenuItem();
        private final MenuItem importEndpoints = new MenuItem("Import endpoints...");
        private final MenuItem exportProject = new MenuItem("Export project...");
        private final MenuItem projectSettings = new MenuItem("Project settings");
        private final MenuItem projectDoctor = new MenuItem("Project doctor...");
        private final MenuItem folderSettings = new MenuItem("Folder settings");
        private final SeparatorMenuItem deleteSeparator = new SeparatorMenuItem();
        private final MenuItem closeProjectItem = new MenuItem("Close project");
        private final MenuItem delete = new MenuItem("Delete");
        private final MenuItem deleteProject = new MenuItem("Delete project...");
        private final MenuItem removeFromWorkspace = new MenuItem("Remove project from workspace");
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
            openItemMenu.setOnAction(event -> openItem(getTreeItem()));
            runRequest.setOnAction(event -> runRequestItem(getTreeItem()));
            newRequest.setOnAction(event -> addRequest(getTreeItem()));
            importCurl.setOnAction(event -> importFromCurl(getTreeItem()));
            newScenario.setOnAction(event -> addScenario(getTreeItem()));
            newFolder.setOnAction(event -> addFolder(getTreeItem()));
            expandBranch.setOnAction(event -> expand(getTreeItem()));
            collapseBranch.setOnAction(event -> collapse(getTreeItem()));
            rename.setOnAction(event -> renameItem(getTreeItem()));
            duplicate.setOnAction(event -> duplicateItem(getTreeItem()));
            copyName.setOnAction(event -> copyNameItem(getTreeItem()));
            copyUrl.setOnAction(event -> copyUrlItem(getTreeItem()));
            copyPath.setOnAction(event -> copyPathItem(getTreeItem()));
            copyFilePath.setOnAction(event -> copyFilePathItem(getTreeItem()));
            copyCurl.setOnAction(event -> copyCurlItem(getTreeItem()));
            mockRequest.setOnAction(event -> mockRequestItem(getTreeItem()));
            projectSettings.setOnAction(event -> openProjectSettings(getTreeItem()));
            projectDoctor.setOnAction(event -> openDoctor(getTreeItem()));
            folderSettings.setOnAction(event -> openFolderSettings(getTreeItem()));
            importEndpoints.setOnAction(event -> importFromManifest(getTreeItem()));
            exportProject.setOnAction(event -> {
                activateOwner(getTreeItem());
                commands.run(Command.EXPORT_PROJECT);
            });
            closeProjectItem.setOnAction(event -> closeProjectItem(getTreeItem()));
            delete.setOnAction(event -> deleteItem(getTreeItem()));
            deleteProject.setOnAction(event -> deleteProject(getTreeItem()));
            removeFromWorkspace.setOnAction(event -> removePlaceholder(getTreeItem()));
            runRequest.setGraphic(menuIcon("icon-play"));
            newRequest.setGraphic(menuIcon("icon-plus"));
            importCurl.setGraphic(menuIcon("icon-plus"));
            newScenario.setGraphic(menuIcon("icon-plus"));
            newFolder.setGraphic(menuIcon("icon-folder-plus"));
            expandBranch.setGraphic(menuIcon("icon-expand-all"));
            collapseBranch.setGraphic(menuIcon("icon-minus"));
            rename.setGraphic(menuIcon("icon-edit"));
            duplicate.setGraphic(menuIcon("icon-copy"));
            copyName.setGraphic(menuIcon("icon-copy"));
            copyUrl.setGraphic(menuIcon("icon-copy"));
            copyPath.setGraphic(menuIcon("icon-copy"));
            copyFilePath.setGraphic(menuIcon("icon-copy"));
            copyCurl.setGraphic(menuIcon("icon-copy"));
            mockRequest.setGraphic(menuIcon("icon-mock"));
            projectSettings.setGraphic(menuIcon("icon-settings"));
            projectDoctor.setGraphic(menuIcon("icon-tune"));
            folderSettings.setGraphic(menuIcon("icon-settings"));
            importEndpoints.setGraphic(menuIcon("icon-folder-plus"));
            exportProject.setGraphic(menuIcon("icon-save"));
            closeProjectItem.setGraphic(menuIcon("icon-close"));
            delete.setGraphic(menuIcon("icon-trash"));
            deleteProject.setGraphic(menuIcon("icon-trash"));
            removeFromWorkspace.setGraphic(menuIcon("icon-close"));
            rename.setAccelerator(new KeyCodeCombination(KeyCode.F2));
            duplicate.setAccelerator(DUPLICATE_KEYS);
            delete.setAccelerator(new KeyCodeCombination(KeyCode.DELETE));
            menu.getItems().addAll(
                    openItemMenu, runRequest, createSeparator,
                    newRequest, importCurl, newScenario, newFolder,
                    branchSeparator, expandBranch, collapseBranch,
                    separator, rename, duplicate,
                    copySeparator, copyName, copyUrl, copyPath, copyFilePath, copyCurl, mockRequest,
                    settingsSeparator, importEndpoints, exportProject, projectSettings, projectDoctor, folderSettings,
                    deleteSeparator, closeProjectItem, delete, deleteProject, removeFromWorkspace);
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
            boolean isRequest = !root && item instanceof RequestItem;
            boolean isScenario = !root && item instanceof ScenarioItem;
            boolean isFolder = !root && item instanceof Folder;
            boolean isBranch = root || isFolder;
            openItemMenu.setVisible(isRequest || isScenario);
            runRequest.setVisible(isRequest);
            createSeparator.setVisible(isRequest || isScenario);
            newRequest.setVisible(true);
            importCurl.setVisible(true);
            newScenario.setVisible(true);
            newFolder.setVisible(true);
            branchSeparator.setVisible(isBranch);
            expandBranch.setVisible(isBranch);
            collapseBranch.setVisible(isBranch);
            separator.setVisible(!root);
            rename.setVisible(!root);
            duplicate.setVisible(!root);
            copySeparator.setVisible(true);
            copyName.setVisible(true);
            copyUrl.setVisible(isRequest);
            copyPath.setVisible(!root);
            copyFilePath.setVisible(root);
            copyCurl.setVisible(isRequest);
            mockRequest.setVisible(isRequest);
            settingsSeparator.setVisible(root || isFolder);
            importEndpoints.setVisible(root);
            exportProject.setVisible(root);
            projectSettings.setVisible(root);
            projectDoctor.setVisible(root);
            folderSettings.setVisible(isFolder);
            deleteSeparator.setVisible(true);
            closeProjectItem.setVisible(root);
            delete.setVisible(!root);
            deleteProject.setVisible(root);
            removeFromWorkspace.setVisible(false);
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
            openItemMenu.setVisible(false);
            runRequest.setVisible(false);
            createSeparator.setVisible(false);
            newRequest.setVisible(false);
            importCurl.setVisible(false);
            newScenario.setVisible(false);
            newFolder.setVisible(false);
            branchSeparator.setVisible(false);
            expandBranch.setVisible(false);
            collapseBranch.setVisible(false);
            separator.setVisible(false);
            rename.setVisible(false);
            duplicate.setVisible(false);
            copySeparator.setVisible(false);
            copyName.setVisible(false);
            copyUrl.setVisible(false);
            copyPath.setVisible(false);
            copyFilePath.setVisible(false);
            copyCurl.setVisible(false);
            mockRequest.setVisible(false);
            settingsSeparator.setVisible(false);
            importEndpoints.setVisible(false);
            projectSettings.setVisible(false);
            projectDoctor.setVisible(false);
            folderSettings.setVisible(false);
            deleteSeparator.setVisible(false);
            closeProjectItem.setVisible(false);
            delete.setVisible(false);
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
            TreeFilter.Criteria current = criteria();
            if (isRoot(node) || current.isFilterActive() || current.isSorted()) {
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
