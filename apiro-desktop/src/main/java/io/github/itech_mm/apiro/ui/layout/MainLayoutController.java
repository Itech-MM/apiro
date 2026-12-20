package io.github.itech_mm.apiro.ui.layout;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.github.itech_framework.code_editor.CodeEditor;
import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.Router;
import io.github.itech_framework.java_fx.loader.FxControllerLoader;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_mm.apiro.ApiroMain;
import io.github.itech_framework.java_fx.ui.layout.LayoutController;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.RecentProjects;
import io.github.itech_mm.apiro.service.http.RequestRunService;
import io.github.itech_mm.apiro.service.project.ProjectDoctor;
import io.github.itech_mm.apiro.service.project.ProjectImporter;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.session.ProjectSlot;
import io.github.itech_mm.apiro.ui.AppCommands;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.CurrentRequestRows;
import io.github.itech_mm.apiro.ui.EditorCursor;
import io.github.itech_mm.apiro.ui.Navigation;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.RunCommand;
import io.github.itech_mm.apiro.ui.Subscriptions;
import io.github.itech_mm.apiro.ui.WorkspaceViewState;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.ui.component.CurlImportDialog;
import io.github.itech_mm.apiro.ui.component.EnvironmentEditorView;
import io.github.itech_mm.apiro.ui.component.KeyValueTableView;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import io.github.itech_mm.apiro.ui.page.environments.EnvironmentsDraft;
import io.github.itech_mm.apiro.ui.page.mcp.McpController;
import io.github.itech_mm.apiro.ui.page.mcp.McpProposalNotifier;
import io.github.itech_mm.apiro.ui.search.SearchDialog;
import io.github.itech_mm.apiro.ui.search.SearchDialog.PaletteCommand;
import io.github.itech_mm.apiro.ui.settings.AppSettingsDialog;
import io.github.itech_mm.apiro.ui.settings.DoctorDialog;
import io.github.itech_mm.apiro.ui.settings.ExportProjectDialog;
import io.github.itech_mm.apiro.ui.settings.McpLicenseAccess;
import io.github.itech_mm.apiro.ui.settings.NewProjectDialog;
import io.github.itech_mm.apiro.ui.settings.ProjectImportProgressDialog;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.SetChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.StringConverter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import io.github.itech_mm.apiro.service.app.AppBuildInfo;
import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;
import io.github.itech_mm.apiro.service.project.SampleProjectFactory;
import io.github.itech_mm.apiro.service.update.UpdateCheckService;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.CheckResult;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseInfo;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.Status;
import io.github.itech_mm.apiro.ui.help.AboutDialog;
import io.github.itech_mm.apiro.ui.help.ExternalLinks;
import io.github.itech_mm.apiro.ui.help.KeyboardShortcutsDialog;
import io.github.itech_mm.apiro.ui.help.LogViewerDialog;
import io.github.itech_mm.apiro.ui.help.SpotlightTourOverlay;
import io.github.itech_mm.apiro.ui.help.SpotlightTourOverlay.TourStep;
import io.github.itech_mm.apiro.ui.help.UpdateDialog;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@FxController
public class MainLayoutController extends LayoutController implements Routable {

	private static final String RAIL_ACTIVE = "rail-active";
	private static final String SAVE_FAILED = "save-failed";
	private static final String EXTENSION = ".apiro.json";
	private static final String STATUS_WARNING = "status-warning";
	private static final String QUICK_OPEN = "quick-open";
	private static final Logger LOG = LogManager.getLogger(MainLayoutController.class);

	@FXML
	private StackPane windowRoot;

	@FXML
	private BorderPane rootPane;

	@FXML
	private VBox rail;

	@FXML
	private HBox envBox;

	@FXML
	private Button updateBadgeButton;

	@FXML
	private MenuItem shortcutsItem;

	@FXML
	private StackPane contentContainer;

	@FXML
	private Label statusLabel;

	@FXML
	private Label saveStateLabel;

	@FXML
	private Label cursorLabel;

	@FXML
	private Label mockBadgeLabel;

	@FXML
	private Label envStatusLabel;

	@FXML
	private Label tlsLabel;

	@FXML
	private Label cookiesLabel;

	@FXML
	private ComboBox<Environment> envCombo;

	@FXML
	private Region envDot;

	@FXML
	private Button runButton;

	@FXML
	private Button stopButton;

	@FXML
	private Button quickSettingsButton;

	@FXML
	private MenuItem quickSettingsItem;

	@FXML
	private Button searchButton;

	@FXML
	private Button settingsButton;


	@FXML
	private Button requestsRailButton;

	@FXML
	private Button historyRailButton;

	@FXML
	private Button environmentsRailButton;

	@FXML
	private Button mocksRailButton;

	@FXML
	private Separator mcpRailSeparator;

	@FXML
	private Button mcpRailButton;

	private McpProposalNotifier mcpProposalNotifier;
	private Window mcpFocusWindow;
	private ChangeListener<Boolean> mcpFocusListener;
	private String lastMcpStateSignature = "";

	@FXML
	private MenuItem mcpViewMenuItem;

	@FXML
	private Label projectTitleLabel;

	@FXML
	private MenuItem newProjectItem;

	@FXML
	private MenuItem openProjectItem;

	@FXML
	private MenuItem importProjectItem;

	@FXML
	private MenuItem exportProjectItem;

	@FXML
	private MenuItem newRequestItem;

	@FXML
	private MenuItem newFolderItem;

	@FXML
	private MenuItem importCurlItem;

	@FXML
	private MenuItem doctorItem;

	@FXML
	private MenuItem saveItem;

	@FXML
	private MenuItem exitItem;

	@FXML
	private MenuItem runItem;

	@FXML
	private MenuItem stopItem;

	@FXML
	private Menu recentMenu;

	@FXML
	private MenuItem toggleSidebarItem;

	@FXML
	private MenuItem toggleSplitItem;

	@FXML
	private MenuItem findItem;

	@FXML
	private MenuItem commandPaletteItem;

	@Use
	private Router router;

	@Use
	private ProjectSession session;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<AuthEditorView> authEditors;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<KeyValueTableView> keyValueTables;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<EnvironmentEditorView> environmentEditors;

	@Use
	private RequestRunService runService;

	@Use
	private RunCommand runCommand;

	@Use
	private AppCommands commands;

	@Use
	private RecentProjects recents;

	@Use
	private AppStatus status;

	@Use
	private Navigation navigation;

	@Use
	private WorkspaceViewState viewState;

	@Use
	private AppSettings appSettings;

	@Use
	private EnvironmentsDraft environmentsDraft;

	@Use
	private CurrentRequestRows currentRows;

	private final Subscriptions subscriptions = new Subscriptions();
	private final Set<String> doctorPromptedProjects = new HashSet<>();
	private final Runnable newProjectCommand = this::onNewProject;
	private final Runnable openProjectCommand = this::onOpenProject;
	private final Runnable importProjectCommand = this::onImportProject;
	private final Runnable exportProjectCommand = this::onExportProject;
	private StackPane dropOverlay;
	private final Runnable saveCommand = this::onSave;
	private final Runnable searchCommand = this::onSearch;
	private final Runnable commandPaletteCommand = this::onCommandPalette;
	private final Runnable toggleSidebarCommand = this::onToggleSidebar;
	private final Runnable toggleSplitCommand = this::onToggleSplitLayout;
	private final Runnable shortcutsCommand = this::onKeyboardShortcuts;
	private final Runnable startTourCommand = this::onStartTour;
	private final Runnable loadSampleCommand = this::onLoadSampleProject;
	private final Runnable viewLogsCommand = this::onViewLogs;
	private final Runnable checkUpdatesCommand = this::onCheckUpdates;
	private CheckResult discoveredUpdate;
	private PauseTransition startupTourTimer;
	private PauseTransition startupUpdateTimer;
	private final Runnable beforeSendOpener = this::openBeforeSend;
	private final Runnable afterResponseOpener = this::openAfterResponse;

