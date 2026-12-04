package io.github.itech_mm.apiro.service.theme;

import io.github.itech_framework.core.utils.DataStorageUtil;
import io.github.itech_framework.java_fx.router.config.RouterConfig;

public final class ThemePreference {
    private static final String THEME_ID_KEY = "apiro.theme.id";
    private static final String ICON_PACK_KEY = "apiro.theme.iconPack";

    private ThemePreference() {
    }

    public static ThemeDefinition load(ThemeCatalog catalog) {
        ThemeBase base = storedDark() ? ThemeBase.DARK : ThemeBase.LIGHT;
        return catalog.resolve(storedId(), base);
    }

    public static void save(ThemeDefinition theme) {
        store(THEME_ID_KEY, theme.id());
        store(RouterConfig.getDarkModeKey(), theme.base().dark());
    }

    public static String loadIconPack() {
        String value = storedValue(ICON_PACK_KEY);
        return value == null ? "" : value;
    }

    public static void saveIconPack(String iconPackId) {
        store(ICON_PACK_KEY, iconPackId == null ? "" : iconPackId.trim());
    }

    private static String storedId() {
        return storedValue(THEME_ID_KEY);
    }

    private static String storedValue(String key) {
        try {
            String stored = DataStorageUtil.load(key, String.class);
            return stored == null ? null : stored.replace("\"", "").trim();
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static boolean storedDark() {
        try {
            Object stored = DataStorageUtil.load(RouterConfig.getDarkModeKey());
            return Boolean.parseBoolean(String.valueOf(stored).replace("\"", "").trim());
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static void store(String key, Object value) {
        try {
            DataStorageUtil.save(key, value);
        } catch (RuntimeException error) {
            return;
        }
    }
}
