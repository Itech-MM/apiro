package io.github.itech_mm.apiro.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import io.github.itech_framework.core.annotations.dependency.Use;
import io.github.itech_framework.core.annotations.methods.OnInit;
import io.github.itech_framework.java_fx.annotations.FxController;
import io.github.itech_framework.java_fx.annotations.FxUse;
import io.github.itech_framework.java_fx.annotations.components.FxScope;
import io.github.itech_framework.java_fx.loader.FxProvider;
import io.github.itech_framework.java_fx.router.core.Routable;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_framework.java_fx.utils.concurrent.BackgroundTaskService;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Prerequisite;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RequestSettings;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LastRun;
import io.github.itech_mm.apiro.repository.OpenProjectsStore;
import io.github.itech_mm.apiro.service.capture.CapturedValues;
import io.github.itech_mm.apiro.service.capture.Captures;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.history.RequestHistory;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.http.RequestExecutor;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestRunService;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.manifest.ContractChecker;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.service.prerequisite.Prerequisites;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.service.scenario.RunStore;
import io.github.itech_mm.apiro.service.scenario.ScenarioEdit;
import io.github.itech_mm.apiro.service.scenario.ScenarioScope;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.variables.VariableScope;
import io.github.itech_mm.apiro.session.OpenProject;
import io.github.itech_mm.apiro.session.ProjectSession;
import io.github.itech_mm.apiro.session.ProjectSlot;
import io.github.itech_mm.apiro.ui.component.AuthEditorView;
import io.github.itech_mm.apiro.ui.component.BodyEditorView;
import io.github.itech_mm.apiro.ui.component.BusyOverlay;
import io.github.itech_mm.apiro.ui.component.CollapsibleSectionView;
import io.github.itech_mm.apiro.ui.component.CurlCopyHelper;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder;
import io.github.itech_mm.apiro.ui.component.JsonPathTreeBuilder.JsonNodeItem;
import io.github.itech_mm.apiro.ui.component.KeyValueRow;
import io.github.itech_mm.apiro.ui.component.KeyValueTableView;
import io.github.itech_mm.apiro.ui.component.MockSaveHelper;
import io.github.itech_mm.apiro.ui.component.RequestTreeView;
import io.github.itech_mm.apiro.ui.component.ResponseHistoryEntry;
import io.github.itech_mm.apiro.ui.component.ResponsePanelView;
import io.github.itech_mm.apiro.ui.component.SaveResponseVariableDialog;
import io.github.itech_mm.apiro.ui.component.UrlQuerySync;
import io.github.itech_mm.apiro.ui.component.WelcomePane;
import io.github.itech_mm.apiro.ui.AppCommands.Command;
import io.github.itech_mm.apiro.ui.editor.VariableField;
import io.github.itech_mm.apiro.ui.editor.VariablePreview;
import io.github.itech_mm.apiro.ui.editor.VariableStyler;
import javafx.geometry.Orientation;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import io.github.itech_mm.apiro.ui.page.mocks.MocksDraft;
import io.github.itech_mm.apiro.ui.scenario.ScenarioPane;
import io.github.itech_mm.apiro.ui.scenario.ScenarioWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.SetChangeListener;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.SplitPane.Divider;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

@FxController
public class WorkspaceController implements Routable {

	private static final double SIDE_PANEL_WIDTH = 240.0;

	@FXML
	private StackPane workspaceRoot;

	@FXML
	private SplitPane workspaceSplit;

	@FXML
	private TabPane requestTabs;

	@FXML
	private HBox urlGroup;

	@FXML
	private ComboBox<HttpMethod> methodCombo;

	@FXML
	private VariableField urlField;

	@FXML
	private Button sendButton;

	@FXML
	private Button beforeSendButton;

	@FXML
	private Button afterResponseButton;

	@FXML
	private Button copyCurlButton;

	@Use
	private CurrentRequestRows currentRows;

	@FXML
	private Region sendIcon;

	@FXML
	private StackPane editorPane;

	@FXML
	private StackPane responsePane;

	@FXML
	private SplitPane editorSplit;

	@FXML
	private Button sidebarToggleButton;

	@FXML
	private Button splitLayoutButton;

	@FXML
	private Region splitLayoutIcon;

	@FXML
	private HBox urlPreviewBar;

	@FXML
	private Label urlPreviewBadge;

	@FXML
	private Label urlPreviewLabel;

	@FXML
	private Button urlPreviewActionButton;

	@FXML
	private ProgressBar sendProgress;

	@FXML
	private VBox editorArea;

	@FXML
	private StackPane welcomeHost;

	@FXML
	private StackPane scenarioHost;

	@FXML
	private HBox crumbBox;

	@FXML
	private Label lastRunLabel;

	private static final PseudoClass FOCUS_WITHIN = PseudoClass.getPseudoClass("focus-within");

	private static final DateTimeFormatter TODAY_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

	private static final DateTimeFormatter OTHER_DAY_FORMAT = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss");

	@Use
	private AppCommands commands;

	@FxUse
	private RequestTreeView tree;

	private final Subscriptions subscriptions = new Subscriptions();

	private WelcomePane welcome;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<KeyValueTableView> tables;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<CollapsibleSectionView> sections;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<AuthEditorView> authEditors;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<BodyEditorView> bodyEditors;

	@FxUse(scope = FxScope.PROTOTYPE)
	private FxProvider<ResponsePanelView> responsePanels;

	@Use
	private ProjectSession session;

	@Use
	private RequestRunService runService;

	@Use
	private RequestHistory history;

	@Use
	private RequestExecutor executor;

	@Use
	private RunCommand runCommand;

	@Use
	private OpenRequests openRequests;

	@Use
	private OpenProjectsStore tabStore;

	@Use
	private ScenarioWorkspace scenarioWorkspace;

	@Use
	private WorkspaceViewState viewState;

	@Use
	private AppSettings appSettings;
	
	@Use
	private AppStatus status;

	@Use
	private MocksDraft mocksDraft;

	@Use
	private Navigation navigation;

	private List<String> savedOrder = new ArrayList<>();
	private String savedSelected = "";
	private boolean restoring;

	private KeyValueTableView queryTable;
	private KeyValueTableView headersTable;
	private AuthEditorView authEditor;
	private BodyEditorView bodyEditor;
	private CollapsibleSectionView bodySection;
	private ResponsePanelView response;

	private final Map<String, OpenRequest> open = new LinkedHashMap<>();
	private OpenRequest active;
	private final Map<String, OpenScenario> scenarios = new LinkedHashMap<>();
	private OpenScenario activeScenario;
	private ScenarioPane scenarioPane;
	private boolean loading;
	private boolean syncingUrlQuery;
	private String saveOnly = "";

	private final PauseTransition editCheckTimer = new PauseTransition(Duration.millis(120));
	private final PauseTransition draftTimer = new PauseTransition(Duration.millis(700));
	private final Map<String, CachedDatasetColumns> datasetColumnsCache = new LinkedHashMap<>();

	private record CachedDatasetColumns(FileTime lastModified, List<String> columns) {
	}

	private final Runnable sendHandler = this::send;

	private final Supplier<Set<String>> dirtySupplier = this::dirtyRequestIds;

	private final Consumer<Set<String>> reloadConsumer = this::reloadRequests;

	private final Runnable commitHandler = this::commit;

	private final Runnable draftFlush = this::flushDrafts;

	private final Runnable capturedClearedHandler = this::refreshScope;

	private final ChangeListener<Number> dividerListener = (obs, oldValue, newValue) -> viewState
			.setSideDivider(newValue.doubleValue());

	private Divider trackedDivider;
	private Divider trackedEditorDivider;
	private boolean placingEditorDivider;
	private final ChangeListener<Number> editorDividerListener = (obs, oldValue, newValue) -> {
		if (!placingEditorDivider && appSettings != null) {
			viewState.setEditorDivider(appSettings.isWorkspaceSplitHorizontal(), newValue.doubleValue());
		}
	};

	private final PauseTransition historyReloadTimer = new PauseTransition(Duration.millis(150));
	private long historyLoadToken;

	private boolean initialized;

	private boolean disposed;

	private final ScenarioPane.Host paneHost = new ScenarioPane.Host() {
		@Override
		public AuthEditorView authEditor() {
			return authEditors.create();
		}

		@Override
		public Project project() {
			return activeScenario == null ? session.project() : activeScenario.owner.project();
		}

		@Override
		public String environmentId() {
			return activeScenario == null ? "" : activeScenario.owner.environmentIdProperty().get();
		}

		@Override
		public StepSender sender(Project project, String environmentId) {
			return MockTransport.steps(project, environmentId, executor,
					appSettings == null || appSettings.isSslVerification(),
					appSettings == null || appSettings.isCookiesEnabled());
		}

		@Override
		public RequestSettings defaultSettings() {
			return appSettings == null ? RequestSettings.defaults().withDefaults()
					: appSettings.defaultRequestSettings();
		}

		@Override
		public RunStore runStore() {
			return activeScenario == null ? RunStore.NONE : activeScenario.owner.runStore();
		}

		@Override
		public void save(ScenarioItem scenario) {
			if (activeScenario != null) {
				activeScenario.draft = scenario;
				refreshScenarioDirty(activeScenario);
				draftTimer.playFromStart();
			}
		}
	};

	private static final int HEAVY_BODY = 200_000;

	private final BusyOverlay busy = new BusyOverlay();

	@OnInit
	private void init() {
		viewState.flushDrafts();
		currentRows.setCapturedClearedHandler(capturedClearedHandler);
		setupSidePanel();
		setupMethodCombo();
		setupUrlGroup();
		setEditable(false);
	}

	@Override
	public void onNavigate(Object arguments) {
		if (disposed || initialized) {
			return;
		}
		finishInit();
	}

