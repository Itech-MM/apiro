package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.router.Router;
import io.github.itech_framework.java_fx.ui.dialog.AlertDialog;
import io.github.itech_mm.apiro.service.plugin.PluginException;
import io.github.itech_mm.apiro.service.plugin.PluginInstaller;
import io.github.itech_mm.apiro.service.plugin.PluginInstaller.InstallResult;
import io.github.itech_mm.apiro.service.plugin.PluginRecord;
import io.github.itech_mm.apiro.service.plugin.PluginScanResult;
import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.settings.GridUnit;
import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.IconPackCatalog;
import io.github.itech_mm.apiro.service.theme.IconPackDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Values;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

public final class AppSettingsDialog {
    private static final String APP_STYLESHEET = "/static/css/app.css";
    private static final String STYLESHEET = "/static/css/settings.css";
    private static final String DIALOG_STYLESHEET = "/static/css/dialog.css";
    private static final double FIELD_WIDTH = 220;

    private AppSettingsDialog() {
    }

    public static void open(Window owner, AppSettings settings, Router router, AppStatus status) {
        open(owner, settings, router, status, null);
    }

    public static void open(
            Window owner,
            AppSettings settings,
            Router router,
            AppStatus status,
            Runnable onMcpAccessChanged) {
        Values initial = settings.snapshot();
        GeneralPage general = new GeneralPage(owner, initial, settings.isCheckUpdatesOnStartup(), settings.logLevel());
        RequestsPage requests = new RequestsPage(initial);
        HistoryPage history = new HistoryPage(initial);
        DiagramPage diagram = new DiagramPage(initial);
        EditorSettingsPage[] editorRef = new EditorSettingsPage[1];
        PluginsPage[] pluginsRef = new PluginsPage[1];
        SettingsPage editorPage = lazyPage("Editor", () -> {
            EditorSettingsPage created = new EditorSettingsPage();
            editorRef[0] = created;
            return created.page();
        });
        SettingsPage pluginsPage = lazyPage("Plugins", () -> {
            PluginsPage created = new PluginsPage(owner, router, status);
            pluginsRef[0] = created;
            return created.page();
        });
        SettingsPage mcpPage = lazyPage("MCP access", () ->
                new McpAccessPage(owner, status, onMcpAccessChanged).page());
        List<SettingsPage> pages = List.of(general.page(), editorPage, requests.page(), history.page(),
                diagram.page(), pluginsPage, mcpPage);
        SettingsShell shell = new SettingsShell("Settings", "Application preferences", "PREFERENCES", pages);
        ChangeListener<PluginScanResult> pluginListener = (obs, previous, next) -> {
            general.refreshThemes();
            general.refreshIconPacks();
            if (pluginsRef[0] != null) {
                pluginsRef[0].render(next);
            }
        };
        ThemeManager.get().pluginsProperty().addListener(pluginListener);
        try {
            SettingsModal.create(owner instanceof Stage stage ? stage : null,
                    List.of(AppSettingsDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                            AppSettingsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                            AppSettingsDialog.class.getResource(STYLESHEET).toExternalForm()),
                    shell, "Save", () -> save(settings, router, status, pages, shell, general, editorRef[0], requests, history, diagram),
                    "Close").show();
        } finally {
            ThemeManager.get().pluginsProperty().removeListener(pluginListener);
        }
    }