	private boolean syncingEnvironment;
	private QuickSettingsPanel quickPanel;
	private SplitPane quickSplit;
	private double quickWidth = QuickSettingsPanel.DEFAULT_WIDTH;
	private boolean placingQuickDivider;
	private CodeEditor trackedEditor;
	private Scene trackedScene;
	private final ChangeListener<Integer> caretListener = (obs, oldValue, newValue) -> refreshCursor();
	private final ChangeListener<String> editorTextListener = (obs, oldValue, newValue) -> refreshCursor();
	private final ChangeListener<Scene> editorSceneListener = (obs, oldValue, newValue) -> {
		if (newValue == null) {
			detachTrackedEditor(true);
		}
	};
	private final ChangeListener<Node> focusOwnerListener = (obs, oldNode, newNode) -> onFocusOwnerChanged(newNode);
	private final Map<String, CachedPage> cachedPages = new LinkedHashMap<>();
	private final Consumer<String> pageSwitcher = this::switchPage;
	private boolean initialPageRecorded;

	private static final class CachedPage {
		private final Parent root;
		private final Object controller;

		private CachedPage(Parent root, Object controller) {
			this.root = root;
			this.controller = controller;
		}
	}

	@Override
	public void setContent(Parent content) {
		if (!initialPageRecorded && navigation != null) {
			initialPageRecorded = true;
			cachedPages.put(navigation.current(), new CachedPage(content, null));
		}
		installContent(content);
	}

	private void installContent(Parent content) {
		contentContainer.getChildren().setAll(content);
		if (dropOverlay != null) {
			contentContainer.getChildren().add(dropOverlay);
		}
	}

	private void switchPage(String page) {
		CachedPage cached = cachedPages.get(page);
		if (cached == null) {
			String fxml = fxmlPathFor(page);
			if (fxml == null) {
				return;
			}
			try {
				FxControllerLoader.Result<Parent, Object> loaded = FxControllerLoader.loadWithResult(ApiroMain.class, fxml);
				cached = new CachedPage(loaded.getRoot(), loaded.getController());
				cachedPages.put(page, cached);
				installContent(cached.root);
				if (cached.controller instanceof Routable routable) {
					routable.onNavigate(null);
				}
			} catch (Exception error) {
				LOG.error("Failed to load page {}", page, error);
				return;
			}
		} else {
			installContent(cached.root);
		}
		syncRail();
	}

	private static String fxmlPathFor(String page) {
		return switch (page) {
		case Pages.WORKSPACE -> "/views/workspace-view.fxml";
		case Pages.ENVIRONMENTS -> "/views/page/environments-view.fxml";
		case Pages.HISTORY -> "/views/page/history-view.fxml";
		case Pages.MOCKS -> "/views/page/mocks-view.fxml";
		case Pages.MCP -> "/views/page/mcp-view.fxml";
		default -> null;
		};
	}

	@Override
	public Parent getContentContainer() {
		return contentContainer;
	}

	@Override
	public void onLayoutLoaded() {
		setupEnvironments();
		stopButton.setDisable(true);
		runButton.setTooltip(new Tooltip("Run request (Ctrl+Enter)"));
		stopButton.setTooltip(new Tooltip("Stop"));
		searchButton.setTooltip(new Tooltip("Search & Command Palette (Ctrl+K / Ctrl+Shift+P)"));
		settingsButton.setTooltip(new Tooltip("Settings"));
		requestsRailButton.setTooltip(new Tooltip("Requests"));
		historyRailButton.setTooltip(new Tooltip("History"));
		environmentsRailButton.setTooltip(new Tooltip("Environments"));
		mocksRailButton.setTooltip(new Tooltip("Mocks"));
		mcpRailButton.setTooltip(new Tooltip("MCP"));
		Tooltip.install(mockBadgeLabel, new Tooltip("Mock environment active: requests run against mock rules instead of the real network"));
		Tooltip.install(envStatusLabel, new Tooltip("Switch environment"));
		statusLabel.textProperty().bind(status.messageProperty());
		subscriptions.on(session.treeVersionProperty(), (obs, oldValue, newValue) -> syncEnvironments(session.project()));
		subscriptions.on(session.activeProperty(), (obs, oldValue, newValue) -> syncEnvironments(session.project()));
		subscriptions.on(session.environmentIdProperty(), (obs, oldValue, newValue) -> syncEnvironments(session.project()));
		subscriptions.on(runService.runningIds(), (SetChangeListener<String>) change -> refreshRunState());
		subscriptions.on(session.selectedRequestIdProperty(), (obs, oldId, newId) -> refreshRunState());
		viewState.treeVisibleProperty().set(appSettings.isSidebarVisible());
		subscriptions.on(viewState.treeVisibleProperty(), (obs, oldValue, newValue) -> {
			appSettings.setSidebarVisible(Boolean.TRUE.equals(newValue));
			syncRail();
		});
		setupMenu();
		setupSaveState();
		setupStatusToggles();
		setupQuickPanel();
		setupCursorTracker();
		setupFileDrop();

		subscriptions.on(recents.items(), (ListChangeListener<Path>) change -> rebuildRecentMenu());
		rebuildRecentMenu();

		syncEnvironments(session.project());
		refreshRunState();
		syncMcpAccess();
		bindMcpFocusRefresh();
		startMcpProposalNotifier();
		syncRail();
		navigation.registerHost(pageSwitcher);

		Platform.runLater(session::restore);
		scheduleFirstRunTour();
		scheduleStartupUpdateCheck();
	}

	@Override
	public void dispose() {
		stopMcpProposalNotifier();
		unbindMcpFocusRefresh();
		navigation.unregisterHost(pageSwitcher);
		for (CachedPage page : cachedPages.values()) {
			if (page.controller != null) {
				FxControllerLoader.dispose(page.controller);
			}
		}
		cachedPages.clear();
		if (quickPanel != null) {
			if (quickSplit != null) {
				appSettings.setQuickPanelWidth(quickWidth);
			}
			currentRows.clearOpener(beforeSendOpener);
			currentRows.clearAfterResponseOpener(afterResponseOpener);
			quickPanel.dispose();
		}
		detachTrackedEditor(false);
		attachScene(null);
		subscriptions.close();
		statusLabel.textProperty().unbind();
		commands.unregister(Command.NEW_PROJECT, newProjectCommand);
		commands.unregister(Command.OPEN_PROJECT, openProjectCommand);
		commands.unregister(Command.IMPORT_PROJECT, importProjectCommand);
		commands.unregister(Command.EXPORT_PROJECT, exportProjectCommand);
		commands.unregister(Command.SAVE, saveCommand);
		commands.unregister(Command.SEARCH, searchCommand);
		commands.unregister(Command.COMMAND_PALETTE, commandPaletteCommand);
		commands.unregister(Command.TOGGLE_SIDEBAR, toggleSidebarCommand);
		if (startupTourTimer != null) {
			startupTourTimer.stop();
		}
		if (startupUpdateTimer != null) {
			startupUpdateTimer.stop();
		}
		commands.unregister(Command.TOGGLE_SPLIT, toggleSplitCommand);
		commands.unregister(Command.KEYBOARD_SHORTCUTS, shortcutsCommand);
		commands.unregister(Command.START_TOUR, startTourCommand);
		commands.unregister(Command.LOAD_SAMPLE_PROJECT, loadSampleCommand);
		commands.unregister(Command.VIEW_LOGS, viewLogsCommand);
		commands.unregister(Command.CHECK_UPDATES, checkUpdatesCommand);
	}