	private void finishInit() {
		if (disposed || initialized) {
			return;
		}
		initialized = true;
		setupLayoutControls();
		setupSections();
		setupResponse();
		setEditable(false);
		Platform.runLater(this::hideTabContent);
		watchEdits();
		subscriptions.on(urlField.textProperty(), (obs, oldValue, newValue) -> onUrlFieldChanged(newValue));

		welcome = new WelcomePane(commands);
		welcomeHost.getChildren().setAll(welcome);
		scenarioPane = scenarioWorkspace.pane();
		scenarioWorkspace.attach(paneHost);
		scenarioHost.getChildren().setAll(scenarioPane);
		requestTabs.getTabs().addListener((ListChangeListener<Tab>) change -> refreshWelcome());
		subscriptions.on(session.projectProperty(), (obs, oldValue, newValue) -> {
			refreshWelcome();
			refreshCrumbs();
		});
		subscriptions.on(session.activeProperty(), (obs, oldProject, newProject) -> onProjectActivated(newProject));
		subscriptions.on(session.projects(), (ListChangeListener<OpenProject>) this::onProjectsChanged);
		refreshWelcome();

		requestTabs.getTabs().addListener((ListChangeListener<Tab>) this::onTabsChanged);
		requestTabs.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
			activate(stateOf(newTab));
			showScenario(scenarioOf(newTab));
			refreshScope();
			refreshCrumbs();
		});

		subscriptions.on(session.selectedRequestIdProperty(), (obs, oldId, newId) -> open(newId));
		subscriptions.on(session.structureProperty(), (obs, oldValue, newValue) -> {
			syncTabs();
			if (active != null && find(active).isPresent()) {
				publishRows(active);
			}
			refreshScope();
			refreshCrumbs();
		});
		subscriptions.on(session.environmentIdProperty(), (obs, oldValue, newValue) -> refreshScope());
		subscriptions.on(session.savesProperty(), (obs, oldValue, newValue) -> {
			markSaved();
			refreshScope();
		});
		historyReloadTimer.setOnFinished(event -> refreshResponseHistory(active));
		if (history != null) {
			subscriptions.on(history.versionProperty(), (obs, oldValue, newValue) -> historyReloadTimer.playFromStart());
		}
		subscriptions.on(runService.runningIds(), (SetChangeListener<String>) change -> {
			String changed = change.wasAdded() ? change.getElementAdded() : change.getElementRemoved();
			if (active != null && active.id.equals(changed)) {
				if (change.wasRemoved()) {
					showResultOf(active);
				}
				updateSend();
				refreshRunning();
			}
		});
		runCommand.register(sendHandler);
		openRequests.register(dirtySupplier, reloadConsumer);
		session.registerFlush(commitHandler);
		viewState.registerDraftFlush(draftFlush);

		OpenProject requestedOwner = session.activeProperty().get();
		String requestedId = session.selectedRequestIdProperty().get();
		savedOrder = new ArrayList<>(tabStore.loadTabs());
		savedSelected = tabStore.selectedTab();
		restoring = true;
		try {
		    for (OpenProject loaded : List.copyOf(session.projects())) {
		        restoreTabs(loaded);
		    }
		} finally {
		    restoring = false;
		}
		persistTabs();

		requestTabs.getTabs().addListener((ListChangeListener<Tab>) change -> persistTabs());
		requestTabs.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> persistTabs());

		editCheckTimer.setOnFinished(event -> refreshEdits());
		draftTimer.setOnFinished(event -> persistDrafts());
		openRequested(requestedOwner, requestedId);
		tree.connect(this);
	}

	@Override
	public void dispose() {
		historyReloadTimer.stop();
		historyLoadToken++;
		subscriptions.close();
		if (initialized) {
			flushDrafts();
		}
		editCheckTimer.stop();
		draftTimer.stop();
		datasetColumnsCache.clear();
		disposed = true;
		currentRows.clearCapturedClearedHandler(capturedClearedHandler);
		if (initialized) {
			currentRows.clear();
			viewState.unregisterDraftFlush(draftFlush);
			runCommand.unregister(sendHandler);
			openRequests.unregister(dirtySupplier, reloadConsumer);
			session.unregisterFlush(commitHandler);
			scenarioWorkspace.detach(paneHost);
			tree.disconnect(this);
		}
		if (trackedDivider != null) {
			trackedDivider.positionProperty().removeListener(dividerListener);
			trackedDivider = null;
		}
		if (trackedEditorDivider != null) {
			trackedEditorDivider.positionProperty().removeListener(editorDividerListener);
			trackedEditorDivider = null;
		}
	}

	private void openRequested(OpenProject owner, String id) {
		if (owner == null || id == null || owner.project().findItem(id).isEmpty()) {
			open(session.selectedRequestIdProperty().get());
			return;
		}
		session.selectRequest(owner.id(), id);
		open(id);
	}

	private void flushDrafts() {
		refreshEdits();
		persistTabs();
	}

	private void setupSidePanel() {
		if (viewState.treeVisibleProperty().get()) {
			workspaceSplit.getItems().add(0, tree.getRoot());
			Platform.runLater(this::applyInitialDivider);
		}
		subscriptions.on(viewState.treeVisibleProperty(), (obs, oldValue, shown) -> {
			boolean present = workspaceSplit.getItems().contains(tree.getRoot());
			if (shown && !present) {
				workspaceSplit.getItems().add(0, tree.getRoot());
				Platform.runLater(this::applyInitialDivider);
			} else if (!shown && present) {
				workspaceSplit.getItems().remove(tree.getRoot());
			}
		});
	}

	private void applyInitialDivider() {
		double width = workspaceSplit.getWidth();
		if (width > 0) {
			placeDivider(width);
			return;
		}
		ChangeListener<Number> listener = new ChangeListener<>() {
			@Override
			public void changed(ObservableValue<? extends Number> observable, Number oldValue, Number newValue) {
				if (newValue.doubleValue() > 0) {
					observable.removeListener(this);
					placeDivider(newValue.doubleValue());
				}
			}
		};
		workspaceSplit.widthProperty().addListener(listener);
	}

	private void placeDivider(double width) {
		double saved = viewState.sideDivider();
		workspaceSplit.setDividerPositions(saved > 0 && saved < 1 ? saved : SIDE_PANEL_WIDTH / width);
		if (trackedDivider != null) {
			trackedDivider.positionProperty().removeListener(dividerListener);
			trackedDivider = null;
		}
		if (!workspaceSplit.getDividers().isEmpty()) {
			trackedDivider = workspaceSplit.getDividers().get(0);
			trackedDivider.positionProperty().addListener(dividerListener);
		}
	}

	private void setupLayoutControls() {
		Runnable syncSidebarButton = () -> {
			boolean shown = viewState.treeVisibleProperty().get();
			sidebarToggleButton.getStyleClass().remove("layout-toggle-active");
			if (shown) {
				sidebarToggleButton.getStyleClass().add("layout-toggle-active");
			}
			sidebarToggleButton.setTooltip(new Tooltip(
					(shown ? "Hide Requests sidebar" : "Show Requests sidebar")
							+ " (" + Command.TOGGLE_SIDEBAR.shortcutText() + ")"));
		};
		subscriptions.on(viewState.treeVisibleProperty(), (obs, oldValue, newValue) -> syncSidebarButton.run());
		syncSidebarButton.run();

		subscriptions.on(appSettings.workspaceSplitHorizontalProperty(),
				(obs, oldValue, horizontal) -> applySplitOrientation(Boolean.TRUE.equals(horizontal)));
		applySplitOrientation(appSettings.isWorkspaceSplitHorizontal());
	}

	private void applySplitOrientation(boolean horizontal) {
		if (editorSplit == null) {
			return;
		}
		if (trackedEditorDivider != null) {
			trackedEditorDivider.positionProperty().removeListener(editorDividerListener);
			trackedEditorDivider = null;
		}
		placingEditorDivider = true;
		try {
			editorSplit.setOrientation(horizontal ? Orientation.HORIZONTAL : Orientation.VERTICAL);
			if (horizontal) {
				editorPane.setMinWidth(180);
				editorPane.setMinHeight(0);
				responsePane.setMinWidth(180);
				responsePane.setMinHeight(0);
			} else {
				editorPane.setMinWidth(0);
				editorPane.setMinHeight(120);
				responsePane.setMinWidth(0);
				responsePane.setMinHeight(120);
			}
			splitLayoutButton.getStyleClass().remove("layout-toggle-active");
			splitLayoutIcon.getStyleClass().removeAll("icon-split-h", "icon-split-v");
			if (horizontal) {
				splitLayoutButton.getStyleClass().add("layout-toggle-active");
				splitLayoutIcon.getStyleClass().add("icon-split-h");
				splitLayoutButton.setTooltip(new Tooltip(
						"Layout: Side-by-side — switch to Top / Bottom (" + Command.TOGGLE_SPLIT.shortcutText() + ")"));
			} else {
				splitLayoutIcon.getStyleClass().add("icon-split-v");
				splitLayoutButton.setTooltip(new Tooltip(
						"Layout: Top / Bottom — switch to Side-by-side (" + Command.TOGGLE_SPLIT.shortcutText() + ")"));
			}
			double targetDivider = viewState.editorDivider(horizontal);
			editorSplit.setDividerPositions(targetDivider);
			Platform.runLater(() -> {
				if (disposed || editorSplit == null) {
					return;
				}
				placingEditorDivider = true;
				try {
					editorSplit.setDividerPositions(viewState.editorDivider(horizontal));
					if (!editorSplit.getDividers().isEmpty()) {
						trackedEditorDivider = editorSplit.getDividers().get(0);
						trackedEditorDivider.positionProperty().addListener(editorDividerListener);
					}
				} finally {
					placingEditorDivider = false;
				}
			});
		} finally {
			placingEditorDivider = false;
		}
	}

	@FXML
	private void onToggleSidebar() {
		commands.run(Command.TOGGLE_SIDEBAR);
	}

	@FXML
	private void onToggleSplitLayout() {
		commands.run(Command.TOGGLE_SPLIT);
	}

	@FXML
	private void onUrlPreviewAction() {
		if (active == null) {
			return;
		}
		VariablePreview.Inspection inspection = VariablePreview.inspect(urlField.getText());
		if (!inspection.hasVariables()) {
			return;
		}
		if (inspection.hasMissing()) {
			appSettings.setQuickPanelVisible(true);
			return;
		}
		ClipboardContent content = new ClipboardContent();
		content.putString(inspection.resolvedText());
		Clipboard.getSystemClipboard().setContent(content);
		if (status != null) {
			status.show("Copied resolved URL preview");
		}
	}

	private void setupUrlGroup() {
	    urlGroup.sceneProperty().addListener((obs, oldScene, newScene) -> {
	        if (newScene == null) {
	            urlGroup.pseudoClassStateChanged(FOCUS_WITHIN, false);
	            return;
	        }
	        newScene.focusOwnerProperty().addListener((o, oldFocus, newFocus) ->
	                urlGroup.pseudoClassStateChanged(FOCUS_WITHIN, isDescendant(newFocus, urlGroup)));
	        urlGroup.pseudoClassStateChanged(FOCUS_WITHIN, isDescendant(newScene.getFocusOwner(), urlGroup));
	    });

	    urlGroup.setOnMousePressed(event -> {
	        Object target = event.getTarget();
	        if (!(target instanceof Node node)) {
	            return;
	        }
	        if (!isDescendant(node, methodCombo) && !isDescendant(node, urlField)) {
	            urlField.requestFocus();
	        }
	    });
	}

	private static boolean isDescendant(Node node, Node ancestor) {
	    for (Node current = node; current != null; current = current.getParent()) {
	        if (current == ancestor) {
	            return true;
	        }
	    }
	    return false;
	}

	private void refreshWelcome() {
		boolean empty = requestTabs.getTabs().isEmpty();
		boolean scenario = !empty && activeScenario != null;
		editorArea.setVisible(!empty && !scenario);
		editorArea.setManaged(!empty && !scenario);
		scenarioHost.setVisible(scenario);
		scenarioHost.setManaged(scenario);
		welcomeHost.setVisible(empty);
		welcomeHost.setManaged(empty);
		if (empty) {
			Project project = session.project();
			welcome.refresh(project == null ? null : project.name());
		}
	}

	private void setupResponse() {
		response = responsePanels.create();
		response.setOnSaveMock(this::saveResponseAsMock);
		response.setOnSaveVariable(this::saveResponseNodeAsVariable);
		responsePane.getChildren().setAll(response.getRoot());
	}

	private void saveResponseNodeAsVariable(JsonNodeItem node) {
		Project project = session.project();
		if (project == null || node == null) {
			return;
		}
		String activeEnvId = session.environmentIdProperty().get();
		Environment activeEnv = project.findEnvironment(activeEnvId).orElse(null);
		String envName = activeEnv == null ? "" : activeEnv.name();
		String suggested = JsonPathTreeBuilder.suggestedVarName(node);
		Optional<SaveResponseVariableDialog.Outcome> choice = SaveResponseVariableDialog.show(
				owner(), suggested, node.rawValue(), node.jsonPath(), envName);
		if (choice.isEmpty()) {
			return;
		}
		SaveResponseVariableDialog.Outcome out = choice.get();
		Variable nextVar = new Variable(out.key(), out.value(), true, out.secret());
		boolean useEnv = out.scope() == SaveResponseVariableDialog.TargetScope.ENVIRONMENT && activeEnv != null;
		session.updateProject(current -> {
			if (useEnv) {
				List<Environment> nextEnvs = new ArrayList<>(current.environments().size());
				for (Environment env : current.environments()) {
					if (env.id().equals(activeEnv.id())) {
						nextEnvs.add(env.withVariables(upsertVariable(env.variables(), nextVar)));
					} else {
						nextEnvs.add(env);
					}
				}
				return current.withEnvironments(nextEnvs);
			}
			return current.withVariables(upsertVariable(current.variables(), nextVar));
		});
		if (status != null) {
			status.show("Saved {{" + out.key() + "}} to " + (useEnv ? activeEnv.name() : "Project variables"));
		}
	}

	private static List<Variable> upsertVariable(List<Variable> existing, Variable nextVar) {
		List<Variable> result = new ArrayList<>(existing.size() + 1);
		boolean replaced = false;
		for (Variable item : existing) {
			if (item.key().equals(nextVar.key())) {
				result.add(nextVar);
				replaced = true;
			} else {
				result.add(item);
			}
		}
		if (!replaced) {
			result.add(nextVar);
		}
		return result;
	}

	private void saveResponseAsMock(ExchangeResult result) {
		if (active == null || result == null) {
			return;
		}
		MockSaveHelper.saveFromRequest(active.owner, active.draft, result, MockRule.Source.CAPTURED,
				"Saved mock rule: ", mocksDraft, navigation, status, owner());
	}

	private void setupSections() {
		queryTable = tables.create();
		queryTable.getRows().addListener((ListChangeListener<KeyValueRow>) change -> onQueryRowsChanged());
		headersTable = tables.create();
		headersTable.enableHeaderAutocomplete();
		headersTable.getRows().addListener((ListChangeListener<KeyValueRow>) change -> queueCheck());
		CollapsibleSectionView query = section("Query", queryTable, "=");
		CollapsibleSectionView headers = section("Headers", headersTable, ": ");

		authEditor = authEditors.create();
		authEditor.setOnChanged(this::queueCheck);
		CollapsibleSectionView auth = sections.create("Auth", authEditor.getRoot());
		authEditor.previewProperty().addListener((observable, oldValue, newValue) -> auth.setPreview(newValue));
		auth.setPreview(authEditor.getPreview());

		bodyEditor = bodyEditors.create();
		CollapsibleSectionView body = sections.create("Body", bodyEditor.getRoot());
		bodySection = body;
		bodyEditor.previewProperty().addListener((observable, oldValue, newValue) -> body.setPreview(newValue));
		body.setPreview(bodyEditor.getPreview());
		body.setHeaderContent(bodyEditor.getHeader());
		body.getRoot().getStyleClass().add("section-flush");
		body.setExpanded(true);

		VBox sectionBox = new VBox(query.getRoot(), headers.getRoot(), auth.getRoot(), body.getRoot());
		sectionBox.getStyleClass().add("editor-sections");
		VBox.setVgrow(body.getRoot(), Priority.ALWAYS);

		ScrollPane scroll = new ScrollPane(sectionBox);
		scroll.getStyleClass().add("editor-scroll");
		scroll.setFitToWidth(true);
		scroll.setFitToHeight(true);
		editorPane.getChildren().setAll(scroll, busy);
	}

	@FXML
	private void onBeforeSend() {
		currentRows.open();
	}

	@FXML
	private void onAfterResponse() {
		currentRows.openAfterResponse();
	}

	@FXML
	private void onCopyCurl() {
		if (active == null) {
			return;
		}
		refreshEdits();
		Project preview = ProjectTree.withRequest(active.owner.project(), active.draft);
		String envId = active.owner.environmentIdProperty().get();
		RequestSettings defaultSettings = appSettings == null ? null : appSettings.defaultRequestSettings();
		try {
			CurlCopyHelper.copyToClipboard(preview, envId, active.owner.capturedLayer(envId), active.id, defaultSettings);
			status.show("Copied cURL (secrets masked)");
		} catch (RuntimeException error) {
			status.show("Could not build cURL: " + message(error));
		}
	}

	private void publishRows(OpenRequest state) {
		showRowCount(state.draft.computed().size() + state.draft.prerequisites().size());
		showCaptureCount(state.draft.captures().size());
		currentRows.show(new CurrentRequestRows.Target(state,
				find(state).map(RequestItem::name).orElse(state.draft.name()), state.draft.computed(),
				rows -> applyRows(state, rows), () -> previewRows(state),
				rows -> Inheritance.inheritedRows(state.owner.project(), state.id, rows),
				state.draft.captures(), rows -> applyCaptureRows(state, rows),
				() -> state.owner.captureResults(state.id),
				state.draft.prerequisites(), rows -> applyPrerequisiteRows(state, rows),
				choicesFor(state), inheritedPrerequisites(state)));
	}

	private void showRowCount(int count) {
		beforeSendButton.setText(count == 0 ? "Before send" : "Before send (" + count + ")");
	}

	private void showCaptureCount(int count) {
		afterResponseButton.setText(count == 0 ? "After response" : "After response (" + count + ")");
	}

	private void applyPrerequisiteRows(OpenRequest state, List<Prerequisite> rows) {
		if (state != active || loading) {
			return;
		}
		state.draft = state.draft.withPrerequisites(rows);
		showRowCount(state.draft.computed().size() + rows.size());
		refreshEdits();
	}

	private static Map<String, String> choicesFor(OpenRequest state) {
		Map<String, String> choices = Prerequisites.choices(state.owner.project());
		choices.remove(state.id);
		return choices;
	}

	private static List<String> inheritedPrerequisites(OpenRequest state) {
		Project project = state.owner.project();
		if (project.findItem(state.id).isEmpty()) {
			return List.of();
		}
		Project bare = ProjectTree.withRequest(project, state.draft.withPrerequisites(List.of()));
		Map<String, String> names = Prerequisites.choices(project);
		return Prerequisites.effective(bare, state.id).stream()
				.filter(row -> !row.requestId().equals(state.id))
				.map(row -> names.getOrDefault(row.requestId(), "(missing request)"))
				.toList();
	}

	private void applyCaptureRows(OpenRequest state, List<Capture> rows) {
		if (state != active || loading) {
			return;
		}
		state.draft = state.draft.withCaptures(rows);
		showCaptureCount(rows.size());
		refreshEdits();
	}

	private void applyRows(OpenRequest state, List<ComputedVariable> rows) {
		if (state != active || loading) {
			return;
		}
		state.draft = state.draft.withComputed(rows);
		showRowCount(rows.size() + state.draft.prerequisites().size());
		refreshEdits();
		refreshScope();
	}

	private Map<String, String> previewRows(OpenRequest state) {
		if (state != active) {
			return Map.of();
		}
		refreshEdits();
		Project preview = ProjectTree.withRequest(state.owner.project(), state.draft);
		String environmentId = state.owner.environmentIdProperty().get();
		return RequestPreparer.computedValues(preview, environmentId, state.id,
				state.owner.capturedLayer(environmentId));
	}

	private CollapsibleSectionView section(String title, KeyValueTableView table, String separator) {
		CollapsibleSectionView section = sections.create(title, table.getRoot());
		Runnable refresh = () -> {
			section.setCount(table.getRows().size());
			section.setPreview(preview(table.getRows(), separator));
		};
		table.getRows().addListener((ListChangeListener<KeyValueRow>) change -> refresh.run());
		refresh.run();
		return section;
	}

	private String preview(List<KeyValueRow> rows, String separator) {
		return rows.stream().filter(row -> !row.getKey().isBlank())
				.map(row -> row.getKey() + separator + row.getValue() + (row.isEnabled() ? "" : " (off)"))
				.collect(Collectors.joining("   "));
	}

	private void setupMethodCombo() {
		methodCombo.setItems(FXCollections.observableArrayList(HttpMethod.values()));
		methodCombo.setCellFactory(list -> new MethodCell());
		methodCombo.setButtonCell(new MethodCell());
		methodCombo.getSelectionModel().select(HttpMethod.GET);
	}

	private void hideTabContent() {
		Node header = requestTabs.lookup(".tab-header-area");
		if (header instanceof Region region) {
			requestTabs.minHeightProperty().bind(region.heightProperty());
			requestTabs.prefHeightProperty().bind(region.heightProperty());
			requestTabs.maxHeightProperty().bind(region.heightProperty());
		}
	}

	// ---------------------------------------------------------------- tabs

	private void open(String id) {
		if (id == null || id.isEmpty() || !session.isOpen()) {
			return;
		}
		if (active != null && active.id.equals(id)) {
			return;
		}
		if (activeScenario != null && activeScenario.id.equals(id)) {
			return;
		}
		OpenScenario existing = scenarios.get(id);
		if (existing != null) {
			requestTabs.getSelectionModel().select(existing.tab);
			return;
		}
		OpenProject scenarioOwner = session.activeProperty().get();
		Optional<ScenarioItem> scenarioItem = findScenario(id);
		if (scenarioOwner != null && scenarioItem.isPresent()) {
			requestTabs.getSelectionModel().select(addScenarioTab(scenarioOwner, scenarioItem.get(), -1, null).tab);
			return;
		}
		OpenRequest state = open.get(id);
		if (state == null) {
			OpenProject owner = session.activeProperty().get();
			Optional<RequestItem> item = find(id);
			if (owner == null || item.isEmpty()) {
				return;
			}
			state = addTab(owner, item.get(), -1, null);
		}
		requestTabs.getSelectionModel().select(state.tab);
	}

	private OpenRequest addTab(OpenProject owner, RequestItem item, int index, RequestItem draft) {
		OpenRequest state = new OpenRequest(owner, item);
		if (draft != null) {
			state.baseline = item;
			state.draft = draft.withName(item.name());
			state.showMethod(state.draft.method());
			state.showDirty(true);
		}
		state.showProject(session.projects().size() > 1);
		state.tab.setUserData(state);
		state.tab.setOnCloseRequest(event -> onCloseRequest(event, state));
		state.tab.setContextMenu(tabMenu(state.tab));
		open.put(item.id(), state);
		if (index < 0 || index > requestTabs.getTabs().size()) {
			requestTabs.getTabs().add(state.tab);
		} else {
			requestTabs.getTabs().add(index, state.tab);
		}
		return state;
	}

	private OpenScenario addScenarioTab(OpenProject owner, ScenarioItem item, int index, ScenarioItem draft) {
		OpenScenario state = new OpenScenario(owner, item);
		if (draft != null) {
			state.draft = ScenarioEdit.withContent(item, draft);
			state.showDirty(true);
		}
		state.showProject(session.projects().size() > 1);
		state.tab.setUserData(state);
		state.tab.setOnCloseRequest(event -> onScenarioCloseRequest(event, state));
		state.tab.setContextMenu(tabMenu(state.tab));
		scenarios.put(item.id(), state);
		if (index < 0 || index > requestTabs.getTabs().size()) {
			requestTabs.getTabs().add(state.tab);
		} else {
			requestTabs.getTabs().add(index, state.tab);
		}
		return state;
	}

	private void showScenario(OpenScenario next) {
		activeScenario = next;
		if (next != null) {
			scenarioView(next).ifPresent(scenarioPane::show);
			if (session.activeProperty().get() == next.owner) {
				session.selectedRequestIdProperty().set(next.id);
			} else {
				session.selectRequest(next.owner.id(), next.id);
			}
		}
		refreshWelcome();
	}

	private Optional<ScenarioItem> findScenario(String id) {
		Project project = session.project();
		if (project == null) {
			return Optional.empty();
		}
		return project.findItem(id).filter(ScenarioItem.class::isInstance).map(ScenarioItem.class::cast);
	}

	private Optional<ScenarioItem> scenarioView(OpenScenario state) {
		return findScenario(state).map(item -> ScenarioEdit.withContent(item, state.draft));
	}

	private void refreshScenarioDirty(OpenScenario state) {
		findScenario(state).ifPresent(item -> state.showDirty(!ScenarioEdit.sameContent(item, state.draft)));
	}

	private Optional<ScenarioItem> findScenario(OpenScenario state) {
		if (!session.projects().contains(state.owner)) {
			return Optional.empty();
		}
		return state.owner.project().findItem(state.id).filter(ScenarioItem.class::isInstance)
				.map(ScenarioItem.class::cast);
	}

	private void onTabsChanged(ListChangeListener.Change<? extends Tab> change) {
		while (change.next()) {
			if (change.wasRemoved()) {
				for (Tab tab : change.getRemoved()) {
					OpenScenario removedScenario = scenarioOf(tab);
					if (removedScenario != null) {
						scenarios.remove(removedScenario.id);
					}
					OpenRequest state = stateOf(tab);
					if (state != null) {
						runService.cancel(state.id);
						runService.forget(state.id);
						open.remove(state.id);
					}
				}
			}
		}
	}

	private void onProjectsChanged(ListChangeListener.Change<? extends OpenProject> change) {
		while (change.next()) {
			if (change.wasRemoved()) {
				for (OpenProject removed : change.getRemoved()) {
					for (OpenRequest state : List.copyOf(open.values())) {
						if (state.owner == removed) {
							requestTabs.getTabs().remove(state.tab);
						}
					}
					for (OpenScenario state : List.copyOf(scenarios.values())) {
						if (state.owner == removed) {
							requestTabs.getTabs().remove(state.tab);
						}
					}
					removed.setDrafts(Map.of());
					removed.setScenarioDrafts(Map.of());
				}
			}
			if (change.wasAdded()) {
				for (OpenProject added : change.getAddedSubList()) {
					restoreTabs(added);
				}
			}
		}
		refreshProjectLabels();
	}

	private void restoreTabs(OpenProject project) {
		if (savedOrder.isEmpty()) {
			return;
		}
		String prefix = project.id() + "/";
		Tab before = requestTabs.getSelectionModel().getSelectedItem();
		boolean any = false;
		boolean outer = restoring;
		restoring = true;
		try {
			for (String key : List.copyOf(savedOrder)) {
				if (!key.startsWith(prefix)) {
					continue;
				}
				String requestId = key.substring(prefix.length());
				if (open.containsKey(requestId) || scenarios.containsKey(requestId)) {
					continue;
				}
				Optional<ScenarioItem> savedScenario = project.project().findItem(requestId)
						.filter(ScenarioItem.class::isInstance).map(ScenarioItem.class::cast);
				if (savedScenario.isPresent()) {
					ScenarioItem scenarioDraft = project.scenarioDrafts().get(requestId);
					boolean scenarioEdited = scenarioDraft != null
							&& !ScenarioEdit.sameContent(scenarioDraft, savedScenario.get());
					addScenarioTab(project, savedScenario.get(), insertIndex(key), scenarioEdited ? scenarioDraft : null);
					any = true;
					continue;
				}
				Optional<RequestItem> item = project.project().findItem(requestId)
						.filter(RequestItem.class::isInstance).map(RequestItem.class::cast);
				if (item.isPresent()) {
					RequestItem draft = project.drafts().get(requestId);
					boolean edited = draft != null && !sameContent(draft, item.get());
					addTab(project, item.get(), insertIndex(key), edited ? draft : null);
					any = true;
				}
			}
		} finally {
			restoring = outer;
		}
		if (!any) {
			return;
		}
		if (savedSelected.startsWith(prefix)) {
			String savedId = savedSelected.substring(prefix.length());
			OpenRequest target = open.get(savedId);
			OpenScenario savedTarget = scenarios.get(savedId);
			savedSelected = "";
			if (target != null) {
				requestTabs.getSelectionModel().select(target.tab);
			} else if (savedTarget != null) {
				requestTabs.getSelectionModel().select(savedTarget.tab);
			}
		} else if (before != null) {
			requestTabs.getSelectionModel().select(before);
		}
		if (!restoring) {
			persistTabs();
		}
	}

	private int insertIndex(String key) {
		int rank = savedOrder.indexOf(key);
		int position = requestTabs.getTabs().size();
		for (int i = requestTabs.getTabs().size() - 1; i >= 0; i--) {
			String existing = keyOf(requestTabs.getTabs().get(i));
			int other = existing == null ? -1 : savedOrder.indexOf(existing);
			if (other >= 0 && other < rank) {
				return i + 1;
			}
			if (other > rank) {
				position = i;
			}
		}
		return position;
	}

	private void persistTabs() {
		if (disposed || restoring || session.slots().stream().anyMatch(slot -> slot.state() == ProjectSlot.State.LOADING)) {
			return;
		}
		List<String> keys = new ArrayList<>();
		for (Tab tab : requestTabs.getTabs()) {
			String key = keyOf(tab);
			if (key != null) {
				keys.add(key);
			}
		}
		String selected = active != null ? active.owner.id() + "/" + active.id
				: activeScenario != null ? activeScenario.owner.id() + "/" + activeScenario.id : "";
		tabStore.saveTabs(keys, selected);
		persistDrafts();
	}

	private void persistDrafts() {
		if (disposed || restoring || session.slots().stream().anyMatch(slot -> slot.state() == ProjectSlot.State.LOADING)) {
			return;
		}
		for (OpenProject project : session.projects()) {
			Map<String, RequestItem> drafts = new LinkedHashMap<>();
			for (OpenRequest state : open.values()) {
				if (state.owner == project && state.dirty && state.draft.body().text().length() <= 1_000_000) {
					drafts.put(state.id, state.draft);
				}
			}
			project.setDrafts(drafts);
			Map<String, ScenarioItem> scenarioDrafts = new LinkedHashMap<>();
			for (OpenScenario state : scenarios.values()) {
				if (state.owner == project && state.dirty) {
					scenarioDrafts.put(state.id, state.draft);
				}
			}
			project.setScenarioDrafts(scenarioDrafts);
		}
	}

	private void onProjectActivated(OpenProject next) {
		refreshWelcome();
		refreshScope();
		refreshCrumbs();
		if (next == null) {
			return;
		}
		String wanted = session.selectedRequestIdProperty().get();
		if (wanted != null && !wanted.isEmpty()) {
			open(wanted);
			return;
		}
		if (active != null && active.owner == next) {
			return;
		}
		for (OpenRequest state : open.values()) {
			if (state.owner == next) {
				requestTabs.getSelectionModel().select(state.tab);
				return;
			}
		}
	}

	private void refreshProjectLabels() {
		boolean many = session.projects().size() > 1;
		open.values().forEach(state -> state.showProject(many));
		scenarios.values().forEach(state -> state.showProject(many));
	}

	private void activate(OpenRequest next) {
		if (next == active) {
			return;
		}
		refreshEdits();
		active = next;
		if (next == null) {
			busy.hide();
			clearEditors();
			session.selectedRequestIdProperty().set("");
			return;
		}
		if (!heavy(next.draft)) {
			populate(next);
			return;
		}
		loading = true;
		currentRows.clear();
		setEditable(false);
		busy.show("Opening " + next.title.getText() + "...");
		PauseTransition frame = new PauseTransition(Duration.millis(40));
		frame.setOnFinished(event -> {
			if (!disposed && active == next) {
				populate(next);
			}
		});
		frame.play();
	}

	private void populate(OpenRequest next) {
		loading = true;
		try {
			fill(next.draft);
			if (next.baseline == null) {
				next.baseline = collect(next);
				next.draft = next.baseline;
			}
		} finally {
			loading = false;
		}
		busy.hide();
		setEditable(true);
		publishRows(next);
		showResultOf(next);
		refreshResponseHistory(next);
		refreshRunning();
		syncSession(next);
		refreshUrlPreview();
	}

	private static boolean heavy(RequestItem item) {
		return item.body().text().length() > HEAVY_BODY;
	}

	private void syncSession(OpenRequest next) {
		if (session.activeProperty().get() == next.owner) {
			session.selectedRequestIdProperty().set(next.id);
		} else {
			session.selectRequest(next.owner.id(), next.id);
		}
	}

	private void syncTabs() {
		boolean many = session.projects().size() > 1;
		for (OpenRequest state : List.copyOf(open.values())) {
			Optional<RequestItem> item = find(state);
			if (item.isEmpty()) {
				requestTabs.getTabs().remove(state.tab);
			} else {
				state.rename(item.get().name());
				state.showProject(many);
			}
		}
		for (OpenScenario state : List.copyOf(scenarios.values())) {
			Optional<ScenarioItem> item = findScenario(state);
			if (item.isEmpty()) {
				requestTabs.getTabs().remove(state.tab);
			} else {
				state.rename(item.get().name());
				state.showProject(many);
				if (!state.dirty) {
					state.draft = item.get();
				}
				if (state == activeScenario) {
					scenarioPane.show(ScenarioEdit.withContent(item.get(), state.draft));
				}
			}
		}
	}

	private static OpenRequest stateOf(Tab tab) {
		return tab != null && tab.getUserData() instanceof OpenRequest state ? state : null;
	}

	private static OpenScenario scenarioOf(Tab tab) {
		return tab != null && tab.getUserData() instanceof OpenScenario state ? state : null;
	}

	private static String keyOf(Tab tab) {
		OpenRequest request = stateOf(tab);
		if (request != null) {
			return request.owner.id() + "/" + request.id;
		}
		OpenScenario scenario = scenarioOf(tab);
		return scenario == null ? null : scenario.owner.id() + "/" + scenario.id;
	}

	// -------------------------------------------------- dirty and closing

	private void watchEdits() {
		urlField.textProperty().addListener((obs, oldValue, newValue) -> queueCheck());
		methodCombo.valueProperty().addListener((obs, oldValue, newValue) -> queueCheck());
		editorPane.addEventFilter(KeyEvent.KEY_RELEASED, event -> queueCheck());
		editorPane.addEventFilter(ActionEvent.ACTION, event -> queueCheck());
		editorPane.addEventFilter(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, event -> queueCheck());
	}

	private void queueCheck() {
		if (loading || disposed) {
			return;
		}
		editCheckTimer.playFromStart();
	}

	private void refreshEdits() {
		editCheckTimer.stop();
		if (disposed || active == null || loading) {
			return;
		}
		RequestItem edited = collect(active);
		active.draft = edited;
		active.showMethod(edited.method());
		active.showDirty(!sameContent(edited, active.baseline));
		draftTimer.playFromStart();
	}

	private List<String> datasetColumnsForRequest(Project project, String requestId) {
		if (project == null || requestId == null || requestId.isBlank()) {
			return List.of();
		}
		Set<String> cols = new LinkedHashSet<>();
		collectDatasetColumns(project.items(), requestId, cols);
		return List.copyOf(cols);
	}

	private void collectDatasetColumns(List<ProjectItem> items, String requestId, Set<String> out) {
		for (ProjectItem item : items) {
			if (item instanceof Folder folder) {
				collectDatasetColumns(folder.items(), requestId, out);
			} else if (item instanceof ScenarioItem scenario && scenario.dataset() != null
					&& scenario.dataset().isConfigured() && referencesRequest(scenario, requestId)) {
				DatasetConfig cfg = scenario.dataset();
				try {
					Path path = Path.of(cfg.filePath());
					if (Files.isRegularFile(path)) {
						FileTime modified = Files.getLastModifiedTime(path);
						String key = path.toAbsolutePath() + "|" + cfg.delimiter() + "|" + cfg.hasHeader();
						CachedDatasetColumns cached = datasetColumnsCache.get(key);
						if (cached != null && Objects.equals(cached.lastModified(), modified)) {
							out.addAll(cached.columns());
						} else {
							List<String> cols = List.copyOf(CsvData.read(path, new DatasetConfig(cfg.filePath(),
									cfg.delimiter(), cfg.hasHeader(), 0, 0, cfg.stopOnFailure())).columns());
							datasetColumnsCache.put(key, new CachedDatasetColumns(modified, cols));
							out.addAll(cols);
						}
					}
				} catch (IOException | RuntimeException ignored) {
				}
			}
		}
	}

	private static boolean referencesRequest(ScenarioItem scenario, String requestId) {
		for (Step step : scenario.steps()) {
			if (requestId.equals(step.requestId())) {
				return true;
			}
		}
		return false;
	}

	private void refreshScope() {
		if (activeScenario != null) {
			scenarioPane.refreshScope();
			VariableStyler.refreshAll();
			return;
		}
		try {
			if (active == null) {
				VariableScope.update(null);
				VariablePreview.setSecretVariables(Set.of());
				VariableStyler.refreshAll();
				refreshUrlPreview();
				return;
			}
			Project project = active.owner.project().findItem(active.id).isPresent()
					? ProjectTree.withRequest(active.owner.project(), active.draft)
					: active.owner.project();
			String envId = active.owner.environmentIdProperty().get();
			List<String> dsCols = datasetColumnsForRequest(project, active.id);
			List<Variable> captured = active.owner.capturedLayer(envId);
			if (dsCols.isEmpty()) {
				VariableScope.update(VariableResolver.forItem(project, envId, active.id, List.of(), List.of(),
						captured));
			} else {
				VariableScope.update(
						VariableResolver.forItem(project, envId, active.id, List.of(),
								ScenarioScope.datasetPlaceholders(dsCols), captured),
						CsvData.variableNames(dsCols));
			}
			VariablePreview.setSecretVariables(collectSecretKeys(project, envId, active.id));
		} catch (RuntimeException e) {
			VariableScope.update(null);
			VariablePreview.setSecretVariables(Set.of());
		}
		VariableStyler.refreshAll();
		refreshUrlPreview();
	}

	private static Set<String> collectSecretKeys(Project project, String envId, String itemId) {
		Set<String> secrets = new LinkedHashSet<>();
		if (project == null) {
			return secrets;
		}
		for (Variable v : project.variables()) {
			if (v.enabled() && v.secret() && !v.key().isBlank()) {
				secrets.add(v.key());
			}
		}
		project.findEnvironment(envId).ifPresent(env -> {
			for (Variable v : env.variables()) {
				if (v.enabled() && v.secret() && !v.key().isBlank()) {
					secrets.add(v.key());
				}
			}
		});
		List<Folder> folders = folderChain(project.items(), itemId);
		if (folders != null) {
			for (Folder folder : folders) {
				for (Variable v : folder.variables()) {
					if (v.enabled() && v.secret() && !v.key().isBlank()) {
						secrets.add(v.key());
					}
				}
			}
		}
		return secrets;
	}

	private void onUrlFieldChanged(String value) {
		if (!loading && !syncingUrlQuery && active != null && queryTable != null) {
			syncingUrlQuery = true;
			try {
				UrlQuerySync.applyUrlToRows(value, queryTable.getRows());
			} finally {
				syncingUrlQuery = false;
			}
		}
		refreshUrlPreview();
	}

	private void onQueryRowsChanged() {
		if (loading || syncingUrlQuery || active == null) {
			return;
		}
		syncingUrlQuery = true;
		try {
			String next = UrlQuerySync.formatUrlFromRows(urlField.getText(), queryTable.getRows());
			if (!next.equals(urlField.getText())) {
				urlField.setText(next);
			}
		} finally {
			syncingUrlQuery = false;
		}
		refreshUrlPreview();
		queueCheck();
	}

	private void refreshUrlPreview() {
		if (urlPreviewBar == null) {
			return;
		}
		if (active == null) {
			urlPreviewBar.setVisible(false);
			urlPreviewBar.setManaged(false);
			urlGroup.getStyleClass().remove("has-missing-var");
			return;
		}
		VariablePreview.Inspection inspection = VariablePreview.inspect(urlField.getText());
		if (!inspection.hasVariables()) {
			urlPreviewBar.setVisible(false);
			urlPreviewBar.setManaged(false);
			urlGroup.getStyleClass().remove("has-missing-var");
			return;
		}
		urlPreviewBar.setVisible(true);
		urlPreviewBar.setManaged(true);
		urlPreviewBadge.getStyleClass().remove("url-preview-badge-warn");
		urlPreviewLabel.getStyleClass().remove("url-preview-text-warn");
		urlPreviewLabel.setText(VariablePreview.formatUrlSummary(inspection));
		if (inspection.hasMissing()) {
			if (!urlGroup.getStyleClass().contains("has-missing-var")) {
				urlGroup.getStyleClass().add("has-missing-var");
			}
			urlPreviewBadge.setText("!");
			urlPreviewBadge.getStyleClass().add("url-preview-badge-warn");
			urlPreviewLabel.getStyleClass().add("url-preview-text-warn");
			urlPreviewActionButton.setText("Variables");
			urlPreviewActionButton.setTooltip(new Tooltip("Open Quick Settings to define missing variables"));
		} else {
			urlGroup.getStyleClass().remove("has-missing-var");
			urlPreviewBadge.setText("→");
			urlPreviewActionButton.setText("Copy preview");
			urlPreviewActionButton.setTooltip(new Tooltip("Copy resolved URL preview"));
		}
	}

	private void onCloseRequest(Event event, OpenRequest state) {
		if (state == active) {
			refreshEdits();
		}
		if (!state.dirty) {
			return;
		}
		event.consume();
		AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Unsaved changes")
				.message("\"" + state.title.getText() + "\" has unsaved changes. Save before closing?")
				.addOwner(owner()).addButton("Save", () -> {
					if (saveRequest(state)) {
						closeTab(state);
					}
				}).addButton("Discard", () -> closeTab(state)).addButton("Cancel", null).build().showAsync();
	}

	// ------------------------------------------------------- tab context menu

	private ContextMenu tabMenu(Tab tab) {
		MenuItem close = new MenuItem("Close");
		MenuItem closeOthers = new MenuItem("Close Others");
		MenuItem closeAll = new MenuItem("Close All");
		MenuItem closeLeft = new MenuItem("Close Tabs to the Left");
		MenuItem closeRight = new MenuItem("Close Tabs to the Right");
		MenuItem closeUnmodified = new MenuItem("Close Unmodified");
		MenuItem save = new MenuItem("Save");
		MenuItem selectInTree = new MenuItem("Select in Requests");
		close.setOnAction(event -> closeTabs(List.of(tab)));
		closeOthers.setOnAction(event -> {
			requestTabs.getSelectionModel().select(tab);
			closeTabs(tabs().stream().filter(other -> other != tab).toList());
		});
		closeAll.setOnAction(event -> closeTabs(tabs()));
		closeLeft.setOnAction(event -> {
			List<Tab> all = tabs();
			requestTabs.getSelectionModel().select(tab);
			closeTabs(all.subList(0, Math.max(0, all.indexOf(tab))));
		});
		closeRight.setOnAction(event -> {
			List<Tab> all = tabs();
			requestTabs.getSelectionModel().select(tab);
			int index = all.indexOf(tab);
			closeTabs(index < 0 ? List.of() : all.subList(index + 1, all.size()));
		});
		closeUnmodified.setOnAction(event -> {
			refreshEdits();
			removeTabs(tabs().stream().filter(other -> !isDirty(other)).toList());
		});
		save.setOnAction(event -> saveTab(tab));
		selectInTree.setOnAction(event -> selectInTree(tab));
		ContextMenu menu = new ContextMenu(close, closeOthers, closeAll, new SeparatorMenuItem(), closeLeft, closeRight,
				closeUnmodified, new SeparatorMenuItem(), save, selectInTree);
		menu.setOnShowing(event -> {
			refreshEdits();
			List<Tab> all = tabs();
			int index = all.indexOf(tab);
			closeOthers.setDisable(all.size() < 2);
			closeLeft.setDisable(index <= 0);
			closeRight.setDisable(index < 0 || index >= all.size() - 1);
			closeUnmodified.setDisable(all.stream().allMatch(this::isDirty));
			save.setDisable(!isDirty(tab));
		});
		return menu;
	}

	private List<Tab> tabs() {
		return List.copyOf(requestTabs.getTabs());
	}

	private boolean isDirty(Tab tab) {
		OpenRequest request = stateOf(tab);
		if (request != null) {
			return request.dirty;
		}
		OpenScenario scenario = scenarioOf(tab);
		return scenario != null && scenario.dirty;
	}

	private String titleOf(Tab tab) {
		OpenRequest request = stateOf(tab);
		if (request != null) {
			return request.title.getText();
		}
		OpenScenario scenario = scenarioOf(tab);
		return scenario != null ? scenario.title.getText() : String.valueOf(tab.getText());
	}

	private boolean saveTab(Tab tab) {
		OpenRequest request = stateOf(tab);
		if (request != null) {
			return saveRequest(request);
		}
		OpenScenario scenario = scenarioOf(tab);
		return scenario == null || saveItem(scenario.owner, scenario.id);
	}

	/** Closes the tabs, asking once about unsaved changes. Cancelling the question closes none of them. */
	private void closeTabs(List<Tab> targets) {
		if (targets.isEmpty()) {
			return;
		}
		refreshEdits();
		List<Tab> dirty = targets.stream().filter(this::isDirty).toList();
		if (dirty.isEmpty()) {
			removeTabs(targets);
			return;
		}
		String message;
		if (dirty.size() == 1) {
			message = "\"" + titleOf(dirty.get(0)) + "\" has unsaved changes. Save before closing?";
		} else {
			String names = dirty.stream().limit(5).map(tab -> "\"" + titleOf(tab) + "\"")
					.collect(Collectors.joining(", "));
			String more = dirty.size() > 5 ? " and " + (dirty.size() - 5) + " more" : "";
			message = dirty.size() + " tabs have unsaved changes: " + names + more + ". Save before closing?";
		}
		AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Unsaved changes").message(message)
				.addOwner(owner()).addButton(dirty.size() == 1 ? "Save" : "Save All", () -> {
					for (Tab tab : dirty) {
						if (!saveTab(tab)) {
							return;
						}
					}
					removeTabs(targets);
				}).addButton("Discard", () -> removeTabs(targets)).addButton("Cancel", null).build().showAsync();
	}

	private void removeTabs(List<Tab> tabs) {
		if (!tabs.isEmpty()) {
			Platform.runLater(() -> requestTabs.getTabs().removeAll(tabs));
		}
	}

	private void selectInTree(Tab tab) {
		OpenRequest request = stateOf(tab);
		OpenScenario scenario = scenarioOf(tab);
		OpenProject owner = request != null ? request.owner : scenario != null ? scenario.owner : null;
		String id = request != null ? request.id : scenario != null ? scenario.id : "";
		if (owner == null) {
			return;
		}
		if (session.activeProperty().get() != owner) {
			session.activateProject(owner.id());
		}
		requestTabs.getSelectionModel().select(tab);
		if (id.equals(session.selectedRequestIdProperty().get())) {
			session.selectedRequestIdProperty().set("");
		}
		session.selectedRequestIdProperty().set(id);
	}

	private void closeTab(OpenRequest state) {
		Platform.runLater(() -> requestTabs.getTabs().remove(state.tab));
	}

	private void onScenarioCloseRequest(Event event, OpenScenario state) {
		if (!state.dirty) {
			return;
		}
		event.consume();
		AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Unsaved changes")
				.message("\"" + state.title.getText() + "\" has unsaved changes. Save before closing?")
				.addOwner(owner()).addButton("Save", () -> {
					if (saveItem(state.owner, state.id)) {
						Platform.runLater(() -> requestTabs.getTabs().remove(state.tab));
					}
				}).addButton("Discard", () -> Platform.runLater(() -> requestTabs.getTabs().remove(state.tab)))
				.addButton("Cancel", null).build().showAsync();
	}

	private boolean saveRequest(OpenRequest state) {
		return saveItem(state.owner, state.id);
	}

	private boolean saveItem(OpenProject owner, String id) {
		if (session.activeProperty().get() != owner) {
			session.activateProject(owner.id());
		}
		saveOnly = id;
		try {
			session.save();
			return true;
		} catch (IOException e) {
			AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Could not save")
					.message(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()).addOwner(owner())
					.addButton("OK", null).build().showAsync();
			return false;
		} finally {
			saveOnly = "";
		}
	}

	private void commit() {
		if (saveOnly.isEmpty()) {
			OpenProject tabOwner = activeTabOwner();
			if (tabOwner != null && session.activeProperty().get() != tabOwner) {
				session.activateProject(tabOwner.id());
			}
		}
		OpenProject current = session.activeProperty().get();
		if (current == null) {
			return;
		}
		refreshEdits();
		String targetId = !saveOnly.isEmpty() ? saveOnly : activeTargetId();
		if (targetId.isEmpty()) {
			return;
		}
		for (OpenRequest state : open.values()) {
			if (state.owner != current || !state.dirty || !targetId.equals(state.id)) {
				continue;
			}
			find(state).ifPresent(item -> current.updateRequest(state.draft.withName(item.name())));
		}
		for (OpenScenario state : scenarios.values()) {
			if (state.owner != current || !state.dirty || !targetId.equals(state.id)) {
				continue;
			}
			findScenario(state).ifPresent(item -> {
				ScenarioItem merged = ScenarioEdit.withContent(item, state.draft);
				current.updateProject(project -> ProjectTree.withScenario(project, merged));
			});
		}
	}

	private OpenProject activeTabOwner() {
		if (active != null) {
			return active.owner;
		}
		return activeScenario != null ? activeScenario.owner : null;
	}

	private String activeTargetId() {
		if (active != null) {
			return active.id;
		}
		return activeScenario != null ? activeScenario.id : "";
	}

	private Set<String> dirtyRequestIds() {
		refreshEdits();
		Set<String> ids = new HashSet<>();
		for (OpenRequest state : open.values()) {
			if (state.dirty) {
				ids.add(state.id);
			}
		}
		return ids;
	}

	private void reloadRequests(Set<String> ids) {
		for (String id : ids) {
			OpenRequest state = open.get(id);
			if (state == null || state.dirty) {
				continue;
			}
			Optional<RequestItem> item = find(state);
			if (item.isEmpty()) {
				continue;
			}
			state.baseline = null;
			state.draft = item.get();
			state.showMethod(item.get().method());
			if (state == active) {
				populate(state);
			}
		}
	}

	private void markSaved() {
		for (OpenRequest state : open.values()) {
			if (state.dirty && find(state).map(item -> sameContent(item, state.draft)).orElse(false)) {
				state.baseline = state.draft;
				state.showDirty(false);
			}
		}
		for (OpenScenario state : scenarios.values()) {
			if (state.dirty && findScenario(state).map(item -> ScenarioEdit.sameContent(item, state.draft)).orElse(false)) {
				state.showDirty(false);
			}
		}
		persistDrafts();
	}

	// ------------------------------------------------------ editors <-> item

	private void fill(RequestItem item) {
		methodCombo.getSelectionModel().select(item.method());
		List<KeyValue> mergedQuery = UrlQuerySync.mergeInitialQuery(item.url(), item.query());
		queryTable.setItems(mergedQuery);
		urlField.setText(UrlQuerySync.formatUrl(UrlQuerySync.stripQuery(item.url()), mergedQuery));
		headersTable.setItems(item.headers());
		authEditor.setConfig(item.auth() == null ? AuthConfig.inherit() : item.auth());
		bodyEditor.setBody(item.body());
	}

	private void clearEditors() {
		loading = true;
		try {
			urlField.clear();
			queryTable.setItems(List.of());
			headersTable.setItems(List.of());
			authEditor.setConfig(AuthConfig.inherit());
			bodyEditor.setBody(RequestBody.none());
		} finally {
			loading = false;
		}
		showRowCount(0);
		showCaptureCount(0);
		currentRows.clear();
		historyReloadTimer.stop();
		historyLoadToken++;
		response.clear();
		response.setRequestHistory("", List.of());
		setEditable(false);
		refreshRunning();
		refreshUrlPreview();
	}

	private RequestItem collect(OpenRequest state) {
		RequestItem original = state.draft;
		RequestBody edited = bodyEditor.getBody();
		boolean keepStored = edited.type() == BodyType.MULTIPART || edited.type() == BodyType.BINARY;
		HttpMethod method = methodCombo.getValue() == null ? original.method() : methodCombo.getValue();
		AuthConfig auth = authEditor.getConfig();
		if (auth.isInherit() && original.auth() == null) {
			auth = null;
		}
		return new RequestItem(original.id(), original.name(), method, UrlQuerySync.stripQuery(urlField.getText()), queryTable.getItems(),
				headersTable.getItems(), auth, keepStored ? original.body() : edited, original.settings(),
				original.manifestEndpointId(), original.imported(), original.computed(), original.captures(),
				original.prerequisites());
	}

	private static boolean sameContent(RequestItem a, RequestItem b) {
		return a.method() == b.method() && a.url().equals(b.url()) && a.query().equals(b.query())
				&& a.headers().equals(b.headers()) && Objects.equals(a.auth(), b.auth()) && a.body().equals(b.body())
				&& Objects.equals(a.settings(), b.settings()) && a.computed().equals(b.computed())
				&& a.captures().equals(b.captures()) && a.prerequisites().equals(b.prerequisites());
	}

	private Optional<RequestItem> find(String id) {
		Project project = session.project();
		if (project == null) {
			return Optional.empty();
		}
		return project.findItem(id).filter(RequestItem.class::isInstance).map(RequestItem.class::cast);
	}

	private Optional<RequestItem> find(OpenRequest state) {
		if (!session.projects().contains(state.owner)) {
			return Optional.empty();
		}
		return state.owner.project().findItem(state.id).filter(RequestItem.class::isInstance)
				.map(RequestItem.class::cast);
	}

	private void setEditable(boolean on) {
		editorPane.setDisable(!on);
		methodCombo.setDisable(!on);
		urlField.setDisable(!on);
		updateSend();
	}

	private void updateSend() {
		boolean running = active != null && runService.isRunning(active.id);
		sendButton.setDisable(active == null);
		sendIcon.getStyleClass().removeAll("icon-play", "icon-stop");
		sendIcon.getStyleClass().add(running ? "icon-stop" : "icon-play");
		sendButton.getStyleClass().remove("send-running");
		if (running) {
			sendButton.getStyleClass().add("send-running");
		}
		Tooltip tip = sendButton.getTooltip();
		if (tip == null) {
			tip = new Tooltip();
			sendButton.setTooltip(tip);
		}
		tip.setText(running ? "Stop request" : "Send request (Ctrl+Enter)");
	}

	@FXML
	private void onSend() {
		if (active != null && runService.isRunning(active.id)) {
			runService.cancel(active.id);
			return;
		}
		send();
	}

	private void send() {
		if (loading) {
			return;
		}

		if (active == null || runService.isRunning(active.id)) {
			return;
		}
		OpenRequest state = active;
		refreshEdits();
		RequestItem edited = state.draft.withName(find(state).map(RequestItem::name).orElse(state.draft.name()));
		Optional<BodyEditorView.ValidationError> rawBodyError = BodyEditorView.validateBody(edited.body());
		if (rawBodyError.isPresent()) {
			showBodyError(state, rawBodyError.get(), false);
			return;
		}
		PreparedRequest prepared;
		Project preview;
		String environmentId;
		try {
			preview = ProjectTree.withRequest(state.owner.project(), edited);
			if (!Prerequisites.effective(preview, edited.id()).isEmpty()) {
				dispatchAfterOthers(state, edited, preview);
				return;
			}
			RequestSettings defaultSettings = appSettings == null ? null : appSettings.defaultRequestSettings();
			environmentId = state.owner.environmentIdProperty().get();
			prepared = RequestPreparer.prepareWithCaptured(preview, environmentId, edited.id(), List.of(), List.of(),
					state.owner.capturedLayer(environmentId), List.of(), null, List.of(), "", defaultSettings);
		} catch (RuntimeException e) {
			runService.remember(state.id, new SendOutcome.Failed(FailureKind.INVALID_REQUEST, message(e)), List.of());
			showResultOf(state);
			return;
		}
		Optional<BodyEditorView.ValidationError> resolvedBodyError = BodyEditorView.validateBody(prepared.body());
		if (resolvedBodyError.isPresent()) {
			showBodyError(state, resolvedBodyError.get(), true);
			return;
		}
		if (prepared.unresolved().isEmpty()) {
			dispatch(state, edited, preview, environmentId, prepared);
			return;
		}
		PreparedRequest ready = prepared;
		Project project = preview;
		String chosen = environmentId;
		confirmUnresolved(ready.unresolved(), () -> dispatch(state, edited, project, chosen, ready));
	}

	private void dispatch(OpenRequest state, RequestItem sent, Project project, String environmentId,
			PreparedRequest prepared) {
		if (runService.isRunning(state.id)) {
			return;
		}
		String environmentName = project.findEnvironment(environmentId).map(Environment::name).orElse("");
		long sentAt = System.currentTimeMillis();
		long started = System.nanoTime();
		runService.run(state.id, runService.transport(project, environmentId), prepared,
				outcome -> finished(state, sent, prepared, environmentId, environmentName, sentAt, started, outcome));
	}

	private void finished(OpenRequest state, RequestItem sent, PreparedRequest prepared, String environmentId,
			String environmentName, long sentAt, long started, SendOutcome outcome) {
		OpenProject target = state.owner;
		record(target, state.id, outcome, started);
		if (outcome instanceof SendOutcome.Done done && !sent.captures().isEmpty()) {
			target.applyCaptures(state.id, sent.captures(), done.result().response(), environmentId);
			refreshCaptured(state);
		}
		history.record(target, sent, prepared, environmentName, sentAt, (System.nanoTime() - started) / 1_000_000, outcome);
	}

	private void refreshCaptured(OpenRequest state) {
		if (!disposed) {
			if (state == active) {
				publishRows(state);
			}
			refreshScope();
		}
	}

	private void dispatchAfterOthers(OpenRequest state, RequestItem sent, Project preview) {
		if (runService.isRunning(state.id)) {
			return;
		}
		OpenProject target = state.owner;
		String environmentId = target.environmentIdProperty().get();
		String environmentName = preview.findEnvironment(environmentId).map(Environment::name).orElse("");
		RequestSettings defaultSettings = appSettings == null ? null : appSettings.defaultRequestSettings();
		AtomicLong sentAt = new AtomicLong();
		AtomicLong started = new AtomicLong();
		AtomicReference<PreparedRequest> preparedRef = new AtomicReference<>();
		runService.runSteps(state.id, runService.transport(preview, environmentId), sender -> {
			Prerequisites.Outcome first = Prerequisites.run(preview, environmentId, sent.id(),
					prerequisiteHost(target, preview, environmentId, environmentName, defaultSettings, sender));
			if (!first.success()) {
				SendOutcome failure = first.failure() instanceof SendOutcome.Cancelled
						? first.failure()
						: new SendOutcome.Failed(FailureKind.OTHER, first.error());
				return new RequestRunService.Result(failure, List.of());
			}
			PreparedRequest prepared;
			try {
				prepared = onFx(() -> prepareNow(target, preview, environmentId, sent.id(), defaultSettings));
			} catch (CompletionException e) {
				return new RequestRunService.Result(new SendOutcome.Failed(FailureKind.INVALID_REQUEST,
						e.getCause() == null ? message(e) : e.getCause().getMessage()), List.of());
			}
			Optional<BodyEditorView.ValidationError> resolvedBodyError = BodyEditorView.validateBody(prepared.body());
			if (resolvedBodyError.isPresent()) {
				BodyEditorView.ValidationError error = resolvedBodyError.get();
				String msg = resolvedBodyMessage(error);
				Platform.runLater(() -> showBodyErrorDialog(state, error, msg, true));
				return new RequestRunService.Result(new SendOutcome.Failed(FailureKind.INVALID_REQUEST, msg), List.of());
			}
			preparedRef.set(prepared);
			sentAt.set(System.currentTimeMillis());
			started.set(System.nanoTime());
			return new RequestRunService.Result(sender.apply(prepared), prepared.unresolved());
		}, outcome -> {
			if (sentAt.get() == 0) {
				refreshCaptured(state);
				return;
			}
			finished(state, sent, preparedRef.get(), environmentId, environmentName, sentAt.get(), started.get(),
					outcome);
			refreshCaptured(state);
		});
	}

	private static PreparedRequest prepareNow(OpenProject target, Project project, String environmentId,
			String requestId, RequestSettings defaultSettings) {
		return RequestPreparer.prepareWithCaptured(project, environmentId, requestId, List.of(), List.of(),
				target.capturedLayer(environmentId), List.of(), null, List.of(), "", defaultSettings);
	}

	private Prerequisites.Host prerequisiteHost(OpenProject target, Project project, String environmentId,
			String environmentName, RequestSettings defaultSettings, Function<PreparedRequest, SendOutcome> sender) {
		return new Prerequisites.Host() {
			@Override
			public List<CapturedValues.Entry> captured() {
				return onFx(() -> target.capturedEntries(environmentId));
			}

			@Override
			public SendOutcome send(RequestItem request) {
				PreparedRequest prepared;
				try {
					prepared = onFx(() -> prepareNow(target, project, environmentId, request.id(), defaultSettings));
				} catch (CompletionException e) {
					return new SendOutcome.Failed(FailureKind.INVALID_REQUEST,
							e.getCause() == null ? message(e) : e.getCause().getMessage());
				}
				long sentAt = System.currentTimeMillis();
				long started = System.nanoTime();
				SendOutcome outcome = sender.apply(prepared);
				long millis = (System.nanoTime() - started) / 1_000_000;
				onFx(() -> {
					record(target, request.id(), outcome, started);
					history.record(target, request, prepared, environmentName, sentAt, millis, outcome);
					return null;
				});
				return outcome;
			}

			@Override
			public List<Captures.Result> capture(RequestItem request, ResponseData response) {
				return onFx(() -> target.applyCaptures(request.id(), request.captures(), response, environmentId));
			}
		};
	}

	private static <T> T onFx(Supplier<T> work) {
		CompletableFuture<T> result = new CompletableFuture<>();
		Platform.runLater(() -> {
			try {
				result.complete(work.get());
			} catch (RuntimeException e) {
				result.completeExceptionally(e);
			}
		});
		return result.join();
	}

	private void refreshResponseHistory(OpenRequest state) {
		long token = ++historyLoadToken;
		if (disposed || response == null) {
			return;
		}
		if (state == null || state.owner == null || history == null) {
			response.setRequestHistory("", List.of());
			return;
		}
		OpenProject owner = state.owner;
		String requestId = state.id;
		response.beginRequest(requestId);
		BackgroundTaskService.getInstance().executeTask(
				() -> {
					List<RequestHistoryEntry> entries = history.entries(owner);
					Map<String, HistoryPayload> payloads = history.payloads(owner);
					return ResponseHistoryEntry.forRequest(requestId, entries, payloads);
				},
				items -> {
					if (disposed || token != historyLoadToken || active != state) {
						return;
					}
					response.setRequestHistory(requestId, items);
				},
				error -> {
					if (disposed || token != historyLoadToken || active != state) {
						return;
					}
					response.setRequestHistory(requestId, List.of());
				});
	}

	private void showResultOf(OpenRequest state) {
		Optional<RequestRunService.Result> last = runService.lastResult(state.id);
		if (last.isPresent()) {
			show(state, last.get().outcome(), last.get().unresolved());
		} else {
			response.clear();
		}
	}

	private void refreshRunning() {
		boolean here = active != null && runService.isRunning(active.id);
		sendProgress.setVisible(here);
		if (here) {
			response.showSending(runService.startedNanos(active.id));
		}
		refreshLastRun();
	}

	private void showBodyError(OpenRequest state, BodyEditorView.ValidationError error, boolean resolved) {
		String msg = resolved ? resolvedBodyMessage(error) : error.message();
		runService.remember(state.id, new SendOutcome.Failed(FailureKind.INVALID_REQUEST, msg), List.of());
		showResultOf(state);
		showBodyErrorDialog(state, error, msg, resolved);
	}

	private void showBodyErrorDialog(OpenRequest state, BodyEditorView.ValidationError error, String msg,
			boolean resolved) {
		if (disposed || active != state) {
			return;
		}
		AlertDialog.builder().level(AlertDialog.Level.ERROR).title("Invalid " + error.format() + " body")
				.message(msg).addOwner(owner())
				.addButton("OK", () -> focusBodyError(state, resolved ? null : error.issue()))
				.build().showAsync();
	}

	private void focusBodyError(OpenRequest state, BodyValidator.Issue issue) {
		if (disposed || active != state) {
			return;
		}
		if (bodySection != null) {
			bodySection.setExpanded(true);
		}
		Platform.runLater(() -> bodyEditor.revealIssue(issue));
	}

	private static String resolvedBodyMessage(BodyEditorView.ValidationError error) {
		return "After resolving variables, the request body is not valid " + error.format() + ".\n"
				+ error.message();
	}

	private void confirmUnresolved(List<String> names, Runnable proceed) {
		String list = names.stream().limit(8).map(name -> "${" + name + "}").collect(Collectors.joining(", "));
		String more = names.size() > 8 ? " and " + (names.size() - 8) + " more" : "";
		AlertDialog.builder().level(AlertDialog.Level.WARNING).title("Undefined variables")
				.message("These variables have no value: " + list + more
						+ ". In headers and body they are sent as written; in the URL the request will fail.")
				.addOwner(owner()).addButton("Send anyway", proceed).addButton("Cancel", null).build().showAsync();
	}

	private Stage owner() {
		return sendButton.getScene() != null && sendButton.getScene().getWindow() instanceof Stage stage ? stage : null;
	}

	private void show(OpenRequest state, SendOutcome outcome, List<String> unresolved) {
		if (outcome instanceof SendOutcome.Done done) {
			var snapshot = state.draft.imported();
			ContractChecker.Result contract = ContractChecker.verify(done.result().response().status(),
					done.result().response().body(), snapshot);
			response.showResult(done.result(), unresolved, contract);
		} else if (outcome instanceof SendOutcome.Failed failed) {
			response.showFailure(failed.kind(), failed.message());
		} else {
			response.showCancelled();
		}
	}

	private static String message(RuntimeException error) {
		return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
	}

	private void record(OpenProject target, String requestId, SendOutcome outcome, long startedNanos) {
		if (target == null) {
			return;
		}
		long now = System.currentTimeMillis();
		if (outcome instanceof SendOutcome.Done done) {
			ResponseData data = done.result().response();
			target.recordRun(requestId, new LastRun(now, data.status(), data.totalMillis()));
		} else if (outcome instanceof SendOutcome.Failed) {
			target.recordRun(requestId, new LastRun(now, 0, (System.nanoTime() - startedNanos) / 1_000_000));
		}
	}

	private void refreshLastRun() {
		if (active == null) {
			lastRunLabel.setText("");
			return;
		}
		if (runService.isRunning(active.id)) {
			lastRunLabel.setText("Running…");
			return;
		}
		lastRunLabel.setText(active.owner.lastRun(active.id).map(WorkspaceController::describe).orElse("Not run yet"));
	}

	private static String describe(LastRun run) {
		ZonedDateTime when = Instant.ofEpochMilli(run.at()).atZone(ZoneId.systemDefault());
		DateTimeFormatter format = when.toLocalDate().equals(LocalDate.now()) ? TODAY_FORMAT : OTHER_DAY_FORMAT;
		String result = run.status() > 0 ? run.status() + " · " + run.millis() + " ms" : "Failed";
		return "Last run " + format.format(when) + " · " + result;
	}

	private void refreshCrumbs() {
		crumbBox.getChildren().clear();
		if (active == null) {
			return;
		}
		Project project = active.owner.project();
		List<Folder> allFolders = folderChain(project.items(), active.id);
		if (allFolders == null) {
			allFolders = List.of();
		}
		String name = find(active).map(RequestItem::name).orElse(active.draft.name());
		Label projectCrumb = crumb(project.name(), "crumb");
		Tooltip.install(projectCrumb, new Tooltip("Reveal project in Requests sidebar"));
		projectCrumb.setOnMouseClicked(event -> revealInSidebar(active.owner, project.id()));
		crumbBox.getChildren().add(projectCrumb);

		List<Folder> visibleFolders = allFolders;
		if (allFolders.size() > 3) {
			Label overflow = crumb("…", "crumb");
			List<Folder> hiddenFolders = List.copyOf(allFolders.subList(0, allFolders.size() - 2));
			Tooltip.install(overflow, new Tooltip("Show parent folders"));
			overflow.setOnMouseClicked(event -> showFolderMenu(overflow, active.owner, hiddenFolders));
			crumbBox.getChildren().addAll(crumbSeparator(), overflow);
			visibleFolders = allFolders.subList(allFolders.size() - 2, allFolders.size());
		}
		for (Folder folder : visibleFolders) {
			Label folderCrumb = crumb(folder.name(), "crumb");
			Tooltip.install(folderCrumb, new Tooltip("Reveal folder in Requests sidebar"));
			folderCrumb.setOnMouseClicked(event -> revealInSidebar(active.owner, folder.id()));
			crumbBox.getChildren().addAll(crumbSeparator(), folderCrumb);
		}
		Label requestCrumb = crumb(name + ".req", "crumb-current");
		requestCrumb.getStyleClass().add("crumb-clickable");
		Tooltip.install(requestCrumb, new Tooltip("Reveal request in Requests sidebar"));
		requestCrumb.setOnMouseClicked(event -> revealInSidebar(active.owner, active.id));
		crumbBox.getChildren().addAll(crumbSeparator(), requestCrumb);
	}

	private void showFolderMenu(Label anchor, OpenProject owner, List<Folder> folders) {
		ContextMenu menu = new ContextMenu();
		for (Folder folder : folders) {
			MenuItem item = new MenuItem(folder.name());
			item.setOnAction(event -> revealInSidebar(owner, folder.id()));
			menu.getItems().add(item);
		}
		menu.show(anchor, javafx.geometry.Side.BOTTOM, 0, 2);
	}

	private void revealInSidebar(OpenProject owner, String itemId) {
		if (itemId == null || itemId.isEmpty()) {
			return;
		}
		if (owner != null && session.activeProperty().get() != owner) {
			session.activateProject(owner.id());
		}
		boolean wasHidden = !viewState.treeVisibleProperty().get();
		if (wasHidden) {
			viewState.treeVisibleProperty().set(true);
			Platform.runLater(() -> viewState.requestReveal(itemId));
		} else {
			viewState.requestReveal(itemId);
		}
	}

	private static List<Folder> folderChain(List<ProjectItem> items, String requestId) {
		for (ProjectItem item : items) {
			if (item.id().equals(requestId)) {
				return new ArrayList<>();
			}
			if (item instanceof Folder folder) {
				List<Folder> inner = folderChain(folder.items(), requestId);
				if (inner != null) {
					inner.add(0, folder);
					return inner;
				}
			}
		}
		return null;
	}

	private static Label crumb(String text, String style) {
		Label label = new Label(text);
		label.getStyleClass().add(style);
		return label;
	}

	private static Label crumbSeparator() {
		return crumb("›", "crumb-sep");
	}

	private static final class OpenRequest {

		final String id;
		final OpenProject owner;
		final Tab tab = new Tab();
		final Label badge = new Label();
		final Label title = new Label();
		final Label project = new Label();
		final Region dot = new Region();
		RequestItem baseline;
		RequestItem draft;
		boolean dirty;

		OpenRequest(OpenProject owner, RequestItem item) {
			this.owner = owner;
			this.id = item.id();
			this.draft = item;
			project.getStyleClass().add("muted");
			project.setVisible(false);
			project.setManaged(false);
			dot.getStyleClass().add("tab-dirty");
			dot.setVisible(false);
			dot.setManaged(false);
			title.setText(item.name());
			title.setMaxWidth(180);
			showMethod(item.method());
			HBox header = new HBox(6, badge, title, project, dot);
			header.setAlignment(Pos.CENTER_LEFT);
			tab.setGraphic(header);
			tab.setClosable(true);
		}

		void showProject(boolean on) {
			project.setText("· " + owner.project().name());
			project.setVisible(on);
			project.setManaged(on);
			refreshText();
		}

		void showMethod(HttpMethod method) {
			badge.setText(method.shortLabel());
			badge.getStyleClass().removeIf(style -> style.startsWith("method-"));
			badge.getStyleClass().addAll("method-badge", "method-" + method.name().toLowerCase());
			refreshText();
		}

		void showDirty(boolean on) {
			dirty = on;
			dot.setVisible(on);
			dot.setManaged(on);
		}

		void refreshText() {
			String where = project.isVisible() ? " · " + owner.project().name() : "";
			tab.setText(badge.getText() + " " + title.getText() + ".req" + where);
			tab.setTooltip(new Tooltip(owner.project().name() + "  ›  " + title.getText() + ".req"));
		}

		void rename(String name) {
			title.setText(name);
			refreshText();
		}
	}

	private static final class OpenScenario {

		final String id;
		final OpenProject owner;
		final Tab tab = new Tab();
		final Label badge = new Label("SCN");
		final Label title = new Label();
		final Label project = new Label();
		final Region dot = new Region();
		ScenarioItem draft;
		boolean dirty;

		OpenScenario(OpenProject owner, ScenarioItem item) {
			this.owner = owner;
			this.id = item.id();
			this.draft = item;
			dot.getStyleClass().add("tab-dirty");
			dot.setVisible(false);
			dot.setManaged(false);
			project.getStyleClass().add("muted");
			project.setVisible(false);
			project.setManaged(false);
			badge.getStyleClass().add("method-badge");
			title.setText(item.name());
			title.setMaxWidth(180);
			HBox header = new HBox(6, badge, title, project, dot);
			header.setAlignment(Pos.CENTER_LEFT);
			tab.setGraphic(header);
			tab.setClosable(true);
			refreshText();
		}

		void showDirty(boolean on) {
			dirty = on;
			dot.setVisible(on);
			dot.setManaged(on);
		}

		void showProject(boolean on) {
			project.setText("· " + owner.project().name());
			project.setVisible(on);
			project.setManaged(on);
			refreshText();
		}

		void refreshText() {
			String where = project.isVisible() ? " · " + owner.project().name() : "";
			tab.setText(badge.getText() + " " + title.getText() + ".scn" + where);
			tab.setTooltip(new Tooltip(owner.project().name() + "  ›  " + title.getText() + ".scn"));
		}

		void rename(String name) {
			title.setText(name);
			refreshText();
		}
	}

	private static final class MethodCell extends ListCell<HttpMethod> {

		@Override
		protected void updateItem(HttpMethod method, boolean empty) {
			super.updateItem(method, empty);
			getStyleClass().removeIf(style -> style.startsWith("method-"));
			if (empty || method == null) {
				setText(null);
				return;
			}
			setText(method.shortLabel());
			getStyleClass().addAll("method-text", "method-" + method.name().toLowerCase());
		}
	}
}