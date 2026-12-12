package io.github.itech_mm.apiro.ui.search;

import io.github.itech_framework.java_fx.ui.dialog.AbstractFxDialog;
import io.github.itech_framework.java_fx.utils.FxThread;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.WorkspaceViewState;
import io.github.itech_mm.apiro.ui.page.environments.EnvironmentsDraft;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Category;
import io.github.itech_mm.apiro.ui.search.SearchIndex.CommandSpec;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Entry;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Match;
import io.github.itech_mm.apiro.ui.search.SearchIndex.ParsedQuery;
import io.github.itech_mm.apiro.ui.search.SearchIndex.ProjectSource;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Range;
import io.github.itech_mm.apiro.ui.search.SearchIndex.ScopeKind;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import javafx.stage.Window;

public final class SearchDialog extends AbstractFxDialog {

    public record PaletteCommand(String id, String badge, String badgeStyle, String title, String detail,
                                 String shortcut, String keywords, Runnable action) {
        CommandSpec toSpec() {
            return new CommandSpec(id, badge, badgeStyle, title, detail, shortcut, keywords);
        }
    }

    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final String SETTINGS_STYLESHEET = "/static/css/settings.css";
    private static final int RESULT_LIMIT = 80;
    private static final int MAX_RECENT = 10;
    private static final double DIALOG_WIDTH = 720;
    private static final double DIALOG_HEIGHT = 530;
    private static final double ROW_HEIGHT = 38;
    private static final AtomicReference<SearchDialog> CURRENT = new AtomicReference<>();
    private static final Deque<String> RECENT_KEYS = new ArrayDeque<>();

    private final ProjectSession session;
    private final WorkspaceViewState viewState;
    private final EnvironmentsDraft environmentsDraft;
    private final Navigation navigation;
    private final AppStatus status;
    private final List<Entry> entries;
    private final Map<String, Runnable> commandActions;
    private final int commandCount;
    private final String activeProjectId;

    private final ToggleGroup categoryGroup = new ToggleGroup();
    private final Label headerTitle = new Label("Search");
    private final Label headerSubtitle = new Label();
    private final Label modeChip = new Label();
    private final TextField queryField = new TextField();
    private final Button clearButton = new Button();
    private final ListView<Match> dropdown = new ListView<>();
    private final Label placeholder = new Label();
    private final Label countLabel = new Label();
    private boolean currentQueryEmpty = true;
    private double dragOffsetX;
    private double dragOffsetY;

    private SearchDialog(Stage owner, ProjectSession session, WorkspaceViewState viewState,
                         EnvironmentsDraft environmentsDraft, Navigation navigation, AppStatus status,
                         List<PaletteCommand> commands, String initialQuery) {
        super(owner, 0);
        this.session = session;
        this.viewState = viewState;
        this.environmentsDraft = environmentsDraft;
        this.navigation = navigation;
        this.status = status;
        configureAnimation(0.99, 0);
        if (owner != null && owner.getScene() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-mode")) {
            rootPane.getStyleClass().add("dark-mode");
        }
        OpenProject active = session.activeProperty().get();
        this.activeProjectId = active == null ? "" : active.id();
        List<PaletteCommand> safeCommands = commands == null ? List.of() : commands;
        this.commandActions = new HashMap<>();
        List<CommandSpec> specs = new ArrayList<>(safeCommands.size());
        for (PaletteCommand command : safeCommands) {
            if (command == null || command.id() == null || command.id().isBlank()) {
                continue;
            }
            specs.add(command.toSpec());
            if (command.action() != null) {
                commandActions.put(command.id(), command.action());
            }
        }
        this.commandCount = specs.size();
        this.entries = SearchIndex.index(buildSources(session), specs);

        VBox container = new VBox();
        container.getStyleClass().addAll("alert-container", "search-dialog");
        container.setPrefWidth(DIALOG_WIDTH);
        container.setMaxWidth(DIALOG_WIDTH);
        container.setPrefHeight(DIALOG_HEIGHT);
        container.setMaxHeight(DIALOG_HEIGHT);

        ListView<Match> list = buildDropdown();
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox body = new VBox(buildHeader(), buildTabs(), buildSearchBar(), list);
        VBox.setVgrow(body, Priority.ALWAYS);
        container.getChildren().addAll(body, buildFooter());
        container.setOnMouseClicked(event -> event.consume());
        rootPane.setOnMouseClicked(event -> close());
        rootPane.getChildren().add(container);

        applyStylesheets(List.of(
                SearchDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                SearchDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                SearchDialog.class.getResource(SETTINGS_STYLESHEET).toExternalForm()));

        attachEvents(container);
        String initial = initialQuery == null ? "" : initialQuery;
        if (!initial.isEmpty()) {
            queryField.setText(initial);
        } else {
            refreshResults();
        }
        Platform.runLater(() -> focusQueryField(initial));
    }

