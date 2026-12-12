package io.github.itech_mm.apiro;

import java.util.Objects;

import io.github.itech_framework.core.annotations.ComponentScan;
import io.github.itech_framework.core.annotations.api_client.EnableApiClient;
import io.github.itech_framework.core.annotations.jfx.EnableJavaFx;
import io.github.itech_framework.core.annotations.properties.Property;
import io.github.itech_framework.java_fx.ITechJavaFxApplication;
import io.github.itech_framework.java_fx.router.config.RouterConfig;
import io.github.itech_framework.java_fx.ui.layout.LayoutConfig;
import io.github.itech_mm.apiro.ui.MonoFont;
import io.github.itech_mm.apiro.ui.Pages;
import io.github.itech_mm.apiro.ui.WorkspaceController;
import io.github.itech_mm.apiro.ui.page.environments.EnvironmentsController;
import io.github.itech_mm.apiro.ui.page.history.HistoryController;
import io.github.itech_mm.apiro.ui.page.mocks.MocksController;
import io.github.itech_mm.apiro.ui.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Screen;
import javafx.stage.Stage;

@ComponentScan(basePackage = "io.github.itech_mm.apiro")
@EnableJavaFx
@EnableApiClient
public class ApiroMain extends ITechJavaFxApplication {

    @Property(key = "app.name", defaultValue = "Apiro")
    private String appName;

    @Override
    protected void onInit() throws Exception {
        RouterConfig.setDarkModeKey("isDarkMode");
        router.getConfig().addStyleSheets(Objects.requireNonNull(getClass().getResource("/static/css/app.css")).toExternalForm());

        router.getConfig().addLayoutConfig("main", new LayoutConfig("/views/layout/main.fxml"));

        router.registerRoute(Pages.WORKSPACE, "/views/workspace-view.fxml", WorkspaceController.class, null, "main");
        router.registerRoute(Pages.ENVIRONMENTS, "/views/page/environments-view.fxml", EnvironmentsController.class, null, "main");
        router.registerRoute(Pages.HISTORY, "/views/page/history-view.fxml", HistoryController.class, null, "main");
        router.registerRoute(Pages.MOCKS, "/views/page/mocks-view.fxml", MocksController.class, null, "main");
    }

    @Override
    public void start(Stage primaryStage) throws Exception {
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

        router.getConfig().addStyleSheets(MonoFont.stylesheet());
        router.initialize(ApiroMain.class, primaryStage);
        router.to(Pages.WORKSPACE);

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
        });
    }

    public static void main(String[] args) throws Exception {
        ITechJavaFxApplication.run(ApiroMain.class, args);
    }
}
