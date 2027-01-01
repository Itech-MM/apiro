package io.github.itech_mm.apiro.service.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliDetectorTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesFirstLineOfVersionOutput() {
        assertEquals("apiro 1.1.0", CliDetector.parseVersionOutput("  apiro 1.1.0\nextra line  "));
        assertEquals("", CliDetector.parseVersionOutput(null));
        assertEquals("", CliDetector.parseVersionOutput("   \n  "));
    }

    @Test
    void findsExecutableOnPathAndReturnsNullWhenAbsent() throws Exception {
        Path bin = Files.createDirectory(tempDir.resolve("bin"));
        Path empty = Files.createDirectory(tempDir.resolve("empty"));
        assertNull(CliDetector.findExecutable(empty.toString(), tempDir.toString(), null, null, true));

        Path winExe = Files.writeString(bin.resolve("apiro.exe"), "stub");
        assertEquals(winExe.toAbsolutePath().normalize(),
                CliDetector.findExecutable(bin.toString(), tempDir.toString(), null, null, true));
    }

    @Test
    void skipsWindowsDesktopInstallDirectoriesAndUsesManagedCli() throws Exception {
        Path localAppData = tempDir.resolve("LocalAppData");
        Path programFiles = tempDir.resolve("ProgramFiles");
        Path desktopDir = Files.createDirectories(localAppData.resolve("Apiro"));
        Path programsDesktopDir = Files.createDirectories(localAppData.resolve("Programs").resolve("Apiro"));
        Path pfDesktopDir = Files.createDirectories(programFiles.resolve("Apiro"));
        Files.writeString(desktopDir.resolve("apiro.exe"), "desktop");
        Files.writeString(programsDesktopDir.resolve("apiro.exe"), "desktop");
        Files.writeString(pfDesktopDir.resolve("apiro.exe"), "desktop");

        assertNull(CliDetector.findExecutable(
                "", tempDir.toString(), localAppData.toString(), programFiles.toString(), true, null));

        Path cliDir = Files.createDirectories(localAppData.resolve("Apiro").resolve("cli").resolve("current"));
        Path cliAppDir = Files.createDirectories(cliDir.resolve("app"));
        Files.writeString(cliAppDir.resolve("apiro.cfg"), "app.mainclass=io.github.itech_mm.apiro.cli.ApiroCli\n");
        Path cliExe = Files.writeString(cliDir.resolve("apiro.exe"), "cli");

        assertEquals(cliExe.toAbsolutePath().normalize(),
                CliDetector.findExecutable(
                        "", tempDir.toString(), localAppData.toString(), programFiles.toString(), true, null));
    }

    @Test
    void skipsDesktopBinaryOnPathAndFallsThroughToCli() throws Exception {
        Path desktopDir = Files.createDirectories(tempDir.resolve("desktop"));
        Path desktopAppDir = Files.createDirectories(desktopDir.resolve("app"));
        Files.writeString(desktopAppDir.resolve("Apiro.cfg"),
                "app.mainclass=io.github.itech_mm.apiro.AppLauncher\napp.classpath=$APPDIR/apiro-desktop-1.2.0.jar\n");
        Files.writeString(desktopDir.resolve("apiro.exe"), "desktop");

        Path cliDir = Files.createDirectories(tempDir.resolve("cli"));
        Path cliAppDir = Files.createDirectories(cliDir.resolve("app"));
        Files.writeString(cliAppDir.resolve("apiro.cfg"),
                "app.mainclass=io.github.itech_mm.apiro.cli.ApiroCli\n");
        Path cliExe = Files.writeString(cliDir.resolve("apiro.exe"), "cli");

        String pathEnv = desktopDir + File.pathSeparator + cliDir;
        assertEquals(cliExe.toAbsolutePath().normalize(),
                CliDetector.findExecutable(pathEnv, tempDir.toString(), null, null, true, null));
    }

    @Test
    void skipsRunningDesktopExecutableOnPath() throws Exception {
        Path desktopDir = Files.createDirectories(tempDir.resolve("running"));
        Path currentExe = Files.writeString(desktopDir.resolve("apiro.exe"), "desktop");
        assertNull(CliDetector.findExecutable(
                desktopDir.toString(), tempDir.toString(), null, null, true, currentExe));
    }

    @Test
    void skipsMacOsDesktopBundleOnPath() throws Exception {
        Path macOsDir = Files.createDirectories(tempDir.resolve("Apiro.app").resolve("Contents").resolve("MacOS"));
        Path appDir = Files.createDirectories(tempDir.resolve("Apiro.app").resolve("Contents").resolve("app"));
        Files.writeString(appDir.resolve("Apiro.cfg"),
                "app.mainclass=io.github.itech_mm.apiro.AppLauncher\n");
        Path bundleBin = Files.writeString(macOsDir.resolve("apiro"), "desktop");
        bundleBin.toFile().setExecutable(true);

        assertNull(CliDetector.findExecutable(
                macOsDir.toString(), tempDir.toString(), null, null, false, null));
    }

    @Test
    void parsesVersionFromHelpBannerIncludingAnsiCodes() {
        String plainBanner = " :: Apiro CLI ::             (v1.2.0-rc.1)\nUsage: apiro <command>\n";
        assertEquals("1.2.0-rc.1", CliDetector.parseHelpVersion(plainBanner));

        String ansiBanner = "\u001B[32m :: Apiro CLI :: \u001B[39m    \u001B[2m (v1.2.0)\u001B[0;39m\nUsage: apiro\n";
        assertEquals("1.2.0", CliDetector.parseHelpVersion(ansiBanner));

        assertEquals("", CliDetector.parseHelpVersion("Usage: some other tool\n"));
        assertEquals("", CliDetector.parseHelpVersion(""));
        assertEquals("", CliDetector.parseHelpVersion(null));
    }
}
