package io.github.itech_mm.apiro.ui.theme;

import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemePreference;
import io.github.itech_mm.apiro.service.theme.ThemeSheet;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.stage.Window;

public final class ThemeManager {

    private static final String TRACKED_KEY = "apiro.theme.tracked";

    private static final ThemeManager INSTANCE = new ThemeManager(ThemeCatalog.builtIn());

    private final ThemeCatalog catalog;
    private final ReadOnlyObjectWrapper<ThemeDefinition> active = new ReadOnlyObjectWrapper<>();
    private volatile ThemeDefinition current;
    private volatile String stylesheet;
    private boolean attached;

    private ThemeManager(ThemeCatalog catalog) {
        this.catalog = catalog;
        this.current = ThemePreference.load(catalog);
        this.stylesheet = sheetFor(current);
        this.active.set(current);
    }

    public static ThemeManager get() {
        return INSTANCE;
    }

    public ThemeCatalog catalog() {
        return catalog;
    }

    public ThemeDefinition active() {
        return current;
    }

    public boolean dark() {
        return current.base().dark();
    }

    public ReadOnlyObjectProperty<ThemeDefinition> activeProperty() {
        return active.getReadOnlyProperty();
    }

    public void activate(String id) {
        activate(catalog.resolve(id, current.base()));
    }

    public synchronized void activate(ThemeDefinition theme) {
        String previous = stylesheet;
        String next = sheetFor(theme);
        current = theme;
        stylesheet = next;
        runOnFx(() -> {
            if (!previous.equals(next)) {
                replace(previous, next);
            }
            active.set(theme);
        });
    }

    public void toggleBase() {
        ThemeBase opposite = current.base().opposite();
        activate(catalog.fallback(opposite));
    }

    public synchronized void attach() {
        if (attached) {
            return;
        }
        attached = true;
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                if (change.wasAdded()) {
                    change.getAddedSubList().forEach(this::track);
                }
            }
        });
        Window.getWindows().forEach(this::track);
    }

    private String sheetFor(ThemeDefinition theme) {
        return ThemeSheet.dataUri(ThemeSheet.css(theme, catalog.fallback(theme.base())));
    }

    private void track(Window window) {
        if (window.getProperties().putIfAbsent(TRACKED_KEY, Boolean.TRUE) == null) {
            window.sceneProperty().addListener((observable, previous, scene) -> install(scene));
        }
        install(window.getScene());
    }

    private void install(Scene scene) {
        if (scene == null) {
            return;
        }
        ObservableList<String> sheets = scene.getStylesheets();
        if (!sheets.contains(stylesheet)) {
            sheets.add(stylesheet);
        }
    }

    private void replace(String previous, String next) {
        for (Window window : Window.getWindows()) {
            Scene scene = window.getScene();
            if (scene == null) {
                continue;
            }
            ObservableList<String> sheets = scene.getStylesheets();
            sheets.remove(previous);
            if (!sheets.contains(next)) {
                sheets.add(next);
            }
        }
    }

    private static void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