    public static void open(Window owner, ProjectSession session, WorkspaceViewState viewState,
                            EnvironmentsDraft environmentsDraft, Navigation navigation, AppStatus status) {
        open(owner, session, viewState, environmentsDraft, navigation, status, List.of(), "");
    }

    public static void open(Window owner, ProjectSession session, WorkspaceViewState viewState,
                            EnvironmentsDraft environmentsDraft, Navigation navigation, AppStatus status,
                            List<PaletteCommand> commands, String initialQuery) {
        SearchDialog existing = CURRENT.get();
        if (existing != null) {
            Platform.runLater(() -> existing.applyInitialQuery(initialQuery));
            return;
        }
        Stage stage = owner instanceof Stage s ? s : null;
        FxThread.call(() -> {
            SearchDialog dialog = new SearchDialog(stage, session, viewState, environmentsDraft, navigation, status,
                    commands, initialQuery);
            dialog.showAndWait();
            return null;
        });
    }

    private void applyInitialQuery(String initialQuery) {
        String next = initialQuery == null ? "" : initialQuery;
        queryField.setText(next);
        focusQueryField(next);
    }

    private void focusQueryField(String initial) {
        queryField.requestFocus();
        if (initial != null && !initial.isEmpty()) {
            queryField.positionCaret(queryField.getLength());
        } else {
            queryField.selectAll();
        }
    }

    @Override
    protected void beforeShow() {
        CURRENT.set(this);
    }

    @Override
    protected void afterClosed() {
        CURRENT.compareAndSet(this, null);
    }

