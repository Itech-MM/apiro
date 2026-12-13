package io.github.itech_mm.apiro.service.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.update.UpdateCheckService.CheckResult;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.ReleaseInfo;
import io.github.itech_mm.apiro.service.update.UpdateCheckService.Status;
import org.junit.jupiter.api.Test;

class SemVerAndUpdateCheckTest {

    @Test
    void parsesAndOrdersSemanticVersionsCorrectly() {
        SemVer v1 = SemVer.parse("v1.0.0").orElseThrow();
        SemVer v1Rc = SemVer.parse("1.0.0-rc.1").orElseThrow();
        SemVer v1Patch = SemVer.parse("1.0.1").orElseThrow();
        SemVer v1Minor = SemVer.parse("1.2.0").orElseThrow();
        SemVer v2 = SemVer.parse("v2.0.0+build.42").orElseThrow();

        assertTrue(v1.isNewerThan(v1Rc));
        assertTrue(v1Patch.isNewerThan(v1));
        assertTrue(v1Minor.isNewerThan(v1Patch));
        assertTrue(v2.isNewerThan(v1Minor));
        assertFalse(v1.isNewerThan(v1));
    }

    @Test
    void parsesGitHubReleaseAndSelectsOsSpecificInstaller() {
        String json = """
                {
                  "tag_name": "v1.1.0",
                  "name": "Apiro v1.1.0",
                  "body": "### What's New\\n- Logging & Updates",
                  "html_url": "https://github.com/flexitech-mm/apiro/releases/tag/v1.1.0",
                  "published_at": "2026-12-13T00:00:00Z",
                  "assets": [
                    {"name": "Apiro-1.1.0-windows-x64.msi", "browser_download_url": "https://dl/win.msi", "size": 52428800},
                    {"name": "apiro-cli-1.1.0-windows-x64.zip", "browser_download_url": "https://dl/win-cli.zip", "size": 1000000},
                    {"name": "Apiro-1.1.0-macos-arm64.dmg", "browser_download_url": "https://dl/mac-arm.dmg", "size": 50000000},
                    {"name": "Apiro-1.1.0-macos-x64.dmg", "browser_download_url": "https://dl/mac-x64.dmg", "size": 50000000},
                    {"name": "Apiro-1.1.0-linux-amd64.deb", "browser_download_url": "https://dl/linux.deb", "size": 48000000}
                  ]
                }
                """;
        ReleaseInfo release = UpdateCheckService.parseGitHubReleaseJson(json);
        assertEquals("1.1.0", release.version());
        assertEquals("https://dl/win.msi", UpdateCheckService.selectDownloadUrl(release, "Windows 11", "amd64"));
        assertEquals("https://dl/mac-arm.dmg", UpdateCheckService.selectDownloadUrl(release, "Mac OS X", "aarch64"));
        assertEquals("https://dl/mac-x64.dmg", UpdateCheckService.selectDownloadUrl(release, "Mac OS X", "x86_64"));
        assertEquals("https://dl/linux.deb", UpdateCheckService.selectDownloadUrl(release, "Linux", "amd64"));

        CheckResult newer = UpdateCheckService.evaluate("1.0.0", release);
        assertEquals(Status.UPDATE_AVAILABLE, newer.status());
        CheckResult same = UpdateCheckService.evaluate("1.1.0", release);
        assertEquals(Status.UP_TO_DATE, same.status());
    }

    @Test
    void respects24HourStartupThrottle() {
        long now = 1_700_000_000_000L;
        assertFalse(UpdateCheckService.shouldAutoCheck(false, 0L, now));
        assertTrue(UpdateCheckService.shouldAutoCheck(true, 0L, now));
        assertFalse(UpdateCheckService.shouldAutoCheck(true, now - 1000L, now));
        assertTrue(UpdateCheckService.shouldAutoCheck(true, now - UpdateCheckService.AUTO_CHECK_INTERVAL_MS - 1L, now));
    }
}
