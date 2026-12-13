package io.github.itech_mm.apiro.ui.help;

import io.github.itech_mm.apiro.ui.AppStatus;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Safely opens external URLs in the OS default browser with a clipboard fallback.
 */
public final class ExternalLinks {

    private static final Logger LOG = LogManager.getLogger(ExternalLinks.class);

    private ExternalLinks() {
    }

    public static void open(String url, AppStatus status) {
        if (url == null || url.isBlank()) {
            return;
        }
        try {
            URI uri = URI.create(url.trim());
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri);
                return;
            }
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("mac")) {
                new ProcessBuilder("open", uri.toString()).start();
                return;
            }
            if (os.contains("nux") || os.contains("nix")) {
                new ProcessBuilder("xdg-open", uri.toString()).start();
                return;
            }
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException error) {
            LOG.warn("Could not open external URL {}: {}", url, error.getMessage());
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(url);
        Clipboard.getSystemClipboard().setContent(content);
        if (status != null) {
            status.show("Link copied to clipboard: " + url);
        }
    }
}