	private void setupMenu() {
		commands.register(Command.NEW_PROJECT, newProjectCommand);
		commands.register(Command.OPEN_PROJECT, openProjectCommand);
		commands.register(Command.IMPORT_PROJECT, importProjectCommand);
		commands.register(Command.EXPORT_PROJECT, exportProjectCommand);
		commands.register(Command.SAVE, saveCommand);
		commands.register(Command.SEARCH, searchCommand);
		commands.register(Command.COMMAND_PALETTE, commandPaletteCommand);
		commands.register(Command.TOGGLE_SIDEBAR, toggleSidebarCommand);
		commands.register(Command.TOGGLE_SPLIT, toggleSplitCommand);
		commands.register(Command.KEYBOARD_SHORTCUTS, shortcutsCommand);
		commands.register(Command.START_TOUR, startTourCommand);
		commands.register(Command.LOAD_SAMPLE_PROJECT, loadSampleCommand);
		commands.register(Command.VIEW_LOGS, viewLogsCommand);
		commands.register(Command.CHECK_UPDATES, checkUpdatesCommand);
		newProjectItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Shift+N"));
		openProjectItem.setAccelerator(KeyCombination.keyCombination("Shortcut+O"));
		newRequestItem.setAccelerator(KeyCombination.keyCombination("Shortcut+N"));
		saveItem.setAccelerator(KeyCombination.keyCombination("Shortcut+S"));
		toggleSidebarItem.setAccelerator(Command.TOGGLE_SIDEBAR.keyCombination());
		toggleSplitItem.setAccelerator(Command.TOGGLE_SPLIT.keyCombination());
		findItem.setAccelerator(KeyCombination.keyCombination("Shortcut+K"));
		commandPaletteItem.setAccelerator(Command.COMMAND_PALETTE.keyCombination());
		runItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Enter"));
		exitItem.setAccelerator(KeyCombination.keyCombination("Shortcut+Q"));
		if (shortcutsItem != null) {
			shortcutsItem.setAccelerator(Command.KEYBOARD_SHORTCUTS.keyCombination());
		}
		BooleanBinding noProject = session.projectProperty().isNull();
		saveItem.disableProperty().bind(noProject);
		newRequestItem.disableProperty().bind(noProject);
		newFolderItem.disableProperty().bind(noProject);
		importCurlItem.disableProperty().bind(noProject);
		doctorItem.disableProperty().bind(noProject);
		exportProjectItem.disableProperty().bind(noProject);
		subscriptions.on(session.projectProperty(), (obs, oldValue, newValue) -> refreshProjectTitle());
		subscriptions.on(session.selectedRequestIdProperty(), (obs, oldValue, newValue) -> refreshProjectTitle());
		subscriptions.on(session.structureProperty(), (obs, oldValue, newValue) -> refreshProjectTitle());
		refreshProjectTitle();
	}

	private void refreshProjectTitle() {
		Project project = session.project();
		projectTitleLabel.setText(project == null ? "No project open" : project.name());
	}

	private void setupSaveState() {
		saveStateLabel.visibleProperty().bind(session.projectProperty().isNotNull());
		saveStateLabel.managedProperty().bind(saveStateLabel.visibleProperty());
		subscriptions.on(session.saveErrorProperty(), (obs, oldValue, newValue) -> refreshSaveState(newValue));
		refreshSaveState(session.saveErrorProperty().get());
	}

	private void refreshSaveState(String error) {
		boolean failed = !error.isEmpty();
		saveStateLabel.setText(failed ? "Project not saved - click to retry" : "Project saved");
		saveStateLabel.getStyleClass().remove(SAVE_FAILED);
		if (failed) {
			saveStateLabel.getStyleClass().add(SAVE_FAILED);
		}
		saveStateLabel.setTooltip(new Tooltip(failed ? error : "Project changes are saved automatically"));
	}

	@FXML
	private void onSaveStateClicked() {
		if (!session.saveErrorProperty().get().isEmpty()) {
			onSave();
		}
	}

