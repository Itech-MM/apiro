package io.github.itech_mm.apiro.service.plugin;

import io.github.itech_mm.apiro.service.plugin.PluginManifest.FontContribution;
import io.github.itech_mm.apiro.service.plugin.PluginManifest.IconPackContribution;
import io.github.itech_mm.apiro.service.plugin.PluginManifest.ThemeContribution;
import io.github.itech_mm.apiro.service.theme.IconPackCatalog;
import io.github.itech_mm.apiro.service.theme.IconPackDefinition;
import io.github.itech_mm.apiro.service.theme.IconPackJson;
import io.github.itech_mm.apiro.service.theme.ThemeCatalog;
import io.github.itech_mm.apiro.service.theme.ThemeDefinition;
import io.github.itech_mm.apiro.service.theme.ThemeException;
import io.github.itech_mm.apiro.service.theme.ThemeJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public final class PluginLoader {
    public static final String MANIFEST_FILE = "plugin.json";
    public static final String DISABLED_MARKER = ".disabled";

    @FunctionalInterface
    public interface FontRegistrar {
        boolean load(Path fontFile);
    }

    private PluginLoader() {
    }

    public static PluginScanResult load(Path directory) {
        return load(directory, file -> true);
    }

    public static PluginScanResult load(Path directory, FontRegistrar fontRegistrar) {
        if (directory == null || !Files.isDirectory(directory)) {
            return PluginScanResult.empty(directory);
        }
        List<Path> folders = scanDirectories(directory);
        if (folders.isEmpty()) {
            return PluginScanResult.empty(directory);
        }
        FontRegistrar registrar = fontRegistrar == null ? file -> true : fontRegistrar;
        Set<String> claimedThemeIds = new HashSet<>(Set.of(ThemeCatalog.LIGHT_ID, ThemeCatalog.DARK_ID));
        Set<String> claimedIconPackIds = new HashSet<>(Set.of(IconPackCatalog.DEFAULT_ID));
        List<PluginRecord> records = new ArrayList<>();
        List<ThemeDefinition> allThemes = new ArrayList<>();
        List<Path> allFonts = new ArrayList<>();
        List<IconPackDefinition> allIconPacks = new ArrayList<>();
        for (Path folder : folders) {
            PluginRecord record = loadFolder(folder, claimedThemeIds, claimedIconPackIds, registrar);
            records.add(record);
            if (record.loaded()) {
                allThemes.addAll(record.themes());
                allFonts.addAll(record.fonts());
                allIconPacks.addAll(record.iconPacks());
            }
        }
        return new PluginScanResult(directory, records, allThemes, allFonts, allIconPacks);
    }

    private static List<Path> scanDirectories(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries
                    .filter(Files::isDirectory)
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
                    .toList();
        } catch (IOException error) {
            return List.of();
        }
    }

    private static PluginRecord loadFolder(Path folder, Set<String> claimedThemeIds,
                                           Set<String> claimedIconPackIds, FontRegistrar registrar) {
        boolean disabled = Files.exists(folder.resolve(DISABLED_MARKER));
        Path manifestPath = folder.resolve(MANIFEST_FILE);
        if (!Files.isRegularFile(manifestPath)) {
            return new PluginRecord(folder, null, List.of(), List.of(), List.of(), List.of(),
                    "Missing " + MANIFEST_FILE, disabled);
        }
        try {
            String rawManifest = Files.readString(manifestPath, StandardCharsets.UTF_8);
            PluginManifestJson.Parsed parsedManifest = PluginManifestJson.parse(rawManifest);
            PluginManifest manifest = parsedManifest.manifest();
            if (disabled) {
                return new PluginRecord(folder, manifest, List.of(), List.of(), List.of(), List.of(), "", true);
            }
            List<String> warnings = new ArrayList<>(parsedManifest.warnings());
            List<Path> fonts = loadFonts(folder, manifest.fonts(), registrar, warnings);
            List<IconPackDefinition> iconPacks = loadIconPacks(folder, manifest.iconPacks(),
                    claimedIconPackIds, warnings);
            List<ThemeDefinition> themes = loadThemes(folder, manifest.themes(), claimedThemeIds, warnings);
            return new PluginRecord(folder, manifest, themes, fonts, iconPacks, warnings, "", false);
        } catch (PluginException | ThemeException | IOException error) {
            return new PluginRecord(folder, null, List.of(), List.of(), List.of(), List.of(), error.getMessage(),
                    disabled);
        }
    }

    private static List<Path> loadFonts(Path folder, List<FontContribution> contributions, FontRegistrar registrar,
                                        List<String> warnings) {
        List<Path> loaded = new ArrayList<>();
        for (FontContribution contribution : contributions) {
            for (String relativePath : contribution.files()) {
                try {
                    Path fontFile = PluginPaths.resolveInside(folder, relativePath);
                    if (!Files.isRegularFile(fontFile)) {
                        warnings.add("Font \"" + contribution.family() + "\" file missing: " + relativePath);
                        continue;
                    }
                    if (!registrar.load(fontFile)) {
                        warnings.add("Font \"" + contribution.family() + "\" failed to load: " + relativePath);
                        continue;
                    }
                    loaded.add(fontFile);
                } catch (PluginException error) {
                    warnings.add("Font \"" + contribution.family() + "\" skipped: " + error.getMessage());
                }
            }
        }
        return loaded;
    }

    private static List<IconPackDefinition> loadIconPacks(Path folder, List<IconPackContribution> contributions,
                                                          Set<String> claimedIds, List<String> warnings) {
        List<IconPackDefinition> packs = new ArrayList<>();
        for (IconPackContribution contribution : contributions) {
            try {
                Path packFile = PluginPaths.resolveInside(folder, contribution.file());
                if (!Files.isRegularFile(packFile)) {
                    warnings.add("Icon pack \"" + contribution.id() + "\" skipped: missing file "
                            + contribution.file());
                    continue;
                }
                String rawPack = Files.readString(packFile, StandardCharsets.UTF_8);
                IconPackJson.Parsed parsedPack = IconPackJson.parse(rawPack, contribution.id(),
                        contribution.name(), false);
                IconPackDefinition pack = parsedPack.iconPack();
                if (!claimedIds.add(pack.id())) {
                    warnings.add("Icon pack \"" + pack.id() + "\" skipped: id is already registered");
                    continue;
                }
                packs.add(pack);
                for (String warning : parsedPack.warnings()) {
                    warnings.add("Icon pack \"" + pack.id() + "\": " + warning);
                }
            } catch (PluginException | ThemeException | IOException error) {
                warnings.add("Icon pack \"" + contribution.id() + "\" skipped: " + error.getMessage());
            }
        }
        return packs;
    }

    private static List<ThemeDefinition> loadThemes(Path folder, List<ThemeContribution> contributions,
                                                    Set<String> claimedThemeIds, List<String> warnings) {
        List<ThemeDefinition> themes = new ArrayList<>();
        for (ThemeContribution contribution : contributions) {
            try {
                Path themeFile = PluginPaths.resolveInside(folder, contribution.file());
                if (!Files.isRegularFile(themeFile)) {
                    warnings.add("Theme \"" + contribution.id() + "\" skipped: missing file " + contribution.file());
                    continue;
                }
                String rawTheme = Files.readString(themeFile, StandardCharsets.UTF_8);
                ThemeJson.Parsed parsedTheme = ThemeJson.parse(rawTheme, contribution.id(), contribution.name(),
                        contribution.base(), false);
                ThemeDefinition theme = parsedTheme.theme();
                if (!claimedThemeIds.add(theme.id())) {
                    warnings.add("Theme \"" + theme.id() + "\" skipped: id is already registered");
                    continue;
                }
                themes.add(theme);
                for (String warning : parsedTheme.warnings()) {
                    warnings.add("Theme \"" + theme.id() + "\": " + warning);
                }
            } catch (PluginException | ThemeException | IOException error) {
                warnings.add("Theme \"" + contribution.id() + "\" skipped: " + error.getMessage());
            }
        }
        return themes;
    }
}
