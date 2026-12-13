package io.github.itech_mm.apiro;

import java.util.Objects;

import io.github.itech_framework.core.annotations.ComponentScan;
import io.github.itech_framework.core.annotations.api_client.EnableApiClient;
import io.github.itech_framework.core.annotations.jfx.EnableJavaFx;
import io.github.itech_framework.core.annotations.properties.Property;
import io.github.itech_framework.java_fx.ITechJavaFxApplication;
import io.github.itech_framework.java_fx.router.config.RouterConfig;
import io.github.itech_framework.java_fx.ui.layout.LayoutConfig;
import io.github.itech_mm.apiro.ui.ApiroPreloader;
import io.github.itech_mm.apiro.ui.ApiroPreloader.ReadyNotification;
import io.github.itech_mm.apiro.ui.ApiroPreloader.StatusNotification;
import io.github.itech_mm.apiro.ui.MonoFont;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.WorkspaceController;
import io.github.itech_mm.apiro.ui.editor.HttpHeadersLanguage;
import io.github.itech_mm.apiro.ui.editor.ScenarioLogLanguage;
import io.github.itech_mm.apiro.ui.page.environments.EnvironmentsController;
import io.github.itech_mm.apiro.ui.page.history.HistoryController;
import io.github.itech_mm.apiro.ui.page.mocks.MocksController;
import io.github.itech_mm.apiro.service.logging.LoggingBootstrap;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

@ComponentScan(basePackage = "io.github.itech_mm.apiro")
@EnableJavaFx
@EnableApiClient
public class ApiroMain extends ITechJavaFxApplication {

    private static final Logger LOG = LogManager.getLogger(ApiroMain.class);

    @Property(key = "app.name", defaultValue = "Apiro")
    private String appName;

    @Override
    protected void onInit() throws Exception {
        LoggingBootstrap.initialize();
        LOG.info("Initializing Apiro Desktop routes, themes, and languages...");
        notifyPreloader(new StatusNotification(0.45, "Registering routes and styles..."));
        RouterConfig.setDarkModeKey("isDarkMode");
        router.getConfig().addStyleSheets(Objects.requireNonNull(getClass().getResource("/static/css/app.css")).toExternalForm());

        router.getConfig().addLayoutConfig("main", new LayoutConfig("/views/layout/main.fxml"));

        router.registerRoute(Pages.WORKSPACE, "/views/workspace-view.fxml", WorkspaceController.class, null, "main");
        router.registerRoute(Pages.ENVIRONMENTS, "/views/page/environments-view.fxml", EnvironmentsController.class, null, "main");
        router.registerRoute(Pages.HISTORY, "/views/page/history-view.fxml", HistoryController.class, null, "main");
        router.registerRoute(Pages.MOCKS, "/views/page/mocks-view.fxml", MocksController.class, null, "main");

        notifyPreloader(new StatusNotification(0.54, "Loading themes and plugins..."));
        ThemeManager.get();

        notifyPreloader(new StatusNotification(0.62, "Loading syntax highlighters..."));
        HttpHeadersLanguage.ensureRegistered();
        ScenarioLogLanguage.ensureRegistered();
    }

    @Override
    public void start(Stage primaryStage) throws Exception {
        LoggingBootstrap.installCurrentThreadUncaughtHandler();
        notifyPreloader(new StatusNotification(0.68, "Loading typography..."));
        Platform.runLater(() -> loadFontsAndInitWindow(primaryStage));
    }

    private void loadFontsAndInitWindow(Stage primaryStage) {
        try {
            MonoFont.load();
            ThemeManager.get().attach();
            primaryStage.setTitle(appName);
            primaryStage.setMinWidth(900);
            primaryStage.setMinHeight(600);
            Rectangle2D visualBounds = Screen.getPrimary().getVisualBounds();
            if (visualBounds.getWidth() > 0 && visualBounds.getHeight() > 0) {
                primaryStage.setX(visualBounds.getMinX());
                primaryStage.setY(visualBounds.getMinY());
                primaryStage.setWidth(Math.max(900, visualBounds.getWidth()));
                primaryStage.setHeight(Math.max(600, visualBounds.getHeight()));
            }
            primaryStage.getIcons().addAll(
                    new Image(getClass().getResourceAsStream("/static/logo/logo-24.png")),
                    new Image(getClass().getResourceAsStream("/static/logo/logo-32.png")),
                    new Image(getClass().getResourceAsStream("/static/logo/logo-48.png")),
                    new Image(getClass().getResourceAsStream("/static/logo/logo-80.png")),
                    new Image(getClass().getResourceAsStream("/static/logo/logo-128.png"))
            );

            notifyPreloader(new StatusNotification(0.76, "Preparing main window..."));
            Platform.runLater(() -> initializeRouter(primaryStage));
        } catch (Exception error) {
            LOG.error("Startup failed", error);
            onStartupFailure(error);
        }
    }

    private void initializeRouter(Stage primaryStage) {
        try {
            router.getConfig().addStyleSheets(MonoFont.stylesheet());
            router.initialize(ApiroMain.class, primaryStage);
            notifyPreloader(new StatusNotification(0.84, "Loading workspace..."));
            Platform.runLater(() -> navigateAndRestoreWorkspace(primaryStage));
        } catch (Exception error) {
            LOG.error("Startup failed", error);
            onStartupFailure(error);
        }
    }

    private void navigateAndRestoreWorkspace(Stage primaryStage) {
        try {
            router.to(Pages.WORKSPACE);
            Scene scene = primaryStage.getScene();
            if (scene != null) {
                ThemeManager.get().applyTo(scene);
                if (scene.getRoot() != null) {
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                }
            }
            notifyPreloader(new StatusNotification(0.94, "Restoring open project..."));
            PauseTransition settle = new PauseTransition(Duration.millis(45));
            settle.setOnFinished(event -> revealPrimaryStage(primaryStage));
            settle.play();
        } catch (Exception error) {
            LOG.error("Startup failed", error);
            onStartupFailure(error);
        }
    }

    private void revealPrimaryStage(Stage primaryStage) {
        Scene scene = primaryStage.getScene();
        if (scene != null) {
            ThemeManager.get().applyTo(scene);
            if (scene.getRoot() != null) {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
        }
        primaryStage.show();
        Platform.runLater(() -> {
            if (!primaryStage.isMaximized()) {
                primaryStage.setMaximized(true);
            }
            LOG.info("Apiro Desktop primary window ready");
            notifyPreloader(new ReadyNotification());
        });
    }

    public static void main(String[] args) throws Exception {
        if (System.getProperty("javafx.preloader") == null) {
            System.setProperty("javafx.preloader", ApiroPreloader.class.getName());
        }
        ITechJavaFxApplication.run(ApiroMain.class, args);
    }
}
