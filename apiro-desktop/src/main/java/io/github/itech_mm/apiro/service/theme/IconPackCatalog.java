package io.github.itech_mm.apiro.service.theme;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class IconPackCatalog {
    public static final String DEFAULT_ID = "default";
    private static final String DEFAULT_RESOURCE = "/static/icons/default.json";
    public static final Map<String, List<String>> SELECTORS = selectors();

    private final Map<String, IconPackDefinition> packs;

    private IconPackCatalog(Map<String, IconPackDefinition> packs) {
        this.packs = packs;
    }

    public static IconPackCatalog builtIn() {
        IconPackDefinition fallback = IconPackJson.parse(read(DEFAULT_RESOURCE), true).iconPack();
        Map<String, IconPackDefinition> map = new LinkedHashMap<>();
        map.put(fallback.id(), fallback);
        return new IconPackCatalog(map);
    }

    public static IconPackCatalog of(List<IconPackDefinition> definitions) {
        Map<String, IconPackDefinition> map = new LinkedHashMap<>();
        for (IconPackDefinition definition : definitions) {
            map.putIfAbsent(definition.id(), definition);
        }
        if (!map.containsKey(DEFAULT_ID)) {
            throw new ThemeException("The icon pack catalog must contain the built-in default icon pack");
        }
        return new IconPackCatalog(map);
    }

    public List<IconPackDefinition> all() {
        return List.copyOf(packs.values());
    }

    public Optional<IconPackDefinition> find(String id) {
        return Optional.ofNullable(id == null ? null : packs.get(id.trim()));
    }

    public IconPackDefinition defaultPack() {
        return packs.get(DEFAULT_ID);
    }

    public IconPackDefinition resolve(String id) {
        return find(id).orElseGet(this::defaultPack);
    }

    private static Map<String, List<String>> selectors() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("play", List.of(".icon-play"));
        map.put("stop", List.of(".icon-stop"));
        map.put("plus", List.of(".icon-plus"));
        map.put("minus", List.of(".icon-minus"));
        map.put("search", List.of(".icon-search"));
        map.put("folder", List.of(".icon-folder"));
        map.put("folder-open", List.of(".icon-folder-open", ".request-tree .tree-cell:expanded .icon-folder"));
        map.put("folder-plus", List.of(".icon-folder-plus"));
        map.put("edit", List.of(".icon-edit"));
        map.put("copy", List.of(".icon-copy"));
        map.put("refresh", List.of(".icon-refresh"));
        map.put("trash", List.of(".icon-trash"));
        map.put("save", List.of(".icon-save"));
        map.put("wrap", List.of(".icon-wrap"));
        map.put("tree", List.of(".icon-tree"));
        map.put("history", List.of(".icon-history"));
        map.put("globe", List.of(".icon-globe"));
        map.put("mock", List.of(".icon-mock"));
        map.put("settings", List.of(".icon-settings"));
        map.put("contrast", List.of(".icon-contrast"));
        map.put("chevron-right", List.of(".icon-chevron-right", ".request-tree .tree-disclosure-node .arrow"));
        map.put("chevron-down", List.of(
                ".icon-chevron-down",
                ".tab-pane > .tab-header-area > .control-buttons-tab > .container > .tab-down-button > .arrow"));
        map.put("close", List.of(".icon-close", ".request-tabs .tab .tab-close-button"));
        map.put("tune", List.of(".icon-tune"));
        map.put("check", List.of(".check-box > .box > .mark"));
        map.put("filter", List.of(".icon-filter"));
        map.put("locate", List.of(".icon-locate"));
        map.put("expand-all", List.of(".icon-expand-all"));
        map.put("more", List.of(".icon-more"));
        map.put("folder-badge-lock", List.of(".icon-folder-badge-lock"));
        map.put("folder-badge-user", List.of(".icon-folder-badge-user"));
        map.put("folder-badge-cart", List.of(".icon-folder-badge-cart"));
        map.put("folder-badge-gear", List.of(".icon-folder-badge-gear"));
        map.put("folder-badge-pulse", List.of(".icon-folder-badge-pulse"));
        map.put("folder-badge-file", List.of(".icon-folder-badge-file"));
        map.put("sidebar", List.of(".icon-sidebar"));
        map.put("split-h", List.of(".icon-split-h"));
        map.put("split-v", List.of(".icon-split-v"));
        map.put("mcp", List.of(".icon-mcp"));
        map.put("undo", List.of(".icon-undo"));
        map.put("redo", List.of(".icon-redo"));
        return Map.copyOf(map);
    }

    private static String read(String path) {
        try (InputStream stream = IconPackCatalog.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new ThemeException("Built-in icon pack is missing: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new ThemeException("Built-in icon pack could not be read: " + path, error);
        }
    }
}
