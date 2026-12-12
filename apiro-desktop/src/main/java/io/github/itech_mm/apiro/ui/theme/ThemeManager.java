package io.github.itech_mm.apiro.ui.theme;

import io.github.itech_mm.apiro.service.plugin.PluginFonts;
import io.github.itech_mm.apiro.service.plugin.PluginLoader;
import io.github.itech_mm.apiro.service.plugin.PluginPaths;
import io.github.itech_mm.apiro.service.plugin.PluginScanResult;
import io.github.itech_mm.apiro.service.theme.IconPackCatalog;
import io.github.itech_mm.apiro.service.theme.IconPackDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeBase;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemePreference;
import io.github.itech_mm.apiro.service.theme.ThemeSheet;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

public final class ThemeManager {
    public static final String SKIP_THEME_KEY = "apiro.theme.skip";
    private static final String TRACKED_KEY = "apiro.theme.tracked";
    private static final ThemeManager INSTANCE = new ThemeManager(
            ThemeCatalog.builtIn(), IconPackCatalog.builtIn(), PluginPaths.pluginsDirectory());

    private final ThemeCatalog builtInCatalog;
    private final IconPackCatalog builtInIconPacks;
    private final Path pluginsDirectory;
    private final Set<Path> loadedFonts = new HashSet<>();
    private final ReadOnlyObjectWrapper<ThemeDefinition> active = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<PluginScanResult> plugins = new ReadOnlyObjectWrapper<>();
    private volatile ThemeCatalog catalog;
    private volatile IconPackCatalog iconPackCatalog;
    private volatile PluginScanResult scanResult;
    private volatile ThemeDefinition current;
    private volatile String iconPackOverride;
    private volatile String stylesheet;
    private boolean attached;

    private ThemeManager(ThemeCatalog builtInCatalog, IconPackCatalog builtInIconPacks, Path pluginsDirectory) {
        this.builtInCatalog = builtInCatalog;
        this.builtInIconPacks = builtInIconPacks;
        this.pluginsDirectory = pluginsDirectory;
        this.scanResult = PluginLoader.load(pluginsDirectory, this::registerFont);
        this.catalog = buildCatalog(builtInCatalog, scanResult);
        this.iconPackCatalog = buildIconPackCatalog(builtInIconPacks, scanResult);
        this.iconPackOverride = sanitizePackId(ThemePreference.loadIconPack(), iconPackCatalog);
        this.current = ThemePreference.load(catalog);
        this.stylesheet = sheetFor(current, iconPackOverride);
        this.active.set(current);
        this.plugins.set(scanResult);
    }

    public static ThemeManager get() {
        return INSTANCE;
    }

    public ThemeCatalog catalog() {
        return catalog;
    }

    public IconPackCatalog iconPacks() {
        return iconPackCatalog;
    }

    public ThemeDefinition active() {
        return current;
    }

    public String iconPackOverride() {
        return iconPackOverride;
    }

    public IconPackDefinition activeIconPack() {
        String id = !iconPackOverride.isEmpty() ? iconPackOverride : current.iconPack();
        return iconPackCatalog.resolve(id);
    }

    public boolean dark() {
        return current.base().dark();
    }

    public ReadOnlyObjectProperty<ThemeDefinition> activeProperty() {
        return active.getReadOnlyProperty();
    }

    public Path pluginsDirectory() {
        return pluginsDirectory;
    }

    public PluginScanResult plugins() {
        return scanResult;
    }

    public ReadOnlyObjectProperty<PluginScanResult> pluginsProperty() {
        return plugins.getReadOnlyProperty();
    }

    public synchronized void setIconPackOverride(String iconPackId) {
        String nextOverride = sanitizePackId(iconPackId, iconPackCatalog);
        if (nextOverride.equals(iconPackOverride)) {
            return;
        }
        String previousSheet = stylesheet;
        String nextSheet = sheetFor(current, nextOverride);
        iconPackOverride = nextOverride;
        stylesheet = nextSheet;
        runOnFx(() -> {
            if (!previousSheet.equals(nextSheet)) {
                replace(previousSheet, nextSheet);
            }
        });
    }

    public synchronized PluginScanResult reloadPlugins() {
        PluginScanResult reloaded = PluginLoader.load(pluginsDirectory, this::registerFont);
        ThemeCatalog nextCatalog = buildCatalog(builtInCatalog, reloaded);
        IconPackCatalog nextIconPacks = buildIconPackCatalog(builtInIconPacks, reloaded);
        ThemeDefinition previousTheme = current;
        ThemeDefinition resolved = nextCatalog.resolve(previousTheme.id(), previousTheme.base());
        String nextOverride = sanitizePackId(iconPackOverride, nextIconPacks);
        String previousSheet = stylesheet;
        scanResult = reloaded;
        catalog = nextCatalog;
        iconPackCatalog = nextIconPacks;
        iconPackOverride = nextOverride;
        current = resolved;
        String nextSheet = sheetFor(resolved, nextOverride);
        stylesheet = nextSheet;
        runOnFx(() -> {
            if (!previousSheet.equals(nextSheet)) {
                replace(previousSheet, nextSheet);
            }
            active.set(resolved);
            plugins.set(reloaded);
        });
        return reloaded;
    }

