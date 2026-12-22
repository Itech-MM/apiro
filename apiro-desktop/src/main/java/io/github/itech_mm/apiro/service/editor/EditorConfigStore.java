package io.github.itech_mm.apiro.service.editor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class EditorConfigStore {

    private static final String DIR_NAME = ".apiro";
    private static final String CONFIG_FILE = "editor-config.json";
    private static final String LANGUAGES_DIR = "languages";

    private EditorConfigStore() {
    }

    public static Path configFile() {
        return Path.of(System.getProperty("user.home"), DIR_NAME, CONFIG_FILE);
    }

    public static Path languagesDirectory() {
        return Path.of(System.getProperty("user.home"), DIR_NAME, LANGUAGES_DIR);
    }

    public static EditorConfig load() {
        return load(configFile());
    }

    public static EditorConfig load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return EditorConfig.defaults();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            return EditorConfig.fromJson(json);
        } catch (IOException | RuntimeException ignored) {
            return EditorConfig.defaults();
        }
    }

    public static void save(EditorConfig config) throws IOException {
        save(configFile(), config);
    }

    public static void save(Path file, EditorConfig config) throws IOException {
        EditorConfig safe = config == null ? EditorConfig.defaults() : config;
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        Files.writeString(temp, safe.toJson() + "\n", StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
