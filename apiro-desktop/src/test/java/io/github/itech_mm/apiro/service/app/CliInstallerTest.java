package io.github.itech_mm.apiro.service.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseAsset;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliInstallerTest {
    @TempDir
    Path tempDir;

    @Test
    void selectsMatchingCliAssetAndIgnoresDesktopAndChecksums() {
        ReleaseInfo release = new ReleaseInfo(
                "v1.2.0",
                "1.2.0",
                "Apiro 1.2.0",
                "",
                "https://github.com/example/apiro/releases/tag/v1.2.0",
                "",
                List.of(
                        new ReleaseAsset("Apiro-1.2.0-windows-x64.msi", "https://example.com/desktop.msi", 10),
                        new ReleaseAsset("apiro-cli-1.2.0-windows-x64.zip", "https://example.com/cli-win.zip", 10),
                        new ReleaseAsset("apiro-cli-1.2.0-macos-arm64.tar.gz", "https://example.com/cli-mac.tar.gz", 10),
                        new ReleaseAsset("apiro-cli-1.2.0-linux-x64.tar.gz", "https://example.com/cli-linux.tar.gz", 10),
                        new ReleaseAsset("SHA256SUMS.txt", "https://example.com/SHA256SUMS.txt", 10)));

        assertEquals("apiro-cli-1.2.0-windows-x64.zip",
                CliInstaller.selectCliAsset(release, "Windows 11", "amd64").orElseThrow().name());
        assertEquals("apiro-cli-1.2.0-macos-arm64.tar.gz",
                CliInstaller.selectCliAsset(release, "Mac OS X", "aarch64").orElseThrow().name());
        assertEquals("apiro-cli-1.2.0-linux-x64.tar.gz",
                CliInstaller.selectCliAsset(release, "Linux", "amd64").orElseThrow().name());
        assertTrue(CliInstaller.isUpdateAvailable("apiro 1.1.0", release));
        assertFalse(CliInstaller.isUpdateAvailable("apiro 1.2.0", release));
    }

    @Test
    void parsesSha256SumsAndComputesHash() throws Exception {
        Path file = Files.writeString(tempDir.resolve("sample.txt"), "apiro", StandardCharsets.UTF_8);
        String hash = CliInstaller.sha256Hex(file);
        Map<String, String> parsed = CliInstaller.parseSha256Sums(
                hash + "  apiro-cli-1.2.0-windows-x64.zip\n"
                        + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa *other.zip\n");
        assertEquals(hash, parsed.get("apiro-cli-1.2.0-windows-x64.zip"));
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", parsed.get("other.zip"));
    }

    @Test
    void extractsZipStrippingTopFolderAndRejectsPathTraversal() throws Exception {
        Path goodZip = tempDir.resolve("good.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(goodZip))) {
            zos.putNextEntry(new ZipEntry("apiro-cli-1.2.0/apiro.exe"));
            zos.write("exe".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("apiro-cli-1.2.0/app/data.txt"));
            zos.write("ok".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path dest = Files.createDirectory(tempDir.resolve("out"));
        CliInstaller.extractZipStrippingTopLevel(goodZip, dest);
        assertTrue(Files.isRegularFile(dest.resolve("apiro.exe")));
        assertEquals("ok", Files.readString(dest.resolve("app/data.txt"), StandardCharsets.UTF_8));

        Path badZip = tempDir.resolve("bad.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(badZip))) {
            zos.putNextEntry(new ZipEntry("apiro-cli-1.2.0/../../evil.txt"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path badDest = Files.createDirectory(tempDir.resolve("bad-out"));
        assertThrows(IOException.class, () -> CliInstaller.extractZipStrippingTopLevel(badZip, badDest));
    }

    @Test
    void cleansOldVersionsWhileKeepingActiveVersion() throws Exception {
        Path versions = Files.createDirectory(tempDir.resolve("versions"));
        Path oldVer = Files.createDirectory(versions.resolve("1.1.0"));
        Files.writeString(oldVer.resolve("apiro.exe"), "old");
        Path activeVer = Files.createDirectory(versions.resolve("1.2.0"));
        Files.writeString(activeVer.resolve("apiro.exe"), "new");

        CliInstaller.cleanupOldVersions(versions, activeVer);
        assertFalse(Files.exists(oldVer));
        assertTrue(Files.isRegularFile(activeVer.resolve("apiro.exe")));
    }

    @Test
    void offersMatchingPreReleaseCliWhenMissingOrOlder() {
        assertTrue(CliInstaller.shouldOfferMatchingPreRelease("1.2.0-rc.1", ""));
        assertTrue(CliInstaller.shouldOfferMatchingPreRelease("1.2.0-rc.1", null));
        assertTrue(CliInstaller.shouldOfferMatchingPreRelease("1.2.0-rc.1", "1.1.0"));
        assertFalse(CliInstaller.shouldOfferMatchingPreRelease("1.2.0-rc.1", "1.2.0-rc.1"));
        assertFalse(CliInstaller.shouldOfferMatchingPreRelease("1.2.0-rc.1", "1.2.0"));
        assertFalse(CliInstaller.shouldOfferMatchingPreRelease("1.2.0", ""));
        assertFalse(CliInstaller.shouldOfferMatchingPreRelease("1.2.0", "1.1.0"));
    }
}
