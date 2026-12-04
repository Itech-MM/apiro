package io.github.itech_mm.apiro.service.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.github.itech_mm.apiro.service.plugin.PluginInstaller.InstallResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginInstallerTest {
    private static final String MANIFEST_V1 = """
            {
              "id": "acme.midnight",
              "name": "Midnight",
              "version": "1.0.0",
              "contributes": {
                "themes": [
                  { "id": "midnight", "name": "Midnight", "base": "dark", "file": "themes/midnight.json" }
                ]
              }
            }
            """;
    private static final String MANIFEST_V2 = """
            {
              "id": "acme.midnight",
              "name": "Midnight Pro",
              "version": "2.0.0",
              "contributes": {
                "themes": [
                  { "id": "midnight", "name": "Midnight Pro", "base": "dark", "file": "themes/midnight.json" }
                ]
              }
            }
            """;
    private static final String THEME_JSON = "{\"ui\":{\"-fx-base\":\"#0B0F1A\"}}";

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        for (HttpServer server : servers) {
            server.stop(0);
        }
        servers.clear();
    }

    @Test
    void installsRootAndSingleWrapperFolderArchivesAndLoadsThem(@TempDir Path temp) throws IOException {
        Path pluginsDir = temp.resolve("plugins");
        Path rootZip = temp.resolve("root.zip");
        writeZip(rootZip, Map.of(
                "plugin.json", MANIFEST_V1,
                "themes/midnight.json", THEME_JSON));

        InstallResult result = PluginInstaller.installZip(rootZip, pluginsDir);
        assertEquals("acme.midnight", result.manifest().id());
        assertTrue(Files.isRegularFile(pluginsDir.resolve("acme.midnight/plugin.json")));

        Path nestedZip = temp.resolve("nested.zip");
        writeZip(nestedZip, Map.of(
                "__MACOSX/._plugin.json", "ignored",
                "midnight-release/plugin.json", MANIFEST_V2,
                "midnight-release/themes/midnight.json", THEME_JSON));

        InstallResult updated = PluginInstaller.installZip(nestedZip, pluginsDir);
        assertEquals("2.0.0", updated.manifest().version());
        PluginScanResult scan = PluginLoader.load(pluginsDir);
        assertEquals(1, scan.plugins().size());
        assertEquals("Midnight Pro", scan.plugins().get(0).displayName());
        assertEquals(1, scan.themes().size());
    }

    @Test
    void rejectsZipSlipAndPreservesExistingInstallation(@TempDir Path temp) throws IOException {
        Path pluginsDir = temp.resolve("plugins");
        Path goodZip = temp.resolve("good.zip");
        writeZip(goodZip, Map.of("plugin.json", MANIFEST_V1, "themes/midnight.json", THEME_JSON));
        PluginInstaller.installZip(goodZip, pluginsDir);

        Path evilZip = temp.resolve("evil.zip");
        writeZip(evilZip, Map.of("../../outside.txt", "pwned", "plugin.json", MANIFEST_V2));
        assertThrows(PluginException.class, () -> PluginInstaller.installZip(evilZip, pluginsDir));
        assertFalse(Files.exists(temp.resolve("outside.txt")));

        Path brokenZip = temp.resolve("broken.zip");
        writeZip(brokenZip, Map.of("themes/only.json", THEME_JSON));
        assertThrows(PluginException.class, () -> PluginInstaller.installZip(brokenZip, pluginsDir));
        assertEquals("1.0.0", PluginLoader.load(pluginsDir).plugins().get(0).manifest().version());
    }

    @Test
    void validatesDownloadUrlsAndInstallsOverHttpWithRedirects(@TempDir Path temp) throws IOException {
        assertThrows(PluginException.class, () -> PluginInstaller.validateDownloadUrl(""));
        assertThrows(PluginException.class, () -> PluginInstaller.validateDownloadUrl("file:///tmp/plugin.zip"));
        assertThrows(PluginException.class, () -> PluginInstaller.validateDownloadUrl("ftp://example.com/a.zip"));

        byte[] payload = zipBytes(Map.of(
                "acme.midnight/plugin.json", MANIFEST_V1,
                "acme.midnight/themes/midnight.json", THEME_JSON));

        HttpServer server = server();
        server.createContext("/latest.zip", exchange -> {
            exchange.getResponseHeaders().add("Location", "/releases/midnight.zip");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/releases/midnight.zip", exchange -> {
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.createContext("/missing.zip", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();

        int port = server.getAddress().getPort();
        Path pluginsDir = temp.resolve("plugins");
        InstallResult installed = PluginInstaller.downloadAndInstall(
                "http://127.0.0.1:" + port + "/latest.zip", pluginsDir);
        assertEquals("acme.midnight", installed.manifest().id());
        assertEquals(1, PluginLoader.load(pluginsDir).themes().size());

        assertThrows(PluginException.class, () -> PluginInstaller.downloadAndInstall(
                "http://127.0.0.1:" + port + "/missing.zip", pluginsDir));
    }

    @Test
    void disablesEnablesAndUninstallsPluginsSafely(@TempDir Path temp) throws IOException {
        Path pluginsDir = temp.resolve("plugins");
        Path zip = temp.resolve("midnight.zip");
        writeZip(zip, Map.of("plugin.json", MANIFEST_V1, "themes/midnight.json", THEME_JSON));
        InstallResult installed = PluginInstaller.installZip(zip, pluginsDir);
        Path pluginFolder = installed.installedDirectory();

        PluginInstaller.setEnabled(pluginFolder, pluginsDir, false);
        PluginScanResult disabledScan = PluginLoader.load(pluginsDir);
        assertEquals(1, disabledScan.plugins().size());
        assertTrue(disabledScan.plugins().get(0).disabled());
        assertTrue(disabledScan.themes().isEmpty());

        PluginInstaller.setEnabled(pluginFolder, pluginsDir, true);
        PluginScanResult enabledScan = PluginLoader.load(pluginsDir);
        assertEquals(1, enabledScan.plugins().size());
        assertFalse(enabledScan.plugins().get(0).disabled());
        assertEquals(1, enabledScan.themes().size());

        Path outsideDir = Files.createDirectories(temp.resolve("outside"));
        assertThrows(PluginException.class, () -> PluginInstaller.setEnabled(outsideDir, pluginsDir, false));
        assertThrows(PluginException.class, () -> PluginInstaller.uninstall(outsideDir, pluginsDir));
        assertThrows(PluginException.class, () -> PluginInstaller.uninstall(pluginsDir, pluginsDir));
        assertTrue(Files.isDirectory(outsideDir));

        PluginInstaller.uninstall(pluginFolder, pluginsDir);
        assertFalse(Files.exists(pluginFolder));
        assertTrue(PluginLoader.load(pluginsDir).plugins().isEmpty());
    }

    private HttpServer server() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servers.add(server);
        return server;
    }

    private static void writeZip(Path dest, Map<String, String> entries) throws IOException {
        Files.write(dest, zipBytes(entries));
    }

    private static byte[] zipBytes(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }
}
