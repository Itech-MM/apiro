package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_framework.java_fx.router.Router;
import io.github.itech_mm.apiro.service.settings.AppSettings;
import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.ui.AppStatus;
import io.github.itech_mm.apiro.ui.settings.AppSettingsValidator.Values;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import javafx.beans.InvalidationListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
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
        Values initial = settings.snapshot();
        GeneralPage general = new GeneralPage(owner, initial);
        RequestsPage requests = new RequestsPage(initial);
        HistoryPage history = new HistoryPage(initial);
        List<SettingsPage> pages = List.of(general.page(), requests.page(), history.page());
        SettingsShell shell = new SettingsShell("Settings", "Application preferences", "PREFERENCES", pages);
        SettingsModal.create(owner instanceof Stage stage ? stage : null,
                List.of(AppSettingsDialog.class.getResource(APP_STYLESHEET).toExternalForm(),
                        AppSettingsDialog.class.getResource(DIALOG_STYLESHEET).toExternalForm(),
                        AppSettingsDialog.class.getResource(STYLESHEET).toExternalForm()),
                shell, "Save", () -> save(settings, router, status, pages, shell, general, requests, history),
                "Close").show();
    }

    private static void save(AppSettings settings, Router router, AppStatus status, List<SettingsPage> pages,
                             SettingsShell shell, GeneralPage general, RequestsPage requests, HistoryPage history) {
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
                requests.cookiesEnabled());
        boolean themeChanged = !next.themeId().equals(settings.theme().id());
        settings.save(next);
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

        private final ComboBox<ThemeDefinition> theme = new ComboBox<>();
        private final TextField location = new TextField();
        private final TextField recentLimit = new TextField();
        private final Label error = errorLabel();
        private final VBox root;

        private GeneralPage(Window owner, Values initial) {
            ThemeCatalog catalog = ThemeManager.get().catalog();
            theme.getItems().setAll(catalog.all());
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
            theme.getSelectionModel().select(catalog.resolve(initial.themeId(), ThemeBase.LIGHT));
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
            addRow(form, 1, "Default project location", locationRow, false);
            addRow(form, 2, "Maximum recent projects", recentLimit, true);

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
}