    private static SettingsPage lazyPage(String title, Supplier<SettingsPage> factory) {
        StackPane host = new StackPane();
        host.setAlignment(Pos.CENTER);
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setMaxSize(24, 24);
        Label loadingLabel = new Label("Loading " + title + "...");
        loadingLabel.getStyleClass().add("settings-page-hint");
        VBox loading = new VBox(8, spinner, loadingLabel);
        loading.setAlignment(Pos.CENTER);
        host.getChildren().setAll(loading);

        SettingsPage[] built = new SettingsPage[1];
        boolean[] scheduled = new boolean[1];
        host.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null || built[0] != null || scheduled[0]) {
                return;
            }
            scheduled[0] = true;
            Platform.runLater(() -> {
                if (built[0] != null) {
                    return;
                }
                SettingsPage page = factory.get();
                built[0] = page;
                host.setAlignment(Pos.TOP_LEFT);
                host.getChildren().setAll(page.content());
            });
        });

        return new SettingsPage(
                title,
                host,
                () -> {
                    if (built[0] != null) {
                        built[0].commit().run();
                    }
                },
                () -> built[0] == null ? "" : built[0].problem().get());
    }

    private static void save(AppSettings settings, Router router, AppStatus status, List<SettingsPage> pages,
                             SettingsShell shell, GeneralPage general, EditorSettingsPage editor,
                             RequestsPage requests, HistoryPage history, DiagramPage diagram) {
        for (SettingsPage page : pages) {
            if (!page.problem().get().isEmpty()) {
                shell.select(page);
                return;
            }
        }
        Values next = new Values(
                general.themeId(),
                requests.connectTimeoutMillis(),
                requests.socketTimeoutMillis(),
                general.maxRecentProjects(),
                history.historyLimit(),
                general.defaultLocation(),
                requests.sslVerification(),
                requests.cookiesEnabled(),
                general.iconPackId(),
                diagram.gridUnit(),
                diagram.gridSize(),
                diagram.gridDpi(),
                diagram.gridMajorEvery());
        boolean themeChanged = !next.themeId().equals(settings.theme().id());
        settings.save(next);
        settings.setCheckUpdatesOnStartup(general.checkUpdatesOnStartup());
        settings.setLogLevel(general.logLevel());
        if (editor != null) {
            editor.commit();
        }
        closeCurrent();
        if (themeChanged && router != null) {
            router.refreshTheme();
        }
        if (status != null) {
            status.show("Settings saved");
        }
    }

    private static void closeCurrent() {
        SettingsModal dialog = SettingsModal.current();
        if (dialog != null) {
            dialog.close();
        }
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add("settings-page-hint");
        return label;
    }

    private static Label errorLabel() {
        Label error = new Label();
        error.setWrapText(true);
        error.getStyleClass().add("settings-error");
        return error;
    }

    private static void updateError(Label error, Supplier<String> check) {
        String problem = check.get();
        error.setText(problem);
        error.setVisible(!problem.isEmpty());
        error.setManaged(!problem.isEmpty());
    }

    private static GridPane formGrid() {
        GridPane form = new GridPane();
        form.setHgap(12);
        form.setVgap(10);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(Region.USE_PREF_SIZE);
        form.getColumnConstraints().add(labels);
        return form;
    }

    private static void addRow(GridPane form, int row, String title, Node field, boolean fixedWidth) {
        Label label = new Label(title);
        label.getStyleClass().add("settings-field-label");
        if (fixedWidth && field instanceof Region region) {
            region.setPrefWidth(FIELD_WIDTH);
            region.setMaxWidth(FIELD_WIDTH);
        }
        form.add(label, 0, row);
        form.add(field, 1, row);
    }

    private static final class GeneralPage {
        private static final IconPackOption AUTO_PACK = new IconPackOption("", "Theme default");
        private record IconPackOption(String id, String label) {
        }
        private final ComboBox<ThemeDefinition> theme = new ComboBox<>();
        private final ComboBox<IconPackOption> iconPack = new ComboBox<>();
        private final TextField location = new TextField();
        private final TextField recentLimit = new TextField();
        private final CheckBox checkUpdates = new CheckBox("Automatically check GitHub Releases on startup");
        private final ComboBox<String> logLevelCombo = new ComboBox<>();
        private final Label error = errorLabel();
        private final VBox root;

        private GeneralPage(Window owner, Values initial, boolean checkUpdatesInitial, String logLevelInitial) {
            theme.setConverter(new StringConverter<>() {
                @Override
                public String toString(ThemeDefinition definition) {
                    return definition == null ? "" : definition.name();
                }

                @Override
                public ThemeDefinition fromString(String text) {
                    return null;
                }
            });
            refreshThemes(initial.themeId());
            iconPack.setConverter(new StringConverter<>() {
                @Override
                public String toString(IconPackOption option) {
                    return option == null ? "" : option.label();
                }

                @Override
                public IconPackOption fromString(String text) {
                    return null;
                }
            });
            refreshIconPacks(initial.iconPackId());
            location.setText(initial.defaultProjectLocation());
            location.setPromptText("Last used folder or home directory");
            HBox.setHgrow(location, Priority.ALWAYS);
            Button browse = new Button("Browse...");
            browse.getStyleClass().add("settings-browse-button");
            browse.setOnAction(event -> chooseDirectory(owner));
            HBox locationRow = new HBox(8, location, browse);
            locationRow.setAlignment(Pos.CENTER_LEFT);
            GridPane.setHgrow(locationRow, Priority.ALWAYS);
            recentLimit.setText(String.valueOf(initial.maxRecentProjects()));
            recentLimit.setPromptText(String.valueOf(AppSettingsValidator.DEFAULT_MAX_RECENT_PROJECTS));
            GridPane form = formGrid();
            addRow(form, 0, "Theme", theme, true);
            addRow(form, 1, "Icon pack", iconPack, true);
            addRow(form, 2, "Default project location", locationRow, false);
            addRow(form, 3, "Maximum recent projects", recentLimit, true);
            checkUpdates.setSelected(checkUpdatesInitial);
            addRow(form, 4, "Updates", checkUpdates, false);
            logLevelCombo.getItems().setAll(LoggingBootstrap.supportedLevels());
            logLevelCombo.getSelectionModel().select(LoggingBootstrap.normalizeLevel(logLevelInitial));
            addRow(form, 5, "Log level", logLevelCombo, true);
            root = new VBox(14,
                    hint("Choose the interface theme, default folder for opening or creating projects, and how many "
                            + "recent projects are remembered."),
                    form,
                    error);
            InvalidationListener refresh = observable -> updateError(error, this::problem);
            location.textProperty().addListener(refresh);
            recentLimit.textProperty().addListener(refresh);
            updateError(error, this::problem);
        }

        private void refreshThemes() {
            ThemeDefinition currentSelection = theme.getValue();
            String preferredId = currentSelection == null ? ThemeManager.get().active().id() : currentSelection.id();
            refreshThemes(preferredId);
        }

        private void refreshThemes(String preferredId) {
            ThemeCatalog catalog = ThemeManager.get().catalog();
            ThemeBase fallbackBase = ThemeManager.get().active().base();
            theme.getItems().setAll(catalog.all());
            theme.getSelectionModel().select(catalog.resolve(preferredId, fallbackBase));
        }

        private void refreshIconPacks() {
            IconPackOption selected = iconPack.getValue();
            String preferredId = selected == null ? ThemeManager.get().iconPackOverride() : selected.id();
            refreshIconPacks(preferredId);
        }

        private void refreshIconPacks(String preferredId) {
            IconPackCatalog packs = ThemeManager.get().iconPacks();
            List<IconPackOption> options = new ArrayList<>();
            options.add(AUTO_PACK);
            for (IconPackDefinition definition : packs.all()) {
                options.add(new IconPackOption(definition.id(), definition.name()));
            }
            iconPack.getItems().setAll(options);
            IconPackOption match = options.stream()
                    .filter(option -> option.id().equals(preferredId == null ? "" : preferredId))
                    .findFirst()
                    .orElse(AUTO_PACK);
            iconPack.getSelectionModel().select(match);
        }

        private void chooseDirectory(Window owner) {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Default project location");
            initialDirectory().ifPresent(chooser::setInitialDirectory);
            File picked = chooser.showDialog(owner);
            if (picked != null) {
                location.setText(picked.toPath().toAbsolutePath().normalize().toString());
            }
        }

        private java.util.Optional<File> initialDirectory() {
            String current = location.getText() == null ? "" : location.getText().trim();
            if (!current.isEmpty()) {
                try {
                    Path path = Path.of(current);
                    if (Files.isDirectory(path)) {
                        return java.util.Optional.of(path.toFile());
                    }
                } catch (InvalidPathException ignored) {
                }
            }
            Path home = Path.of(System.getProperty("user.home"));
            return Files.isDirectory(home) ? java.util.Optional.of(home.toFile()) : java.util.Optional.empty();
        }

        private SettingsPage page() {
            return new SettingsPage("General", root, () -> {
            }, this::problem);
        }

        private String problem() {
            String locationProblem = AppSettingsValidator.validateLocation(location.getText());
            if (!locationProblem.isEmpty()) {
                return locationProblem;
            }
            return AppSettingsValidator.validateRange("Maximum recent projects", recentLimit.getText(), 1,
                    AppSettingsValidator.MAX_RECENT_PROJECTS);
        }

        private String themeId() {
            ThemeDefinition selected = theme.getValue();
            return selected == null ? ThemeCatalog.LIGHT_ID : selected.id();
        }

        private String iconPackId() {
            IconPackOption selected = iconPack.getValue();
            return selected == null ? "" : selected.id();
        }

        private boolean checkUpdatesOnStartup() {
            return checkUpdates.isSelected();
        }

        private String logLevel() {
            String selected = logLevelCombo.getValue();
            return LoggingBootstrap.normalizeLevel(selected);
        }

        private String defaultLocation() {
            return location.getText() == null ? "" : location.getText().trim();
        }

        private int maxRecentProjects() {
            return Integer.parseInt(recentLimit.getText().trim());
        }
    }

    private static final class RequestsPage {
        private final TextField connect = new TextField();
        private final TextField socket = new TextField();
        private final CheckBox sslVerification = new CheckBox("Verify TLS certificates");
        private final CheckBox cookiesEnabled = new CheckBox("Enable cookies");
        private final Label error = errorLabel();
        private final VBox root;

        private RequestsPage(Values initial) {
            connect.setText(String.valueOf(initial.connectTimeoutMillis()));
            socket.setText(String.valueOf(initial.socketTimeoutMillis()));
            connect.setPromptText(String.valueOf(AppSettingsValidator.DEFAULT_CONNECT_TIMEOUT_MILLIS));
            socket.setPromptText(String.valueOf(AppSettingsValidator.DEFAULT_SOCKET_TIMEOUT_MILLIS));
            sslVerification.setSelected(initial.sslVerification());
            cookiesEnabled.setSelected(initial.cookiesEnabled());
            GridPane form = formGrid();
            addRow(form, 0, "Default connect timeout (ms)", connect, true);
            addRow(form, 1, "Default socket timeout (ms)", socket, true);
            GridPane.setColumnSpan(sslVerification, 2);
            form.add(sslVerification, 0, 2);
            GridPane.setColumnSpan(cookiesEnabled, 2);
            form.add(cookiesEnabled, 0, 3);
            root = new VBox(14,
                    hint("Applied when a project, folder, or request does not specify its own timeout, along with "
                            + "global TLS verification and session cookies."),
                    form,
                    error);
            InvalidationListener refresh = observable -> updateError(error, this::problem);
            connect.textProperty().addListener(refresh);
            socket.textProperty().addListener(refresh);
            updateError(error, this::problem);
        }

        private SettingsPage page() {
            return new SettingsPage("Requests", root, () -> {
            }, this::problem);
        }

        private String problem() {
            String connectProblem = AppSettingsValidator.validateTimeout("Default connect timeout", connect.getText());
            return connectProblem.isEmpty()
                    ? AppSettingsValidator.validateTimeout("Default socket timeout", socket.getText())
                    : connectProblem;
        }

        private int connectTimeoutMillis() {
            return Integer.parseInt(connect.getText().trim());
        }

        private int socketTimeoutMillis() {
            return Integer.parseInt(socket.getText().trim());
        }

        private boolean sslVerification() {
            return sslVerification.isSelected();
        }

        private boolean cookiesEnabled() {
            return cookiesEnabled.isSelected();
        }
    }

    private static final class HistoryPage {
        private final TextField historyLimit = new TextField();
        private final Label error = errorLabel();
        private final VBox root;

        private HistoryPage(Values initial) {
            historyLimit.setText(String.valueOf(initial.historyLimit()));
            historyLimit.setPromptText(String.valueOf(AppSettingsValidator.DEFAULT_HISTORY_LIMIT));
            GridPane form = formGrid();
            addRow(form, 0, "History size", historyLimit, true);
            root = new VBox(14,
                    hint("Maximum number of sent request entries saved per project. Older entries are dropped when new "
                            + "requests are recorded."),
                    form,
                    error);
            InvalidationListener refresh = observable -> updateError(error, this::problem);
            historyLimit.textProperty().addListener(refresh);
            updateError(error, this::problem);
        }

        private SettingsPage page() {
            return new SettingsPage("History", root, () -> {
            }, this::problem);
        }

        private String problem() {
            return AppSettingsValidator.validateRange("History size", historyLimit.getText(), 1,
                    AppSettingsValidator.MAX_HISTORY_LIMIT);
        }

        private int historyLimit() {
            return Integer.parseInt(historyLimit.getText().trim());
        }
    }

    private static final class DiagramPage {
        private final ComboBox<GridUnit> unit = new ComboBox<>();
        private final TextField spacing = new TextField();
        private final Label unitSuffix = new Label();
        private final TextField dpi = new TextField();
        private final Label dpiHint = new Label();
        private final TextField majorEvery = new TextField();
        private final Label preview = new Label();
        private final Label error = errorLabel();
        private final VBox root;

        private DiagramPage(Values initial) {
            unit.getItems().setAll(GridUnit.values());
            unit.setMaxWidth(FIELD_WIDTH);
            unit.setPrefWidth(FIELD_WIDTH);
            GridUnit initialUnit = initial.diagramGridUnit() == null
                    ? AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT
                    : initial.diagramGridUnit();
            unit.getSelectionModel().select(initialUnit);

            spacing.setText(GridUnit.formatNumber(initial.diagramGridSize()));
            spacing.setPrefWidth(120);
            spacing.setMaxWidth(120);
            unitSuffix.getStyleClass().add("muted");
            HBox spacingRow = new HBox(8, spacing, unitSuffix);
            spacingRow.setAlignment(Pos.CENTER_LEFT);

            dpi.setText(String.valueOf(initial.diagramGridDpi()));
            dpi.setPromptText(String.valueOf(GridUnit.DEFAULT_DPI));
            dpi.setPrefWidth(120);
            dpi.setMaxWidth(120);
            dpiHint.getStyleClass().add("muted");
            dpiHint.setWrapText(true);
            HBox dpiRow = new HBox(8, dpi, dpiHint);
            dpiRow.setAlignment(Pos.CENTER_LEFT);

            majorEvery.setText(String.valueOf(initial.diagramGridMajorEvery()));
            majorEvery.setPromptText(String.valueOf(GridUnit.DEFAULT_MAJOR_EVERY));
            majorEvery.setPrefWidth(120);
            majorEvery.setMaxWidth(120);
            Label cellsHint = new Label("cells (1 = uniform grid)");
            cellsHint.getStyleClass().add("muted");
            HBox majorRow = new HBox(8, majorEvery, cellsHint);
            majorRow.setAlignment(Pos.CENTER_LEFT);

            Button resetButton = new Button("Reset defaults");
            resetButton.setOnAction(event -> {
                unit.getSelectionModel().select(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT);
                spacing.setText(GridUnit.formatNumber(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_SIZE));
                dpi.setText(String.valueOf(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_DPI));
                majorEvery.setText(String.valueOf(AppSettingsValidator.DEFAULT_DIAGRAM_GRID_MAJOR_EVERY));
            });

            GridPane form = formGrid();
            addRow(form, 0, "Measurement unit", unit, true);
            addRow(form, 1, "Grid spacing", spacingRow, false);
            addRow(form, 2, "Reference DPI", dpiRow, false);
            addRow(form, 3, "Major grid interval", majorRow, false);

            preview.getStyleClass().add("muted");
            preview.setWrapText(true);

            HBox footer = new HBox(10, preview, resetButton);
            footer.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(preview, Priority.ALWAYS);

            root = new VBox(14,
                    hint("Configure the measurement unit and cell spacing for the Scenario Diagram grid. "
                            + "Grid lines and dots scale strictly with zoom without automatic spacing jumps."),
                    form,
                    footer,
                    error);

            unit.valueProperty().addListener((obs, previous, next) -> {
                if (next == null) {
                    return;
                }
                if (previous != null && matchesNumber(spacing.getText(), previous.defaultSpacing())) {
                    spacing.setText(GridUnit.formatNumber(next.defaultSpacing()));
                }
                if (previous != null && matchesInt(majorEvery.getText(), previous.defaultMajorEvery())) {
                    majorEvery.setText(String.valueOf(next.defaultMajorEvery()));
                }
                syncUi();
            });
            InvalidationListener refresh = observable -> syncUi();
            spacing.textProperty().addListener(refresh);
            dpi.textProperty().addListener(refresh);
            majorEvery.textProperty().addListener(refresh);
            syncUi();
        }

        private void syncUi() {
            GridUnit selected = gridUnit();
            unitSuffix.setText(selected.key());
            dpi.setDisable(!selected.physical());
            dpiHint.setText(selected.physical()
                    ? "96 = CSS standard · 72 = print · 144 / 192 = HiDPI"
                    : "Used for physical units (cm, mm, in, pt)");
            String issue = problem();
            updateError(error, () -> issue);
            if (issue.isEmpty()) {
                preview.setText("Grid: " + selected.describe(gridSize(), gridDpi(), gridMajorEvery()));
            } else {
                preview.setText("Grid: enter a valid measurement");
            }
        }

        private SettingsPage page() {
            return new SettingsPage("Diagram", root, () -> {
            }, this::problem);
        }

        private String problem() {
            String gridIssue = AppSettingsValidator.validateGridSpacing(gridUnit(), spacing.getText(), dpi.getText());
            if (!gridIssue.isEmpty()) {
                return gridIssue;
            }
            return AppSettingsValidator.validateRange("Major grid interval", majorEvery.getText(),
                    GridUnit.MIN_MAJOR_EVERY, GridUnit.MAX_MAJOR_EVERY);
        }

        private GridUnit gridUnit() {
            GridUnit selected = unit.getValue();
            return selected == null ? AppSettingsValidator.DEFAULT_DIAGRAM_GRID_UNIT : selected;
        }

        private double gridSize() {
            return Double.parseDouble(spacing.getText().trim());
        }

        private int gridDpi() {
            return Integer.parseInt(dpi.getText().trim());
        }

        private int gridMajorEvery() {
            return Integer.parseInt(majorEvery.getText().trim());
        }

        private static boolean matchesNumber(String text, double target) {
            if (text == null || text.isBlank()) {
                return false;
            }
            try {
                return Math.abs(Double.parseDouble(text.trim()) - target) < 1e-6;
            } catch (NumberFormatException error) {
                return false;
            }
        }

        private static boolean matchesInt(String text, int target) {
            if (text == null || text.isBlank()) {
                return false;
            }
            try {
                return Integer.parseInt(text.trim()) == target;
            } catch (NumberFormatException error) {
                return false;
            }
        }
    }

    private static final class PluginsPage {
        private static final String DANGER_BUTTON = "alert-danger-button";
        private static final String CLOSE_BUTTON = "dialog-close-button";

        private final Window owner;
        private final Router router;
        private final AppStatus status;
        private final ToggleButton installedTab = new ToggleButton("Installed");
        private final ToggleButton uploadTab = new ToggleButton("Upload");
        private final TextField searchField = new TextField();
        private final Button clearSearch = new Button();
        private final RadioButton directDownload = new RadioButton("Direct download");
        private final RadioButton chooseFile = new RadioButton("Choose file (upload)");
        private final TextField urlField = new TextField();
        private final Button downloadButton = new Button("Download & Install");
        private final TextField fileField = new TextField();
        private final Button browseButton = new Button("Browse...");
        private final Button uploadButton = new Button("Upload & Install");
        private final HBox downloadRow;
        private final HBox uploadRow;
        private final ProgressIndicator spinner = new ProgressIndicator();
        private final Label installStatus = new Label();
        private final Label installError = errorLabel();
        private final Button openFolder = new Button("Open Folder");
        private final Button reload = new Button("Reload");
        private final VBox list = new VBox(10);
        private final Label folderError = errorLabel();
        private final StackPane tabContent = new StackPane();
        private final VBox installedView;
        private final VBox uploadView;
        private final VBox root;
        private PluginScanResult currentScan;
        private boolean busy;

        private PluginsPage(Window owner, Router router, AppStatus status) {
            this.owner = owner;
            this.router = router;
            this.status = status;
            PluginScanResult initial = ThemeManager.get().plugins();
            this.currentScan = initial;

            ToggleGroup subPages = new ToggleGroup();
            installedTab.setToggleGroup(subPages);
            uploadTab.setToggleGroup(subPages);
            installedTab.getStyleClass().add("plugin-tab");
            uploadTab.getStyleClass().add("plugin-tab");
            installedTab.setSelected(true);
            installedTab.setOnAction(event -> installedTab.setSelected(true));
            uploadTab.setOnAction(event -> uploadTab.setSelected(true));
            HBox tabs = new HBox(4, installedTab, uploadTab);
            tabs.getStyleClass().add("plugin-tabs");
            tabs.setAlignment(Pos.CENTER_LEFT);

            Label pathLabel = new Label(initial.directory() == null ? "" : initial.directory().toString());
            pathLabel.getStyleClass().add("plugin-path");
            pathLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(pathLabel, Priority.ALWAYS);

            openFolder.getStyleClass().add("settings-browse-button");
            openFolder.setOnAction(event -> openPluginsDirectory());

            reload.getStyleClass().add("settings-browse-button");
            reload.setOnAction(event -> reloadPlugins(true));

            HBox toolbar = new HBox(8, pathLabel, openFolder, reload);
            toolbar.getStyleClass().add("plugin-toolbar");
            toolbar.setAlignment(Pos.CENTER_LEFT);

            Region searchIcon = new Region();
            searchIcon.getStyleClass().addAll("icon", "icon-muted", "icon-search");
            searchField.setPromptText("Search installed plugins by name or ID...");
            searchField.getStyleClass().add("plugin-search-field");
            HBox.setHgrow(searchField, Priority.ALWAYS);

            clearSearch.getStyleClass().addAll("icon-button", "icon-button-sm", "plugin-search-clear");
            Region clearIcon = new Region();
            clearIcon.getStyleClass().addAll("icon", "icon-sm", "icon-close");
            clearSearch.setGraphic(clearIcon);
            clearSearch.setFocusTraversable(false);
            clearSearch.setVisible(false);
            clearSearch.setManaged(false);
            clearSearch.setOnAction(event -> {
                searchField.clear();
                searchField.requestFocus();
            });
            searchField.textProperty().addListener((obs, old, text) -> {
                boolean hasText = text != null && !text.isEmpty();
                clearSearch.setVisible(hasText);
                clearSearch.setManaged(hasText);
                render(currentScan);
            });

            HBox searchBar = new HBox(8, searchIcon, searchField, clearSearch);
            searchBar.getStyleClass().add("plugin-search-bar");
            searchBar.setAlignment(Pos.CENTER_LEFT);

            ScrollPane scroll = new ScrollPane(list);
            scroll.getStyleClass().add("settings-scroll");
            scroll.setFitToWidth(true);
            VBox.setVgrow(scroll, Priority.ALWAYS);

            updateError(folderError, () -> "");
            installedView = new VBox(10,
                    hint("Browse, search, disable, enable, or uninstall plugins from the plugins directory."),
                    toolbar,
                    searchBar,
                    folderError,
                    scroll);
            VBox.setVgrow(installedView, Priority.ALWAYS);

            ToggleGroup installMode = new ToggleGroup();
            directDownload.setToggleGroup(installMode);
            chooseFile.setToggleGroup(installMode);
            directDownload.setSelected(true);
            Label modeLabel = new Label("Install plugin:");
            modeLabel.getStyleClass().add("settings-field-label");
            HBox modeRow = new HBox(14, modeLabel, directDownload, chooseFile);
            modeRow.setAlignment(Pos.CENTER_LEFT);

            urlField.setPromptText("https://example.com/acme.midnight-1.0.0.zip");
            urlField.setOnAction(event -> installFromUrl());
            HBox.setHgrow(urlField, Priority.ALWAYS);
            downloadButton.getStyleClass().add("settings-browse-button");
            downloadButton.setOnAction(event -> installFromUrl());
            downloadRow = new HBox(8, urlField, downloadButton);
            downloadRow.setAlignment(Pos.CENTER_LEFT);

            fileField.setPromptText("Select a plugin .zip archive");
            fileField.setOnAction(event -> installFromFile());
            HBox.setHgrow(fileField, Priority.ALWAYS);
            browseButton.getStyleClass().add("settings-browse-button");
            browseButton.setOnAction(event -> choosePluginArchive());
            uploadButton.getStyleClass().add("settings-browse-button");
            uploadButton.setOnAction(event -> installFromFile());
            uploadRow = new HBox(8, fileField, browseButton, uploadButton);
            uploadRow.setAlignment(Pos.CENTER_LEFT);

            spinner.setPrefSize(16, 16);
            spinner.setMaxSize(16, 16);
            spinner.setVisible(false);
            spinner.setManaged(false);
            installStatus.getStyleClass().add("plugin-install-status");
            installStatus.setVisible(false);
            installStatus.setManaged(false);
            HBox progressRow = new HBox(8, spinner, installStatus);
            progressRow.setAlignment(Pos.CENTER_LEFT);
            progressRow.visibleProperty().bind(spinner.visibleProperty().or(installStatus.visibleProperty()));
            progressRow.managedProperty().bind(progressRow.visibleProperty());

            VBox installBox = new VBox(10, modeRow, downloadRow, uploadRow, progressRow, installError);
            installBox.getStyleClass().add("plugin-install-box");
            updateError(installError, () -> "");
            installMode.selectedToggleProperty().addListener((obs, old, selected) -> syncInstallMode());
            syncInstallMode();

            uploadView = new VBox(12,
                    hint("Install a plugin from a .zip URL or upload a local .zip archive."),
                    installBox);

            subPages.selectedToggleProperty().addListener((obs, old, selected) -> {
                if (selected == uploadTab) {
                    tabContent.getChildren().setAll(uploadView);
                } else {
                    tabContent.getChildren().setAll(installedView);
                }
            });
            tabContent.setAlignment(Pos.TOP_LEFT);
            tabContent.getChildren().setAll(installedView);
            VBox.setVgrow(tabContent, Priority.ALWAYS);

            root = new VBox(12, tabs, tabContent);
            render(initial);
        }

        private SettingsPage page() {
            return new SettingsPage("Plugins", root);
        }

        private void syncInstallMode() {
            boolean downloadMode = directDownload.isSelected();
            downloadRow.setVisible(downloadMode);
            downloadRow.setManaged(downloadMode);
            uploadRow.setVisible(!downloadMode);
            uploadRow.setManaged(!downloadMode);
            updateError(installError, () -> "");
        }

        private void choosePluginArchive() {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Choose Plugin Archive");
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("Plugin archives (*.zip)", "*.zip"),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
            initialArchiveDirectory().ifPresent(chooser::setInitialDirectory);
            File picked = chooser.showOpenDialog(owner);
            if (picked != null) {
                fileField.setText(picked.toPath().toAbsolutePath().normalize().toString());
                updateError(installError, () -> "");
            }
        }

        private java.util.Optional<File> initialArchiveDirectory() {
            String raw = fileField.getText() == null ? "" : fileField.getText().trim();
            if (!raw.isEmpty()) {
                try {
                    Path parent = Path.of(raw).toAbsolutePath().normalize().getParent();
                    if (parent != null && Files.isDirectory(parent)) {
                        return java.util.Optional.of(parent.toFile());
                    }
                } catch (InvalidPathException ignored) {
                }
            }
            Path home = Path.of(System.getProperty("user.home"));
            return Files.isDirectory(home) ? java.util.Optional.of(home.toFile()) : java.util.Optional.empty();
        }

        private void installFromUrl() {
            String url = urlField.getText() == null ? "" : urlField.getText().trim();
            try {
                PluginInstaller.validateDownloadUrl(url);
            } catch (PluginException error) {
                setInstallStatus("");
                updateError(installError, error::getMessage);
                return;
            }
            runInstall("Downloading and installing plugin...",
                    () -> PluginInstaller.downloadAndInstall(url, ThemeManager.get().pluginsDirectory()),
                    () -> urlField.clear());
        }

        private void installFromFile() {
            String rawPath = fileField.getText() == null ? "" : fileField.getText().trim();
            if (rawPath.isEmpty()) {
                setInstallStatus("");
                updateError(installError, () -> "Choose a plugin .zip archive");
                return;
            }
            Path archive;
            try {
                archive = Path.of(rawPath);
            } catch (InvalidPathException error) {
                setInstallStatus("");
                updateError(installError, () -> "Plugin file path is invalid");
                return;
            }
            if (!Files.isRegularFile(archive)) {
                setInstallStatus("");
                updateError(installError, () -> "Selected plugin .zip file does not exist");
                return;
            }
            runInstall("Installing plugin archive...",
                    () -> PluginInstaller.installZip(archive, ThemeManager.get().pluginsDirectory()),
                    () -> fileField.clear());
        }

        private void runInstall(String workingMessage, Supplier<InstallResult> job, Runnable onSuccess) {
            setBusy(true, workingMessage);
            updateError(installError, () -> "");
            Thread worker = new Thread(() -> {
                try {
                    InstallResult result = job.get();
                    Platform.runLater(() -> {
                        setBusy(false, "Installed " + result.manifest().name() + " v" + result.manifest().version());
                        onSuccess.run();
                        reloadPlugins(false);
                        if (status != null) {
                            status.show("Installed plugin " + result.manifest().name());
                        }
                    });
                } catch (RuntimeException error) {
                    String message = error.getMessage() == null || error.getMessage().isBlank()
                            ? "Could not install plugin"
                            : error.getMessage();
                    Platform.runLater(() -> {
                        setBusy(false, "");
                        updateError(installError, () -> message);
                    });
                }
            }, "apiro-plugin-install");
            worker.setDaemon(true);
            worker.start();
        }

        private void setBusy(boolean busy, String statusText) {
            this.busy = busy;
            directDownload.setDisable(busy);
            chooseFile.setDisable(busy);
            urlField.setDisable(busy);
            downloadButton.setDisable(busy);
            fileField.setDisable(busy);
            browseButton.setDisable(busy);
            uploadButton.setDisable(busy);
            openFolder.setDisable(busy);
            reload.setDisable(busy);
            searchField.setDisable(busy);
            clearSearch.setDisable(busy);
            list.setDisable(busy);
            spinner.setVisible(busy);
            spinner.setManaged(busy);
            setInstallStatus(statusText);
        }

        private void setInstallStatus(String text) {
            boolean show = text != null && !text.isEmpty();
            installStatus.setText(show ? text : "");
            installStatus.setVisible(show);
            installStatus.setManaged(show);
        }

        private void reloadPlugins(boolean notify) {
            String previousThemeId = ThemeManager.get().active().id();
            String previousIconPackId = ThemeManager.get().activeIconPack().id();
            PluginScanResult result = ThemeManager.get().reloadPlugins();
            render(result);
            if (router != null && (!previousThemeId.equals(ThemeManager.get().active().id())
                    || !previousIconPackId.equals(ThemeManager.get().activeIconPack().id()))) {
                router.refreshTheme();
            }
            if (notify && status != null) {
                status.show("Reloaded " + result.plugins().size() + " plugin(s)");
            }
        }

        private void openPluginsDirectory() {
            Path directory = ThemeManager.get().pluginsDirectory();
            updateError(folderError, () -> "");
            Thread opener = new Thread(() -> {
                try {
                    Files.createDirectories(directory);
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(directory.toFile());
                        return;
                    }
                    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                    String command = os.contains("mac") ? "open" : (os.contains("win") ? "explorer" : "xdg-open");
                    new ProcessBuilder(command, directory.toString()).start();
                } catch (IOException | RuntimeException error) {
                    Platform.runLater(() -> updateError(folderError,
                            () -> "Could not open plugins folder: " + error.getMessage()));
                }
            }, "apiro-open-plugins-dir");
            opener.setDaemon(true);
            opener.start();
        }

        private void togglePlugin(PluginRecord plugin) {
            if (busy) {
                return;
            }
            boolean enable = plugin.disabled();
            updateError(folderError, () -> "");
            try {
                PluginInstaller.setEnabled(plugin.folder(), ThemeManager.get().pluginsDirectory(), enable);
                reloadPlugins(false);
                if (status != null) {
                    status.show((enable ? "Enabled plugin " : "Disabled plugin ") + plugin.displayName());
                }
            } catch (PluginException error) {
                updateError(folderError, error::getMessage);
            }
        }

        private void confirmUninstall(PluginRecord plugin) {
            if (busy) {
                return;
            }
            String pluginId = plugin.manifest() == null ? "" : " (" + plugin.manifest().id() + ")";
            String folderPath = plugin.folder() == null ? "" : "\n\n" + plugin.folder();
            String message = "Permanently uninstall \"" + plugin.displayName() + "\"" + pluginId + "?\n\n"
                    + "This deletes the plugin folder from disk and cannot be undone." + folderPath;
            AlertDialog.builder()
                    .level(AlertDialog.Level.WARNING)
                    .title("Uninstall plugin")
                    .message(message)
                    .addOwner(dialogOwner())
                    .stylesheets(AppSettingsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm())
                    .addButton("Uninstall", DANGER_BUTTON, () -> uninstallPlugin(plugin))
                    .addButton("Cancel", CLOSE_BUTTON, null)
                    .build()
                    .showAsync();
        }

        private void uninstallPlugin(PluginRecord plugin) {
            updateError(folderError, () -> "");
            try {
                PluginInstaller.uninstall(plugin.folder(), ThemeManager.get().pluginsDirectory());
                reloadPlugins(false);
                if (status != null) {
                    status.show("Uninstalled plugin " + plugin.displayName());
                }
            } catch (PluginException error) {
                updateError(folderError, error::getMessage);
            }
        }

        private Stage dialogOwner() {
            if (root.getScene() != null && root.getScene().getWindow() instanceof Stage stage) {
                return stage;
            }
            return owner instanceof Stage stage ? stage : null;
        }

        private void render(PluginScanResult scan) {
            currentScan = scan;
            list.getChildren().clear();
            if (scan == null || scan.plugins().isEmpty()) {
                Label empty = new Label("No plugins found yet. Switch to the Upload tab or drop a folder with "
                        + "plugin.json.");
                empty.setWrapText(true);
                empty.getStyleClass().add("plugin-empty");
                list.getChildren().add(empty);
                return;
            }
            String rawQuery = searchField.getText() == null ? "" : searchField.getText().trim();
            String query = rawQuery.toLowerCase(Locale.ROOT);
            List<PluginRecord> matches = new ArrayList<>();
            for (PluginRecord plugin : scan.plugins()) {
                if (matchesSearch(plugin, query)) {
                    matches.add(plugin);
                }
            }
            if (matches.isEmpty()) {
                Label empty = new Label("No installed plugins match \"" + rawQuery + "\".");
                empty.setWrapText(true);
                empty.getStyleClass().add("plugin-empty");
                list.getChildren().add(empty);
                return;
            }
            for (PluginRecord plugin : matches) {
                list.getChildren().add(card(plugin));
            }
        }

        private static boolean matchesSearch(PluginRecord plugin, String query) {
            if (query.isEmpty()) {
                return true;
            }
            if (plugin.displayName().toLowerCase(Locale.ROOT).contains(query)) {
                return true;
            }
            return plugin.manifest() != null
                    && plugin.manifest().id().toLowerCase(Locale.ROOT).contains(query);
        }

        private VBox card(PluginRecord plugin) {
            Label title = new Label(plugin.displayName());
            title.getStyleClass().add("plugin-card-title");

            Label statusBadge = new Label(switch (plugin.status()) {
                case LOADED -> "Loaded";
                case WARNING -> "Warning";
                case ERROR -> "Failed";
                case DISABLED -> "Disabled";
            });
            statusBadge.getStyleClass().addAll("plugin-status", switch (plugin.status()) {
                case LOADED -> "plugin-status-loaded";
                case WARNING -> "plugin-status-warning";
                case ERROR -> "plugin-status-error";
                case DISABLED -> "plugin-status-disabled";
            });

            Button toggleButton = new Button(plugin.disabled() ? "Enable" : "Disable");
            toggleButton.getStyleClass().addAll("settings-browse-button", "plugin-action-button");
            toggleButton.setOnAction(event -> togglePlugin(plugin));

            Button uninstallButton = new Button("Uninstall");
            uninstallButton.getStyleClass().addAll("plugin-action-button", "plugin-danger-button");
            uninstallButton.setOnAction(event -> confirmUninstall(plugin));

            HBox actions = new HBox(6, toggleButton, uninstallButton);
            actions.setAlignment(Pos.CENTER_RIGHT);

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox top = new HBox(8, title, statusBadge, spacer, actions);
            top.setAlignment(Pos.CENTER_LEFT);

            String metaText;
            if (plugin.manifest() == null) {
                metaText = plugin.folder() == null ? "" : plugin.folder().getFileName().toString();
            } else if (plugin.disabled()) {
                metaText = plugin.manifest().id() + " · v" + plugin.manifest().version() + " · Disabled";
            } else {
                metaText = plugin.manifest().id() + " · v" + plugin.manifest().version()
                        + " · " + plugin.themes().size() + (plugin.themes().size() == 1 ? " theme" : " themes")
                        + (plugin.iconPacks().isEmpty() ? "" : " · " + plugin.iconPacks().size()
                        + (plugin.iconPacks().size() == 1 ? " icon pack" : " icon packs"))
                        + (plugin.fonts().isEmpty() ? "" : " · " + plugin.fonts().size()
                        + (plugin.fonts().size() == 1 ? " font" : " fonts"));
            }
            Label meta = new Label(metaText);
            meta.getStyleClass().add("plugin-card-meta");

            VBox card = new VBox(6, top, meta);
            card.getStyleClass().add("plugin-card");
            if (plugin.disabled()) {
                card.getStyleClass().add("plugin-card-disabled");
            }
            if (!plugin.error().isEmpty()) {
                Label err = new Label(plugin.error());
                err.setWrapText(true);
                err.getStyleClass().add("settings-error");
                card.getChildren().add(err);
            }
            for (String warning : plugin.warnings()) {
                Label warn = new Label(warning);
                warn.setWrapText(true);
                warn.getStyleClass().add("plugin-warning");
                card.getChildren().add(warn);
            }
            return card;
        }
    }
}