    public void activate(String id) {
        activate(catalog.resolve(id, current.base()));
    }

    public synchronized void activate(ThemeDefinition theme) {
        String previous = stylesheet;
        String next = sheetFor(theme, iconPackOverride);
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

    private boolean registerFont(Path fontFile) {
        if (loadedFonts.contains(fontFile)) {
            return true;
        }
        boolean loaded = PluginFonts.load(fontFile);
        if (loaded) {
            loadedFonts.add(fontFile);
        }
        return loaded;
    }

    private static ThemeCatalog buildCatalog(ThemeCatalog builtIn, PluginScanResult scan) {
        List<ThemeDefinition> merged = new ArrayList<>(builtIn.all());
        merged.addAll(scan.themes());
        return ThemeCatalog.of(merged);
    }

    private static IconPackCatalog buildIconPackCatalog(IconPackCatalog builtIn, PluginScanResult scan) {
        List<IconPackDefinition> merged = new ArrayList<>(builtIn.all());
        merged.addAll(scan.iconPacks());
        return IconPackCatalog.of(merged);
    }

    private static String sanitizePackId(String iconPackId, IconPackCatalog packs) {
        if (iconPackId == null || iconPackId.isBlank()) {
            return "";
        }
        String trimmed = iconPackId.trim();
        return packs.find(trimmed).isPresent() ? trimmed : "";
    }

    private String sheetFor(ThemeDefinition theme, String overridePackId) {
        String targetPackId = overridePackId != null && !overridePackId.isEmpty()
                ? overridePackId
                : theme.iconPack();
        IconPackDefinition iconPack = iconPackCatalog.resolve(targetPackId);
        return ThemeSheet.dataUri(ThemeSheet.css(
                theme, catalog.fallback(theme.base()), iconPack, iconPackCatalog.defaultPack()));
    }

    private void track(Window window) {
        if (shouldSkipTheme(window)) {
            return;
        }
        if (window.getProperties().putIfAbsent(TRACKED_KEY, Boolean.TRUE) == null) {
            window.sceneProperty().addListener((observable, previous, scene) -> install(scene));
        }
        install(window.getScene());
    }

    public void applyTo(Scene scene) {
        install(scene);
    }

    private void install(Scene scene) {
        if (scene == null || shouldSkipTheme(scene.getWindow())) {
            return;
        }
        if (shouldApplySceneFill(scene)) {
            scene.setFill(resolveBackgroundPaint(current));
        }
        ObservableList<String> sheets = scene.getStylesheets();
        if (!sheets.contains(stylesheet)) {
            sheets.add(stylesheet);
        }
    }

    private void replace(String previous, String next) {
        Paint background = resolveBackgroundPaint(current);
        for (Window window : Window.getWindows()) {
            if (shouldSkipTheme(window)) {
                continue;
            }
            Scene scene = window.getScene();
            if (scene == null) {
                continue;
            }
            if (shouldApplySceneFill(scene)) {
                scene.setFill(background);
            }
            ObservableList<String> sheets = scene.getStylesheets();
            sheets.remove(previous);
            if (!sheets.contains(next)) {
                sheets.add(next);
            }
        }
    }

    private static boolean shouldSkipTheme(Window window) {
        return window != null && Boolean.TRUE.equals(window.getProperties().get(SKIP_THEME_KEY));
    }

    private static boolean shouldApplySceneFill(Scene scene) {
        Window window = scene.getWindow();
        if (window instanceof PopupWindow || !(window instanceof Stage stage)) {
            return false;
        }
        if (stage.getStyle() == StageStyle.TRANSPARENT) {
            return false;
        }
        return !Color.TRANSPARENT.equals(scene.getFill());
    }

    private Paint resolveBackgroundPaint(ThemeDefinition theme) {
        if (theme == null) {
            return Color.WHITE;
        }
        String value = theme.ui().get("-fx-background");
        if (value == null || value.isBlank()) {
            ThemeDefinition fallback = catalog.fallback(theme.base());
            if (fallback != null) {
                value = fallback.ui().get("-fx-background");
            }
        }
        if (value != null && !value.isBlank()) {
            try {
                return Paint.valueOf(value.trim());
            } catch (IllegalArgumentException ignored) {
            }
        }
        return theme.base().dark() ? Color.web("#1E1E2E") : Color.WHITE;
    }

    private static void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