	@FXML
	private void onExit() {
		Window window = rootPane.getScene().getWindow();
		window.fireEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSE_REQUEST));
	}

	private void setupEnvironments() {
		envCombo.setConverter(new StringConverter<>() {
			@Override
			public String toString(Environment environment) {
				if (environment == null) {
					return "";
				}
				return environment.mock() ? environment.name() + " [MOCK]" : environment.name();
			}

			@Override
			public Environment fromString(String text) {
				return null;
			}
		});
		envCombo.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
			if (syncingEnvironment) {
				return;
			}
			session.selectEnvironment(newValue == null ? "" : newValue.id());
			updateEnvIndicator(newValue);
		});
	}

	private void updateEnvIndicator(Environment environment) {
		boolean mock = environment != null && environment.mock();
		envStatusLabel.setText(environment == null ? "Env: none"
				: "Env: " + environment.name() + (mock ? " (mock)" : ""));
		envDot.getStyleClass().removeAll("env-none", "env-mock");
		if (environment == null) {
			envDot.getStyleClass().add("env-none");
		} else if (mock) {
			envDot.getStyleClass().add("env-mock");
		}
		mockBadgeLabel.setVisible(mock);
		mockBadgeLabel.setManaged(mock);
	}

	@FXML
	private void onEnvStatusClicked() {
		if (!envCombo.getItems().isEmpty()) {
			envCombo.show();
		}
	}

	private void setupQuickPanel() {
		quickSettingsButton.setTooltip(new Tooltip("Quick settings (Ctrl+J)"));
		quickSettingsItem.setAccelerator(KeyCombination.keyCombination("Shortcut+J"));
		quickPanel = new QuickSettingsPanel(session, currentRows, () -> appSettings.setQuickPanelVisible(false));
		currentRows.setOpener(beforeSendOpener);
		currentRows.setAfterResponseOpener(afterResponseOpener);
		quickWidth = appSettings.quickPanelWidth();
		subscriptions.on(quickPanel.getRoot().layoutBoundsProperty(), (obs, oldValue, newValue) -> {
			if (quickSplit != null && !placingQuickDivider && newValue.getWidth() > 0) {
				quickWidth = newValue.getWidth();
			}
		});
		subscriptions.on(appSettings.quickPanelVisibleProperty(), (obs, oldValue, newValue) -> syncQuickPanel());
		syncQuickPanel();
	}

	private void syncQuickPanel() {
		boolean show = appSettings.isQuickPanelVisible();
		quickSettingsButton.getStyleClass().remove(QUICK_OPEN);
		if (show) {
			quickSettingsButton.getStyleClass().add(QUICK_OPEN);
			if (quickSplit == null) {
				rootPane.setCenter(null);
				placingQuickDivider = true;
				quickSplit = new SplitPane(contentContainer, quickPanel.getRoot());
				quickSplit.getStyleClass().add("main-split");
				SplitPane.setResizableWithParent(quickPanel.getRoot(), Boolean.FALSE);
				rootPane.setCenter(quickSplit);
				Platform.runLater(this::placeQuickDivider);
			}
			return;
		}
		quickPanel.flush();
		if (quickSplit != null) {
			appSettings.setQuickPanelWidth(quickWidth);
			quickSplit.getItems().clear();
			quickSplit = null;
			rootPane.setCenter(contentContainer);
		}
	}

	private void placeQuickDivider() {
		SplitPane split = quickSplit;
		if (split == null) {
			return;
		}
		double width = split.getWidth();
		if (width <= 0) {
			ChangeListener<Number> listener = new ChangeListener<>() {
				@Override
				public void changed(ObservableValue<? extends Number> observable, Number oldValue, Number newValue) {
					if (newValue.doubleValue() > 0) {
						observable.removeListener(this);
						placeQuickDivider();
					}
				}
			};
			split.widthProperty().addListener(listener);
			return;
		}
		placingQuickDivider = true;
		try {
			double panel = Math.max(QuickSettingsPanel.MIN_WIDTH, Math.min(quickWidth, width / 2));
			split.setDividerPositions(1 - panel / width);
		} finally {
			placingQuickDivider = false;
		}
	}

	private void openBeforeSend() {
		if (quickPanel != null) {
			quickPanel.showBeforeSend();
			appSettings.setQuickPanelVisible(true);
		}
	}

	private void openAfterResponse() {
		if (quickPanel != null) {
			quickPanel.showAfterResponse();
			appSettings.setQuickPanelVisible(true);
		}
	}

	@FXML
	private void onToggleQuickSettings() {
		appSettings.setQuickPanelVisible(!appSettings.isQuickPanelVisible());
	}

	@FXML
	private void onToggleSidebar() {
		if (!Pages.WORKSPACE.equals(navigation.current())) {
			viewState.treeVisibleProperty().set(true);
			navigation.go(Pages.WORKSPACE);
			return;
		}
		boolean next = !viewState.treeVisibleProperty().get();
		viewState.treeVisibleProperty().set(next);
		status.show(next ? "Requests sidebar shown" : "Requests sidebar hidden");
	}

	@FXML
	private void onToggleSplitLayout() {
		boolean horizontal = !appSettings.isWorkspaceSplitHorizontal();
		appSettings.setWorkspaceSplitHorizontal(horizontal);
		status.show(horizontal ? "Workspace layout: Side-by-side" : "Workspace layout: Top / Bottom");
	}

	private void setupStatusToggles() {
		Tooltip.install(tlsLabel, new Tooltip("Toggle TLS certificate verification"));
		Tooltip.install(cookiesLabel, new Tooltip("Toggle session cookies"));
		subscriptions.on(appSettings.sslVerificationProperty(), (obs, oldValue, newValue) -> refreshTlsStatus());
		subscriptions.on(appSettings.cookiesEnabledProperty(), (obs, oldValue, newValue) -> refreshCookiesStatus());
		refreshTlsStatus();
		refreshCookiesStatus();
	}

	private void refreshTlsStatus() {
		boolean verify = appSettings.isSslVerification();
		tlsLabel.setText(verify ? "TLS verify: on" : "TLS verify: off");
		tlsLabel.getStyleClass().remove(STATUS_WARNING);
		if (!verify) {
			tlsLabel.getStyleClass().add(STATUS_WARNING);
		}
	}

	private void refreshCookiesStatus() {
		boolean enabled = appSettings.isCookiesEnabled();
		cookiesLabel.setText(enabled ? "Cookies: on" : "Cookies: off");
	}

	@FXML
	private void onTlsClicked() {
		boolean next = !appSettings.isSslVerification();
		appSettings.setSslVerification(next);
		status.show(next ? "TLS verification enabled" : "TLS verification disabled");
	}

	@FXML
	private void onCookiesClicked() {
		boolean next = !appSettings.isCookiesEnabled();
		appSettings.setCookiesEnabled(next);
		status.show(next ? "Cookies enabled" : "Cookies disabled");
	}

	private void setupCursorTracker() {
		subscriptions.on(rootPane.sceneProperty(), (obs, oldScene, newScene) -> attachScene(newScene));
		subscriptions.on(session.projectProperty(), (obs, oldProject, newProject) -> detachTrackedEditor(true));
		subscriptions.on(session.selectedRequestIdProperty(), (obs, oldId, newId) -> detachTrackedEditor(true));
		attachScene(rootPane.getScene());
		refreshCursor();
	}

	private void attachScene(Scene scene) {
		if (trackedScene == scene) {
			return;
		}
		if (trackedScene != null) {
			trackedScene.focusOwnerProperty().removeListener(focusOwnerListener);
		}
		trackedScene = scene;
		if (trackedScene != null) {
			trackedScene.focusOwnerProperty().addListener(focusOwnerListener);
			onFocusOwnerChanged(trackedScene.getFocusOwner());
		} else {
			detachTrackedEditor(true);
		}
	}

	private void onFocusOwnerChanged(Node focusOwner) {
		CodeEditor editor = findCodeEditor(focusOwner);
		if (editor != null) {
			attachEditor(editor);
		}
	}

	private static CodeEditor findCodeEditor(Node node) {
		Node current = node;
		while (current != null) {
			if (current instanceof CodeEditor editor) {
				return editor instanceof VariableField || editor.isSingleLine() ? null : editor;
			}
			current = current.getParent();
		}
		return null;
	}

	private void attachEditor(CodeEditor editor) {
		if (trackedEditor == editor) {
			refreshCursor();
			return;
		}
		detachTrackedEditor(false);
		trackedEditor = editor;
		trackedEditor.caretPositionProperty().addListener(caretListener);
		trackedEditor.textProperty().addListener(editorTextListener);
		trackedEditor.sceneProperty().addListener(editorSceneListener);
		refreshCursor();
	}

	private void detachTrackedEditor(boolean reset) {
		if (trackedEditor != null) {
			trackedEditor.caretPositionProperty().removeListener(caretListener);
			trackedEditor.textProperty().removeListener(editorTextListener);
			trackedEditor.sceneProperty().removeListener(editorSceneListener);
			trackedEditor = null;
		}
		if (reset) {
			cursorLabel.setText(EditorCursor.DEFAULT);
		}
	}

	private void refreshCursor() {
		cursorLabel.setText(trackedEditor == null ? EditorCursor.DEFAULT : EditorCursor.format(trackedEditor));
	}

	private void syncEnvironments(Project project) {
		syncingEnvironment = true;
		envCombo.setItems(FXCollections.observableArrayList(project == null ? List.of() : project.environments()));
		String active = session.environmentIdProperty().get();
		envCombo.getItems().stream().filter(environment -> environment.id().equals(active)).findFirst()
				.ifPresentOrElse(envCombo.getSelectionModel()::select, envCombo.getSelectionModel()::clearSelection);
		syncingEnvironment = false;
		updateEnvIndicator(envCombo.getSelectionModel().getSelectedItem());
	}

	private void selectRail(String page) {
		if (Pages.MCP.equals(page) && !McpLicenseAccess.isUnlocked()) {
			status.show("Sign in with an MCP license token in Settings → MCP access.");
			return;
		}
		if (page.equals(navigation.current())) {
			if (Pages.WORKSPACE.equals(page)) {
				viewState.treeVisibleProperty().set(!viewState.treeVisibleProperty().get());
			}
			return;
		}
		if (Pages.WORKSPACE.equals(page)) {
			viewState.treeVisibleProperty().set(true);
		}
		navigation.go(page);
	}

	private void startMcpProposalNotifier() {
		if (mcpProposalNotifier != null) {
			return;
		}
		mcpProposalNotifier = new McpProposalNotifier(
				() -> rootPane.getScene() == null ? null : rootPane.getScene().getWindow(),
				session,
				status,
				this::refreshCachedMcpProposals);
		mcpProposalNotifier.start();
	}

	private void stopMcpProposalNotifier() {
		if (mcpProposalNotifier != null) {
			mcpProposalNotifier.stop();
			mcpProposalNotifier = null;
		}
	}

	private void refreshCachedMcpProposals() {
		CachedPage mcpPage = cachedPages.get(Pages.MCP);
		if (mcpPage != null && mcpPage.controller instanceof McpController controller) {
			controller.refreshProposalsFromExternal();
		}
	}

	private void bindMcpFocusRefresh() {
		mcpFocusListener = (obs, wasFocused, isFocused) -> {
			if (Boolean.TRUE.equals(isFocused)
					&& !McpLicenseAccess.stateSignature().equals(lastMcpStateSignature)) {
				syncMcpAccess();
			}
		};
		subscriptions.on(rootPane.sceneProperty(), (obs, oldScene, newScene) -> {
			attachMcpFocusWindow(newScene == null ? null : newScene.getWindow());
		});
		if (rootPane.getScene() != null) {
			subscriptions.on(rootPane.getScene().windowProperty(), (obs, oldWin, newWin) -> attachMcpFocusWindow(newWin));
			attachMcpFocusWindow(rootPane.getScene().getWindow());
		}
	}

	private void attachMcpFocusWindow(Window window) {
		if (mcpFocusWindow == window) {
			return;
		}
		unbindMcpFocusRefresh();
		mcpFocusWindow = window;
		if (mcpFocusWindow != null && mcpFocusListener != null) {
			mcpFocusWindow.focusedProperty().addListener(mcpFocusListener);
		}
	}

	private void unbindMcpFocusRefresh() {
		if (mcpFocusWindow != null && mcpFocusListener != null) {
			mcpFocusWindow.focusedProperty().removeListener(mcpFocusListener);
		}
		mcpFocusWindow = null;
	}

	private void syncMcpAccess() {
		lastMcpStateSignature = McpLicenseAccess.stateSignature();
		boolean unlocked = McpLicenseAccess.isUnlocked();
		mcpRailButton.setVisible(unlocked);
		mcpRailButton.setManaged(unlocked);
		if (mcpRailSeparator != null) {
			mcpRailSeparator.setVisible(unlocked);
			mcpRailSeparator.setManaged(unlocked);
		}
		if (mcpViewMenuItem != null) {
			mcpViewMenuItem.setVisible(unlocked);
		}
		if (!unlocked && Pages.MCP.equals(navigation.current())) {
			navigation.go(Pages.WORKSPACE);
		}
	}

	private void syncRail() {
		Button active = switch (navigation.current()) {
		case Pages.HISTORY -> historyRailButton;
		case Pages.ENVIRONMENTS -> environmentsRailButton;
		case Pages.MOCKS -> mocksRailButton;
		case Pages.MCP -> mcpRailButton;
		case Pages.WORKSPACE -> viewState.treeVisibleProperty().get() ? requestsRailButton : null;
		default -> null;
		};
		setActiveRail(active);
	}

	private void setActiveRail(Button active) {
		List<Button> buttons = List.of(requestsRailButton, historyRailButton, environmentsRailButton, mocksRailButton,
				mcpRailButton);
		buttons.forEach(button -> button.getStyleClass().remove(RAIL_ACTIVE));
		if (active != null) {
			active.getStyleClass().add(RAIL_ACTIVE);
		}
	}

	@FXML
	private void onNewRequest() {
		commands.run(Command.NEW_REQUEST);
	}

	@FXML
	private void onNewFolder() {
		commands.run(Command.NEW_FOLDER);
	}

	@FXML
	private void onImportCurl() {
		if (!session.isOpen()) {
			status.show("Open or create a project first");
			return;
		}
		CurlImportDialog.open(rootPane.getScene().getWindow()).ifPresent(created -> {
			session.addItem("", created);
			session.selectRequest(session.project().id(), created.id());
			navigation.go(Pages.WORKSPACE);
			status.show("Imported request '" + created.name() + "' from cURL");
		});
	}

	@FXML
	private void onDoctor() {
		if (!session.isOpen()) {
			status.show("Open or create a project first");
			return;
		}
		var openProject = session.activeProperty().get();
		DoctorDialog.open(rootPane.getScene().getWindow(), openProject, status, () -> navigation.go(Pages.MOCKS));
	}

	@FXML
	private void onCollapseAll() {
		commands.run(Command.COLLAPSE_ALL);
	}

	private void refreshRunState() {
		String id = session.selectedRequestIdProperty().get();
		boolean running = runService.isRunning(id);
		runItem.setDisable(running);
		stopItem.setDisable(!running);
		runButton.setDisable(running);
		stopButton.setDisable(!running);
		int total = runService.runningIds().size();
		status.show(total == 0 ? "Ready" : total == 1 ? "Running..." : "Running " + total + " requests...");
	}

	private static FileChooser chooser(String title) {
		FileChooser chooser = new FileChooser();
		chooser.setTitle(title);
		chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Apiro project", "*" + EXTENSION));
		return chooser;
	}

	private static Path toPath(File file) {
		return file == null ? null : file.toPath();
	}

	@FXML
	private void onSave() {
		if (!session.isOpen()) {
			status.show("No project to save");
			return;
		}
		try {
			session.save();
			status.show("Saved");
		} catch (IOException e) {
			status.show("Could not save: " + e.getMessage());
		}
	}

	@FXML
	private void onNewProject() {
		NewProjectDialog.open(rootPane.getScene().getWindow(), defaultProjectLocation(), authEditors, keyValueTables,
				environmentEditors,
				(file, project) -> {
					session.create(file, project);
					status.show("Created " + session.project().name());
				});
	}

	private Path defaultProjectLocation() {
		Optional<Path> configured = appSettings.defaultProjectDirectory();
		if (configured.isPresent()) {
			return configured.get();
		}
		for (Path recent : recents.items()) {
			Path parent = recent.getParent();
			if (parent != null && Files.isDirectory(parent)) {
				return parent;
			}
		}
		return Path.of(System.getProperty("user.home"));
	}

	@FXML
	private void onOpenProject() {
		FileChooser dialog = chooser("Open project");
		Path initial = defaultProjectLocation();
		if (Files.isDirectory(initial)) {
			dialog.setInitialDirectory(initial.toFile());
		}
		Path path = toPath(dialog.showOpenDialog(rootPane.getScene().getWindow()));
		if (path == null) {
			return;
		}
		openPath(path);
	}

	@FXML
	private void onImportProject() {
		FileChooser dialog = new FileChooser();
		dialog.setTitle("Import project");
		dialog.getExtensionFilters().addAll(
				new FileChooser.ExtensionFilter("Project & API files (*.apiro.json, *.json)", "*.apiro.json", "*.json"),
				new FileChooser.ExtensionFilter("Apiro projects (*.apiro.json)", "*.apiro.json"),
				new FileChooser.ExtensionFilter("All files", "*.*"));
		Path initial = defaultProjectLocation();
		if (Files.isDirectory(initial)) {
			dialog.setInitialDirectory(initial.toFile());
		}
		Path path = toPath(dialog.showOpenDialog(rootPane.getScene().getWindow()));
		if (path == null) {
			return;
		}
		importProjectFile(path);
	}

	private void importProjectFile(Path file) {
		if (file == null || rootPane.getScene() == null) {
			return;
		}
		Window owner = rootPane.getScene().getWindow();
		ProjectImportProgressDialog.run(owner, file, imported -> {
			NewProjectDialog.openImported(owner, defaultProjectLocation(), imported, authEditors, keyValueTables,
					environmentEditors,
					(targetFile, project) -> {
						session.create(targetFile, project);
						status.show("Imported " + session.project().name());
					});
		});
	}

	@FXML
	private void onExportProject() {
		List<io.github.itech_mm.apiro.session.OpenProject> projects = List.copyOf(session.projects());
		if (projects.isEmpty() || rootPane.getScene() == null) {
			status.show("Open a project before exporting");
			return;
		}
		ExportProjectDialog.open(rootPane.getScene().getWindow(), projects, session.activeProperty().get(),
				defaultProjectLocation(),
				(project, file) -> status.show("Exported " + project.name() + " to " + file.getFileName()));
	}

	private void setupFileDrop() {
		Label title = new Label("Drop project file to import");
		title.getStyleClass().add("import-drop-title");
		Label subtitle = new Label("Supports .apiro.json, Postman v2.1, OpenAPI 3.0, and Apiro Manifest JSON");
		subtitle.getStyleClass().add("muted");
		VBox card = new VBox(6, title, subtitle);
		card.setAlignment(Pos.CENTER);
		card.getStyleClass().add("import-drop-card");
		card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

		dropOverlay = new StackPane(card);
		dropOverlay.getStyleClass().add("import-drop-overlay");
		dropOverlay.setMouseTransparent(true);
		dropOverlay.setVisible(false);
		dropOverlay.setManaged(false);
		contentContainer.getChildren().add(dropOverlay);

		rootPane.addEventFilter(DragEvent.DRAG_OVER, event -> {
			if (extractImportableFile(event.getDragboard()).isPresent()) {
				event.acceptTransferModes(TransferMode.COPY);
				setDropOverlayVisible(true);
				event.consume();
			}
		});
		rootPane.addEventFilter(DragEvent.DRAG_EXITED, event -> {
			if (event.getTarget() == rootPane) {
				setDropOverlayVisible(false);
			}
		});
		rootPane.addEventFilter(DragEvent.DRAG_DROPPED, event -> {
			Optional<Path> file = extractImportableFile(event.getDragboard());
			setDropOverlayVisible(false);
			if (file.isPresent()) {
				event.setDropCompleted(true);
				event.consume();
				Path dropped = file.get();
				Platform.runLater(() -> importProjectFile(dropped));
			}
		});
		rootPane.addEventFilter(DragEvent.DRAG_DONE, event -> setDropOverlayVisible(false));
	}

	private void setDropOverlayVisible(boolean visible) {
		if (dropOverlay == null) {
			return;
		}
		dropOverlay.setVisible(visible);
		dropOverlay.setManaged(visible);
		if (visible) {
			dropOverlay.toFront();
		}
	}

	private static Optional<Path> extractImportableFile(Dragboard board) {
		if (board == null || !board.hasFiles()) {
			return Optional.empty();
		}
		for (File file : board.getFiles()) {
			if (file == null) {
				continue;
			}
			Path path = file.toPath();
			if (Files.isRegularFile(path) && ProjectImporter.isSupportedFileName(path)) {
				return Optional.of(path);
			}
		}
		return Optional.empty();
	}

	private void openPath(Path path) {
		status.show("Opening " + path.getFileName() + "...");
		session.open(path, slot -> {
			if (slot.state() == ProjectSlot.State.READY) {
				status.show("Opened " + slot.name());
				promptDoctorIfBlocking(slot);
			} else {
				recents.remove(path);
				status.show("Could not open project: " + slot.message());
			}
		});
	}

	private void promptDoctorIfBlocking(ProjectSlot slot) {
		var openProject = slot == null ? null : slot.open();
		if (openProject == null || !doctorPromptedProjects.add(openProject.id())) {
			return;
		}
		ProjectDoctor.Report report = ProjectDoctor.diagnose(openProject.project(), openProject.localState(),
				openProject.environmentIdProperty().get());
		boolean blocking = report.issues().stream()
				.anyMatch(i -> i.category() == ProjectDoctor.Category.BASE_URL
						|| i.category() == ProjectDoctor.Category.AUTH_SECRET);
		if (blocking) {
			Platform.runLater(() -> {
				if (rootPane.getScene() != null && session.activeProperty().get() == openProject) {
					DoctorDialog.open(rootPane.getScene().getWindow(), openProject, status,
							() -> navigation.go(Pages.MOCKS));
				}
			});
		}
	}

	@FXML
	private void onRun() {
		runCommand.run();
	}

	@FXML
	private void onStop() {
		runService.cancel(session.selectedRequestIdProperty().get());
	}

	@FXML
	private void onSearch() {
		openSearchPalette("");
	}

	@FXML
	private void onCommandPalette() {
		openSearchPalette(">");
	}

	private void openSearchPalette(String initialQuery) {
		SearchDialog.open(rootPane.getScene().getWindow(), session, viewState, environmentsDraft, navigation, status,
				buildPaletteCommands(), initialQuery);
	}

	private List<PaletteCommand> buildPaletteCommands() {
		List<PaletteCommand> list = new ArrayList<>();
		boolean open = session.isOpen();
		boolean horizontal = appSettings.isWorkspaceSplitHorizontal();
		boolean sidebarShown = viewState.treeVisibleProperty().get();
		boolean quickShown = appSettings.isQuickPanelVisible();
		boolean running = runService.isRunning(session.selectedRequestIdProperty().get());

		// Layout & View commands
		list.add(new PaletteCommand(
				"cmd:toggle-split", "VIEW", "search-badge-cmd",
				"Toggle Split Layout",
				horizontal ? "Switch to Top / Bottom layout" : "Switch to Side-by-side layout",
				Command.TOGGLE_SPLIT.shortcutText(),
				"layout split pane horizontal vertical side by side top bottom",
				this::onToggleSplitLayout));
		list.add(new PaletteCommand(
				"cmd:toggle-sidebar", "VIEW", "search-badge-cmd",
				"Toggle Requests Sidebar",
				sidebarShown ? "Hide the project tree sidebar" : "Show the project tree sidebar",
				Command.TOGGLE_SIDEBAR.shortcutText(),
				"sidebar tree explorer requests panel hide show",
				this::onToggleSidebar));
		list.add(new PaletteCommand(
				"cmd:toggle-quick-settings", "VIEW", "search-badge-cmd",
				"Toggle Quick Settings",
				quickShown ? "Hide Quick Settings panel" : "Show Quick Settings panel",
				KeyCombination.keyCombination("Shortcut+J").getDisplayText(),
				"quick settings drawer right panel hooks",
				this::onToggleQuickSettings));
		if (open) {
			list.add(new PaletteCommand(
					"cmd:collapse-all", "VIEW", "search-badge-cmd",
					"Collapse All Folders",
					"Collapse all expanded folders in the project tree",
					"",
					"tree collapse fold folders",
					this::onCollapseAll));
		}

		// Request & Run commands
		if (open) {
			list.add(new PaletteCommand(
					"cmd:run", "RUN", "search-badge-env",
					"Run Active Request",
					"Send the currently selected request or scenario",
					KeyCombination.keyCombination("Shortcut+Enter").getDisplayText(),
					"run send execute request scenario",
					this::onRun));
			if (running) {
				list.add(new PaletteCommand(
						"cmd:stop", "RUN", "search-badge-var",
						"Stop Running Request",
						"Cancel the in-flight request execution",
						"",
						"stop cancel abort request",
						this::onStop));
			}
			list.add(new PaletteCommand(
					"cmd:new-request", "CMD", "search-badge-cmd",
					"New Request",
					"Create a new HTTP request in the active project",
					Command.NEW_REQUEST.shortcutText(),
					"create add http request endpoint",
					this::onNewRequest));
			list.add(new PaletteCommand(
					"cmd:new-folder", "CMD", "search-badge-cmd",
					"New Folder",
					"Create a folder in the active project",
					"",
					"create add folder group directory",
					this::onNewFolder));
			list.add(new PaletteCommand(
					"cmd:import-curl", "CMD", "search-badge-cmd",
					"Import from cURL...",
					"Create a request by pasting a cURL command",
					"",
					"curl import paste convert request",
					this::onImportCurl));
			list.add(new PaletteCommand(
					"cmd:save", "CMD", "search-badge-cmd",
					"Save Project",
					"Write active project changes to disk",
					Command.SAVE.shortcutText(),
					"save write persist project",
					this::onSave));
		}

		// Quick Environment Switching
		Project project = session.project();
		if (project != null) {
			String activeEnvId = session.environmentIdProperty().get();
			String currentEnvId = activeEnvId == null ? "" : activeEnvId;
			for (Environment env : project.environments()) {
				boolean activeEnv = env.id().equals(currentEnvId);
				String envName = env.name().isBlank() ? "Untitled environment" : env.name();
				int varCount = env.variables().size();
				String detail = (env.mock() ? "Mock environment · " : "")
						+ varCount + (varCount == 1 ? " variable" : " variables");
				list.add(new PaletteCommand(
						"cmd:env:" + env.id(), "ENV", "search-badge-env",
						"Switch Environment: " + envName,
						detail,
						activeEnv ? "Active" : "",
						"environment switch env select " + envName + (env.mock() ? " mock" : ""),
						() -> {
							session.selectEnvironment(env.id());
							syncEnvironments(session.project());
							status.show("Switched environment to " + envName);
						}));
			}
			if (!project.environments().isEmpty()) {
				boolean noneActive = currentEnvId.isEmpty();
				list.add(new PaletteCommand(
						"cmd:env:none", "ENV", "search-badge-env",
						"Switch Environment: No environment",
						"Clear the active environment selection",
						noneActive ? "Active" : "",
						"environment switch env none clear disable",
						() -> {
							session.selectEnvironment("");
							syncEnvironments(session.project());
							status.show("Cleared active environment");
						}));
			}
		}

		// Navigation commands
		list.add(new PaletteCommand(
				"cmd:go-workspace", "GO", "search-badge-project",
				"Go to Requests",
				"Open the Requests & Scenarios workspace",
				"",
				"navigate page workspace requests scenarios",
				() -> navigation.go(Pages.WORKSPACE)));
		list.add(new PaletteCommand(
				"cmd:go-history", "GO", "search-badge-project",
				"Go to History",
				"Inspect past request and scenario runs",
				"",
				"navigate page history runs logs",
				() -> navigation.go(Pages.HISTORY)));
		list.add(new PaletteCommand(
				"cmd:go-environments", "GO", "search-badge-project",
				"Go to Environments",
				"Manage environments, variables, and secrets",
				"",
				"navigate page environments variables secrets",
				() -> navigation.go(Pages.ENVIRONMENTS)));
		list.add(new PaletteCommand(
				"cmd:go-mocks", "GO", "search-badge-project",
				"Go to Mocks",
				"Configure local mock rules and responses",
				"",
				"navigate page mocks rules server stubs",
				() -> navigation.go(Pages.MOCKS)));
		if (McpLicenseAccess.isUnlocked()) {
			list.add(new PaletteCommand(
					"cmd:go-mcp", "GO", "search-badge-project",
					"Go to MCP",
					"Manage per-project MCP overrides, proposals, and activity",
					"",
					"navigate page mcp policy overrides proposals audit logs",
					() -> navigation.go(Pages.MCP)));
		}

		// Project & Diagnostics
		list.add(new PaletteCommand(
				"cmd:new-project", "PRJ", "search-badge-project",
				"New Project...",
				"Create a new Apiro project file",
				Command.NEW_PROJECT.shortcutText(),
				"project create new file",
				this::onNewProject));
		list.add(new PaletteCommand(
				"cmd:open-project", "PRJ", "search-badge-project",
				"Open Project...",
				"Open an existing .apiro project file",
				Command.OPEN_PROJECT.shortcutText(),
				"project open load file",
				this::onOpenProject));
		list.add(new PaletteCommand(
				"cmd:import-project", "PRJ", "search-badge-project",
				"Import Project...",
				"Import .apiro.json, Postman v2.1, OpenAPI 3.0, or Manifest into a new project",
				"",
				"project import postman openapi swagger manifest json",
				this::onImportProject));
		if (open) {
			list.add(new PaletteCommand(
					"cmd:export-project", "PRJ", "search-badge-project",
					"Export Project...",
					"Export project as .apiro.json, Postman Collection v2.1, or OpenAPI 3.0",
					"",
					"project export share backup postman openapi json",
					this::onExportProject));
			list.add(new PaletteCommand(
					"cmd:doctor", "CMD", "search-badge-cmd",
					"Project Doctor...",
					"Diagnose base URLs, auth secrets, and configuration issues",
					"",
					"doctor health diagnostics check issues",
					this::onDoctor));
		}
		list.add(new PaletteCommand(
				"cmd:settings", "CMD", "search-badge-cmd",
				"App Settings...",
				"Configure themes, icon packs, HTTP defaults, and plugins",
				"",
				"settings preferences options config",
				this::onSettings));
		list.add(new PaletteCommand(
				"cmd:tour", "HLP", "search-badge-cmd",
				"Interactive Workspace Tour",
				"Walk through Apiro's main workspace landmarks",
				"",
				"help onboarding tour walkthrough guide tutorial",
				this::onStartTour));
		list.add(new PaletteCommand(
				"cmd:sample-project", "PRJ", "search-badge-project",
				"Load Sample Project",
				"Create and open the bundled Apiro Demo Store project",
				"",
				"sample demo starter example project onboarding",
				this::onLoadSampleProject));
		list.add(new PaletteCommand(
				"cmd:shortcuts", "HLP", "search-badge-cmd",
				"Keyboard Shortcuts...",
				"Searchable keyboard shortcut cheat sheet",
				Command.KEYBOARD_SHORTCUTS.shortcutText(),
				"help keyboard shortcuts hotkeys keybindings",
				this::onKeyboardShortcuts));
		list.add(new PaletteCommand(
				"cmd:logs", "HLP", "search-badge-cmd",
				"View Application Logs...",
				"Inspect rolling logs, change log level, or export diagnostics zip",
				"",
				"logs diagnostics debug troubleshoot error log viewer",
				this::onViewLogs));
		list.add(new PaletteCommand(
				"cmd:diagnostics", "HLP", "search-badge-cmd",
				"Export Diagnostics (.zip)...",
				"Package sanitized system info and recent logs for bug reports",
				"",
				"export diagnostics support bug report logs zip",
				this::onExportDiagnostics));
		list.add(new PaletteCommand(
				"cmd:updates", "HLP", "search-badge-cmd",
				"Check for Updates...",
				"Check GitHub Releases for a newer version of Apiro",
				"",
				"update version release upgrade check github",
				this::onCheckUpdates));
		list.add(new PaletteCommand(
				"cmd:about", "HLP", "search-badge-cmd",
				"About Apiro",
				"Version, build metadata, and environment details",
				"",
				"about version info license credits",
				this::onAbout));

		// Runtime & Theme toggles
		boolean tlsOn = appSettings.isSslVerification();
		list.add(new PaletteCommand(
				"cmd:toggle-tls", "CMD", "search-badge-var",
				"Toggle TLS Verification",
				tlsOn ? "Currently ON — disable certificate verification" : "Currently OFF — enable certificate verification",
				"",
				"tls ssl https certificate verify insecure security",
				this::onTlsClicked));
		boolean cookiesOn = appSettings.isCookiesEnabled();
		list.add(new PaletteCommand(
				"cmd:toggle-cookies", "CMD", "search-badge-var",
				"Toggle Session Cookies",
				cookiesOn ? "Currently ON — disable automatic cookie jar" : "Currently OFF — enable automatic cookie jar",
				"",
				"cookies jar session http header",
				this::onCookiesClicked));

		ThemeDefinition activeTheme = appSettings.theme();
		list.add(new PaletteCommand(
				"cmd:toggle-theme", "THM", "search-badge-cmd",
				"Toggle Light / Dark Theme",
				"Current theme: " + activeTheme.name(),
				"",
				"theme dark light mode appearance color",
				() -> {
					appSettings.toggleTheme();
					status.show("Theme switched to " + appSettings.theme().name());
				}));
		for (ThemeDefinition theme : ThemeManager.get().catalog().all()) {
			boolean isCurrent = theme.id().equals(activeTheme.id());
			list.add(new PaletteCommand(
					"cmd:theme:" + theme.id(), "THM", "search-badge-cmd",
					"Theme: " + theme.name(),
					theme.base().dark() ? "Dark theme" : "Light theme",
					isCurrent ? "Active" : "",
					"theme color appearance " + theme.name() + " " + (theme.base().dark() ? "dark" : "light"),
					() -> {
						appSettings.setTheme(theme.id());
						status.show("Theme switched to " + theme.name());
					}));
		}
		return List.copyOf(list);
	}


	@FXML
	private void onStartTour() {
		if (windowRoot == null) {
			return;
		}
		navigation.go(Pages.WORKSPACE);
		List<TourStep> steps = List.of(
				new TourStep(
						"Welcome to Apiro",
						"Apiro stores each project as a single clean .apiro.json file with requests, folders, "
								+ "environments, scenarios, and local mocks. You can drag and drop .apiro.json, "
								+ "Postman, or OpenAPI files right onto this window.",
						() -> List.of(contentContainer),
						null,
						session.project() == null ? "Load Sample Project" : null,
						session.project() == null ? this::onLoadSampleProject : null),
				TourStep.ofNodes(
						"Switch Environments & Send Requests",
						"Pick an active environment here to resolve ${variables} live across URLs, headers, "
								+ "and bodies. Press Ctrl+Enter or click Run anytime to send the active request.",
						() -> envBox != null ? List.of(envBox, runButton) : List.of(envCombo, runButton)),
				TourStep.ofNode(
						"Workspace Modes",
						"Use the left rail to move between Requests & Scenarios, Run History, Environments "
								+ "(with secret masking), and the built-in local Mock Server.",
						() -> rail),
				TourStep.ofNode(
						"Quick Search & Command Palette",
						"Press Ctrl+K to jump to any request, variable, or environment, or Ctrl+Shift+P to "
								+ "run commands like switching themes, layouts, or exporting projects.",
						() -> searchButton),
				TourStep.ofNode(
						"Settings, Logs & Help",
						"Customize themes, icon packs, diagram units, and automatic update checks in Settings. "
								+ "Use the Help menu anytime for Keyboard Shortcuts, Application Logs, Diagnostics, "
								+ "or to replay this tour.",
						() -> settingsButton));
		SpotlightTourOverlay.start(windowRoot, steps, () -> appSettings.setOnboardingCompleted(true));
	}

	@FXML
	private void onLoadSampleProject() {
		try {
			Path target = SampleProjectFactory.suggestTargetFile(defaultProjectLocation());
			if (target.getParent() != null) {
				Files.createDirectories(target.getParent());
			}
			Project sample = SampleProjectFactory.createSampleProject();
			session.create(target, sample);
			navigation.go(Pages.WORKSPACE);
			status.show("Loaded sample project: " + sample.name());
			LOG.info("Created sample project at {}", target);
		} catch (IOException error) {
			LOG.warn("Could not create sample project", error);
			status.show("Could not load sample project: " + error.getMessage());
		}
	}

	@FXML
	private void onKeyboardShortcuts() {
		if (rootPane.getScene() != null) {
			KeyboardShortcutsDialog.open(rootPane.getScene().getWindow());
		}
	}

	@FXML
	private void onOpenDocs() {
		ExternalLinks.open(AppBuildInfo.current().docsUrl(), status);
	}

	@FXML
	private void onReportIssue() {
		AppBuildInfo info = AppBuildInfo.current();
		String body = "### Environment\n```\n" + info.systemSummary() + "\n```\n\n### Steps to Reproduce\n1. ";
		String url = info.issuesUrl() + "?body=" + URLEncoder.encode(body, StandardCharsets.UTF_8);
		ExternalLinks.open(url, status);
	}

	@FXML
	private void onViewLogs() {
		if (rootPane.getScene() != null) {
			LogViewerDialog.open(rootPane.getScene().getWindow(), appSettings, status, this::collectDiagnosticsMetadata);
		}
	}

	@FXML
	private void onExportDiagnostics() {
		if (rootPane.getScene() != null) {
			LogViewerDialog.exportDiagnostics(rootPane.getScene().getWindow(), this::collectDiagnosticsMetadata, status);
		}
	}

	@FXML
	private void onOpenLogsFolder() {
		LogViewerDialog.openLogsFolder();
		status.show("Opened logs folder: " + LoggingBootstrap.logsDirectory());
	}

	@FXML
	private void onCheckUpdates() {
		if (rootPane.getScene() != null) {
			UpdateDialog.checkAndOpen(rootPane.getScene().getWindow(), appSettings, status);
			refreshUpdateBadgeAfterDialog();
		}
	}

	@FXML
	private void onUpdateBadgeClicked() {
		if (rootPane.getScene() == null) {
			return;
		}
		if (discoveredUpdate != null) {
			UpdateDialog.openWithResult(rootPane.getScene().getWindow(), appSettings, status, discoveredUpdate);
			refreshUpdateBadgeAfterDialog();
		} else {
			onCheckUpdates();
		}
	}

	@FXML
	private void onAbout() {
		if (rootPane.getScene() != null) {
			AboutDialog.open(rootPane.getScene().getWindow(), status, this::onCheckUpdates);
		}
	}

	private void scheduleFirstRunTour() {
		if (appSettings.isOnboardingCompleted()) {
			return;
		}
		startupTourTimer = new PauseTransition(Duration.millis(900));
		startupTourTimer.setOnFinished(event -> {
			if (!appSettings.isOnboardingCompleted() && windowRoot != null && windowRoot.getScene() != null) {
				onStartTour();
			}
		});
		startupTourTimer.play();
	}

	private void scheduleStartupUpdateCheck() {
		long now = System.currentTimeMillis();
		if (!UpdateCheckService.shouldAutoCheck(appSettings.isCheckUpdatesOnStartup(),
				appSettings.lastUpdateCheckEpochMs(), now)) {
			return;
		}
		startupUpdateTimer = new PauseTransition(Duration.seconds(2.5));
		startupUpdateTimer.setOnFinished(event -> {
			Thread worker = new Thread(() -> {
				CheckResult result = UpdateCheckService.checkLatest();
				if (result.status() != Status.ERROR) {
					appSettings.setLastUpdateCheckEpochMs(System.currentTimeMillis());
				}
				if (result.status() == Status.UPDATE_AVAILABLE && result.release() != null) {
					ReleaseInfo release = result.release();
					String skipped = appSettings.skippedUpdateVersion();
					if (!release.version().equalsIgnoreCase(skipped)) {
						Platform.runLater(() -> showUpdateBadge(result));
					}
				}
			}, "apiro-startup-update-check");
			worker.setDaemon(true);
			worker.start();
		});
		startupUpdateTimer.play();
	}

	private void showUpdateBadge(CheckResult result) {
		discoveredUpdate = result;
		if (updateBadgeButton == null || result == null || result.release() == null) {
			return;
		}
		updateBadgeButton.setText("Update " + result.release().tagName());
		updateBadgeButton.setTooltip(new Tooltip("Apiro " + result.release().tagName() + " is available — click for details"));
		updateBadgeButton.setVisible(true);
		updateBadgeButton.setManaged(true);
	}

	private void refreshUpdateBadgeAfterDialog() {
		if (updateBadgeButton == null || discoveredUpdate == null || discoveredUpdate.release() == null) {
			return;
		}
		String skipped = appSettings.skippedUpdateVersion();
		if (discoveredUpdate.release().version().equalsIgnoreCase(skipped)) {
			updateBadgeButton.setVisible(false);
			updateBadgeButton.setManaged(false);
		}
	}

	private Map<String, String> collectDiagnosticsMetadata() {
		Map<String, String> meta = new LinkedHashMap<>();
		meta.put("Theme", appSettings.theme().id() + " (" + appSettings.theme().name() + ")");
		meta.put("Icon Pack", appSettings.iconPackId().isBlank() ? "default" : appSettings.iconPackId());
		meta.put("TLS Verification", String.valueOf(appSettings.isSslVerification()));
		meta.put("Session Cookies", String.valueOf(appSettings.isCookiesEnabled()));
		meta.put("Startup Update Check", String.valueOf(appSettings.isCheckUpdatesOnStartup()));
		meta.put("Open Projects Count", String.valueOf(session.projects().size()));
		meta.put("Installed Plugins", String.valueOf(ThemeManager.get().plugins().plugins().size()));
		return meta;
	}

	@FXML
	private void onSettings() {
		AppSettingsDialog.open(rootPane.getScene().getWindow(), appSettings, router, status, this::syncMcpAccess);
	}

	@FXML
	private void onRailRequests() {
		selectRail(Pages.WORKSPACE);
	}

	@FXML
	private void onRailHistory() {
		selectRail(Pages.HISTORY);
	}

	@FXML
	private void onRailEnvironments() {
		selectRail(Pages.ENVIRONMENTS);
	}

	@FXML
	private void onRailMocks() {
		selectRail(Pages.MOCKS);
	}

	@FXML
	private void onRailMcp() {
		selectRail(Pages.MCP);
	}

	private void rebuildRecentMenu() {
		recentMenu.getItems().clear();
		for (Path path : recents.items()) {
			MenuItem item = new MenuItem(recentLabel(path));
			item.setMnemonicParsing(false);
			item.setOnAction(event -> openPath(path));
			recentMenu.getItems().add(item);
		}
		if (!recents.items().isEmpty()) {
			recentMenu.getItems().add(new SeparatorMenuItem());
			MenuItem clear = new MenuItem("Clear Recent");
			clear.setOnAction(event -> recents.clear());
			recentMenu.getItems().add(clear);
		}
		recentMenu.setDisable(recents.items().isEmpty());
	}

	private static String recentLabel(Path path) {
		String name = path.getFileName().toString();
		String shown = name.endsWith(EXTENSION) ? name.substring(0, name.length() - EXTENSION.length()) : name;
		Path parent = path.getParent();
		return parent == null ? shown : shown + " - " + parent;
	}
}