    private HBox buildHeader() {
        Region searchIcon = new Region();
        searchIcon.getStyleClass().addAll("icon", "icon-search");
        headerTitle.getStyleClass().add("settings-header-title");
        headerSubtitle.getStyleClass().add("settings-header-subtitle");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button closeButton = new Button();
        closeButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        Region closeIcon = new Region();
        closeIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        closeButton.setGraphic(closeIcon);
        closeButton.setTooltip(new Tooltip("Close (Esc)"));
        closeButton.setFocusTraversable(false);
        closeButton.setOnAction(event -> close());
        HBox header = new HBox(8, searchIcon, headerTitle, headerSubtitle, spacer, closeButton);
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

    private HBox buildTabs() {
        HBox tabs = new HBox(2);
        tabs.getStyleClass().add("search-tabs");
        tabs.setAlignment(Pos.CENTER_LEFT);
        for (Category category : Category.values()) {
            ToggleButton button = new ToggleButton(category.label());
            button.getStyleClass().add("search-tab");
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setToggleGroup(categoryGroup);
            button.setUserData(category);
            button.setFocusTraversable(false);
            button.setOnAction(event -> {
                button.setSelected(true);
                stripLeadingModePrefix();
                refreshResults();
                queryField.requestFocus();
                queryField.positionCaret(queryField.getLength());
            });
            tabs.getChildren().add(button);
        }
        if (!categoryGroup.getToggles().isEmpty()) {
            categoryGroup.selectToggle(categoryGroup.getToggles().get(0));
        }
        return tabs;
    }

    private HBox buildSearchBar() {
        Region searchIcon = new Region();
        searchIcon.getStyleClass().addAll("icon", "icon-search");

        modeChip.getStyleClass().add("search-mode-chip");
        modeChip.setMinWidth(Region.USE_PREF_SIZE);
        modeChip.setVisible(false);
        modeChip.setManaged(false);

        queryField.getStyleClass().add("search-field");
        queryField.setPromptText("Search requests, scenarios, environments, variables, or type > for commands...");
        HBox.setHgrow(queryField, Priority.ALWAYS);
        queryField.textProperty().addListener((obs, oldValue, newValue) -> {
            boolean hasText = newValue != null && !newValue.isEmpty();
            clearButton.setVisible(hasText);
            clearButton.setManaged(hasText);
            refreshResults();
        });

        Region clearIcon = new Region();
        clearIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
        clearButton.getStyleClass().addAll("icon-button", "icon-button-sm");
        clearButton.setGraphic(clearIcon);
        clearButton.setFocusTraversable(false);
        clearButton.setVisible(false);
        clearButton.setManaged(false);
        clearButton.setOnAction(event -> {
            queryField.clear();
            queryField.requestFocus();
        });

        HBox row = new HBox(8, searchIcon, modeChip, queryField, clearButton);
        row.getStyleClass().add("search-input-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private ListView<Match> buildDropdown() {
        dropdown.getStyleClass().add("search-dropdown");
        dropdown.setFixedCellSize(ROW_HEIGHT);
        dropdown.setMinHeight(0);
        dropdown.setMaxHeight(Double.MAX_VALUE);
        dropdown.setFocusTraversable(false);
        placeholder.getStyleClass().add("settings-page-hint");
        dropdown.setPlaceholder(placeholder);
        dropdown.setCellFactory(view -> new SearchCell(() -> currentQueryEmpty, SearchDialog::isRecent));
        dropdown.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                Match selected = dropdown.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    openMatch(selected);
                }
            }
        });
        return dropdown;
    }

    private HBox buildFooter() {
        Label hint = new Label("↑↓ Navigate   ↵ Open / Run   Tab Filter   > Commands   @ Env   $ Var   Esc Close");
        hint.getStyleClass().add("search-footer-hint");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        countLabel.getStyleClass().add("search-footer-count");
        HBox footer = new HBox(8, hint, spacer, countLabel);
        footer.getStyleClass().add("search-footer");
        footer.setAlignment(Pos.CENTER_LEFT);
        return footer;
    }

    private void attachEvents(VBox container) {
        rootPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });
        container.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN) {
                moveSelection(1);
                event.consume();
            } else if (event.getCode() == KeyCode.UP) {
                moveSelection(-1);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                Match selected = dropdown.getSelectionModel().getSelectedItem();
                if (selected == null && !dropdown.getItems().isEmpty()) {
                    selected = dropdown.getItems().get(0);
                }
                if (selected != null) {
                    openMatch(selected);
                }
                event.consume();
            } else if (event.getCode() == KeyCode.TAB) {
                cycleCategory(event.isShiftDown() ? -1 : 1);
                event.consume();
            }
        });
    }

    private void moveSelection(int delta) {
        int size = dropdown.getItems().size();
        if (size == 0) {
            return;
        }
        int current = dropdown.getSelectionModel().getSelectedIndex();
        int next = current < 0 ? 0 : (current + delta + size) % size;
        dropdown.getSelectionModel().select(next);
        dropdown.scrollTo(next);
    }

    private void cycleCategory(int delta) {
        List<Toggle> toggles = categoryGroup.getToggles();
        if (toggles.isEmpty()) {
            return;
        }
        stripLeadingModePrefix();
        int current = toggles.indexOf(categoryGroup.getSelectedToggle());
        int next = (Math.max(0, current) + delta + toggles.size()) % toggles.size();
        categoryGroup.selectToggle(toggles.get(next));
        refreshResults();
        queryField.requestFocus();
        queryField.positionCaret(queryField.getLength());
    }

    private void stripLeadingModePrefix() {
        String raw = queryField.getText();
        ParsedQuery parsed = SearchIndex.parseQuery(raw, selectedCategory());
        if (parsed.prefixed()) {
            queryField.setText(parsed.query());
        }
    }

    private Category selectedCategory() {
        Toggle selected = categoryGroup.getSelectedToggle();
        return selected != null && selected.getUserData() instanceof Category category ? category : Category.ALL;
    }

    private void refreshResults() {
        Category category = selectedCategory();
        String query = queryField.getText();
        ParsedQuery parsed = SearchIndex.parseQuery(query, category);
        currentQueryEmpty = parsed.query().isEmpty();
        updateModeChrome(parsed);

        List<Match> results = SearchIndex.search(entries, category, query, activeProjectId, recentKeys(), RESULT_LIMIT);
        dropdown.getItems().setAll(results);
        if (parsed.category() == Category.COMMAND) {
            placeholder.setText(commandCount == 0 ? "No commands available." : "No matching commands.");
        } else if (entries.isEmpty()) {
            placeholder.setText("Open or create a project, or type > for commands.");
        } else {
            placeholder.setText("No matching items across open projects.");
        }
        if (!results.isEmpty()) {
            dropdown.getSelectionModel().select(0);
            dropdown.scrollTo(0);
        }
        String unit = parsed.category() == Category.COMMAND ? "command" : "match";
        String plural = parsed.category() == Category.COMMAND ? "commands" : "matches";
        countLabel.setText(results.size() == RESULT_LIMIT
                ? RESULT_LIMIT + "+ " + plural
                : results.size() + " " + (results.size() == 1 ? unit : plural));
    }

    private void updateModeChrome(ParsedQuery parsed) {
        boolean commandMode = parsed.category() == Category.COMMAND;
        headerTitle.setText(commandMode ? "Command Palette" : "Search");
        if (commandMode) {
            headerSubtitle.setText(commandCount + (commandCount == 1 ? " command" : " commands")
                    + " · Type to filter");
            queryField.setPromptText("Type a command, action, environment, or theme...");
        } else {
            int projectCount = session.projects().size();
            String projectsText = projectCount == 1 ? "1 open project" : projectCount + " open projects";
            headerSubtitle.setText(projectsText + " · Type > for commands");
            queryField.setPromptText("Search requests, scenarios, environments, variables, or type > for commands...");
        }

        modeChip.getStyleClass().setAll("search-mode-chip");
        if (parsed.prefixed()) {
            modeChip.setText(parsed.prefix() + " " + parsed.category().label());
            if (parsed.category() == Category.ENVIRONMENT) {
                modeChip.getStyleClass().add("search-mode-env");
            } else if (parsed.category() == Category.VARIABLE) {
                modeChip.getStyleClass().add("search-mode-var");
            }
            modeChip.setVisible(true);
            modeChip.setManaged(true);
        } else {
            modeChip.setVisible(false);
            modeChip.setManaged(false);
        }
    }

    private void openMatch(Match match) {
        if (match == null) {
            return;
        }
        Entry entry = match.entry();
        recordRecent(entry);
        close();
        switch (entry.category()) {
            case COMMAND -> {
                Runnable action = commandActions.get(entry.itemId());
                if (action != null) {
                    Platform.runLater(action);
                }
            }
            case REQUEST, SCENARIO -> {
                session.selectRequest(entry.projectId(), entry.itemId());
                navigation.go(Pages.WORKSPACE);
            }
            case FOLDER, PROJECT -> {
                viewState.treeVisibleProperty().set(true);
                viewState.requestReveal(entry.itemId());
                session.activateProject(entry.projectId());
                navigation.go(Pages.WORKSPACE);
            }
            case ENVIRONMENT -> {
                if (environmentsDraft != null) {
                    environmentsDraft.requestTarget(entry.projectId(), entry.environmentId());
                }
                navigation.go(Pages.ENVIRONMENTS);
            }
            case VARIABLE -> openVariable(entry);
            case ALL -> {
            }
        }
    }

    private void openVariable(Entry entry) {
        if (entry.scopeKind() == ScopeKind.ENVIRONMENT) {
            if (environmentsDraft != null) {
                environmentsDraft.requestTarget(entry.projectId(), entry.environmentId());
            }
            navigation.go(Pages.ENVIRONMENTS);
            return;
        }
        if (entry.scopeKind() == ScopeKind.SCENARIO) {
            session.selectRequest(entry.projectId(), entry.itemId());
            navigation.go(Pages.WORKSPACE);
            return;
        }
        viewState.treeVisibleProperty().set(true);
        viewState.requestReveal(entry.itemId());
        session.activateProject(entry.projectId());
        navigation.go(Pages.WORKSPACE);
        if (status != null) {
            status.show("Variable ${" + entry.title() + "} in " + entry.location());
        }
    }

    private static void recordRecent(Entry entry) {
        String key = SearchIndex.entryKey(entry);
        if (key.isEmpty()) {
            return;
        }
        RECENT_KEYS.remove(key);
        RECENT_KEYS.addFirst(key);
        while (RECENT_KEYS.size() > MAX_RECENT) {
            RECENT_KEYS.removeLast();
        }
    }

    private static List<String> recentKeys() {
        return List.copyOf(RECENT_KEYS);
    }

    private static boolean isRecent(Entry entry) {
        return !RECENT_KEYS.isEmpty() && RECENT_KEYS.contains(SearchIndex.entryKey(entry));
    }

    private static List<ProjectSource> buildSources(ProjectSession session) {
        List<ProjectSource> sources = new ArrayList<>();
        for (OpenProject open : session.projects()) {
            sources.add(new ProjectSource(open.project(), open.environmentIdProperty().get()));
        }
        return sources;
    }

    private static final class SearchCell extends ListCell<Match> {

        private final BooleanSupplier showRecent;
        private final Predicate<Entry> recentPredicate;
        private final HBox row = new HBox(10);
        private final StackPane badgeHost = new StackPane();
        private final Label badgeLabel = new Label();
        private final Region folderIcon = new Region();
        private final TextFlow titleFlow = new TextFlow();
        private final Label detailLabel = new Label();
        private final Region spacer = new Region();
        private final Label recentLabel = new Label("Recent");
        private final Label shortcutLabel = new Label();
        private final Label locationLabel = new Label();

        private SearchCell(BooleanSupplier showRecent, Predicate<Entry> recentPredicate) {
            this.showRecent = showRecent;
            this.recentPredicate = recentPredicate;
            row.getStyleClass().add("search-row");
            row.setAlignment(Pos.CENTER_LEFT);

            badgeHost.getStyleClass().add("search-badge-host");
            badgeHost.setAlignment(Pos.CENTER);
            folderIcon.getStyleClass().addAll("icon", "icon-folder", "icon-sm", "icon-muted");

            titleFlow.getStyleClass().add("search-title-flow");
            detailLabel.getStyleClass().add("search-detail");
            detailLabel.setMinWidth(0);
            detailLabel.setMaxWidth(240);

            HBox.setHgrow(spacer, Priority.ALWAYS);

            recentLabel.getStyleClass().add("search-recent-tag");
            recentLabel.setMinWidth(Region.USE_PREF_SIZE);

            shortcutLabel.setMinWidth(Region.USE_PREF_SIZE);

            locationLabel.getStyleClass().add("search-location");
            locationLabel.setMinWidth(Region.USE_PREF_SIZE);
            locationLabel.setMaxWidth(210);

            row.getChildren().addAll(badgeHost, titleFlow, detailLabel, spacer, recentLabel, shortcutLabel, locationLabel);
        }

        @Override
        protected void updateItem(Match item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Entry entry = item.entry();
            updateBadge(entry);
            updateTitle(entry.title(), item.titleRanges());
            boolean hasDetail = !entry.detail().isBlank();
            detailLabel.setText(entry.detail());
            detailLabel.setVisible(hasDetail);
            detailLabel.setManaged(hasDetail);

            boolean recent = showRecent.getAsBoolean() && recentPredicate.test(entry);
            recentLabel.setVisible(recent);
            recentLabel.setManaged(recent);

            if (entry.category() == Category.COMMAND) {
                locationLabel.setVisible(false);
                locationLabel.setManaged(false);
                boolean hasShortcut = !entry.location().isBlank();
                shortcutLabel.setText(entry.location());
                shortcutLabel.getStyleClass().setAll(
                        "Active".equals(entry.location()) ? "search-active-pill" : "search-shortcut-pill");
                shortcutLabel.setVisible(hasShortcut);
                shortcutLabel.setManaged(hasShortcut);
            } else {
                shortcutLabel.setVisible(false);
                shortcutLabel.setManaged(false);
                boolean hasLocation = !entry.location().isBlank();
                locationLabel.setText(entry.location());
                locationLabel.setVisible(hasLocation);
                locationLabel.setManaged(hasLocation);
            }
            setGraphic(row);
        }

        private void updateBadge(Entry entry) {
            if (entry.category() == Category.FOLDER) {
                badgeHost.getChildren().setAll(folderIcon);
                return;
            }
            badgeLabel.getStyleClass().setAll("method-text", entry.badgeStyle());
            badgeLabel.setText(entry.badge());
            badgeHost.getChildren().setAll(badgeLabel);
        }

        private void updateTitle(String title, List<Range> ranges) {
            titleFlow.getChildren().clear();
            String shown = title.length() > 46 ? title.substring(0, 43) + "..." : title;
            if (ranges.isEmpty()) {
                Text plain = new Text(shown);
                plain.getStyleClass().add("search-title");
                titleFlow.getChildren().add(plain);
                return;
            }
            int limit = title.length() > 46 ? 43 : title.length();
            int cursor = 0;
            for (Range range : ranges) {
                int start = Math.max(cursor, Math.min(range.start(), limit));
                int end = Math.max(start, Math.min(range.end(), limit));
                if (start > cursor) {
                    Text before = new Text(shown.substring(cursor, start));
                    before.getStyleClass().add("search-title");
                    titleFlow.getChildren().add(before);
                }
                if (end > start) {
                    Text hit = new Text(shown.substring(start, end));
                    hit.getStyleClass().addAll("search-title", "search-match");
                    titleFlow.getChildren().add(hit);
                }
                cursor = end;
            }
            if (cursor < shown.length()) {
                Text tail = new Text(shown.substring(cursor));
                tail.getStyleClass().add("search-title");
                titleFlow.getChildren().add(tail);
            }
        }
    }
}
