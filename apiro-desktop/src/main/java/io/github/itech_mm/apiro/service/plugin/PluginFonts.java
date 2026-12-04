package io.github.itech_mm.apiro.service.plugin;

import io.github.itech_mm.apiro.ui.MonoFont;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javafx.scene.text.Font;

public final class PluginFonts {
    private PluginFonts() {
    }

    public static boolean load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return false;
        }
        try (InputStream stream = Files.newInputStream(file)) {
            return Font.loadFont(stream, MonoFont.EDITOR_SIZE) != null;
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }
}
