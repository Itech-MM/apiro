package io.github.itech_mm.apiro.service.plugin;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public final class PluginPaths {
    private static final String DIR_NAME = ".apiro";
    private static final String PLUGINS_DIR = "plugins";

    private PluginPaths() {
    }

    public static Path pluginsDirectory() {
        return Path.of(System.getProperty("user.home"), DIR_NAME, PLUGINS_DIR);
    }

    public static Path resolveInside(Path root, String relativePath) {
        if (root == null) {
            throw new PluginException("Plugin folder is missing");
        }
        if (relativePath == null || relativePath.isBlank()) {
            throw new PluginException("Contributed file path is required");
        }
        try {
            Path candidate = Path.of(relativePath.trim());
            if (candidate.isAbsolute()) {
                throw new PluginException("Plugin path must stay inside the plugin folder: " + relativePath);
            }
            Path normalizedRoot = root.toAbsolutePath().normalize();
            Path resolved = normalizedRoot.resolve(candidate).normalize();
            if (!resolved.startsWith(normalizedRoot) || resolved.equals(normalizedRoot)) {
                throw new PluginException("Plugin path escapes plugin folder: " + relativePath);
            }
            return resolved;
        } catch (InvalidPathException error) {
            throw new PluginException("Invalid plugin file path: " + relativePath, error);
        }
    }
}
