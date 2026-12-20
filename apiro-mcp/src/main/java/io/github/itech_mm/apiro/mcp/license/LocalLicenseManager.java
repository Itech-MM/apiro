package io.github.itech_mm.apiro.mcp.license;

import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Shared local license helper used by both Desktop and CLI so activation,
 * status messages, and sign-out stay identical everywhere.
 */
public final class LocalLicenseManager {

    public static final String LICENSE_EXTENSION = ".fxs";

    private LocalLicenseManager() {
    }

    public static Path tokenFile(Path workspaceHome) {
        return workspaceHome == null ? null : workspaceHome.resolve(DefaultEntitlementService.LOCAL_TOKEN_FILE);
    }

    public static boolean isEnvSet() {
        String value = System.getenv(EnvTokenSource.ENV_VAR);
        return value != null && !value.isBlank();
    }

    public static String deviceId() {
        return new SystemDeviceFingerprint().current();
    }

    public static boolean isFxsFile(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(LICENSE_EXTENSION);
    }

    public static EntitlementResult check(Path workspaceHome) {
        return DefaultEntitlementService.standard(workspaceHome, null).check(Feature.MCP_SERVER);
    }

    public static EntitlementResult verifyRaw(Path workspaceHome, String rawToken) {
        String trimmed = rawToken == null ? "" : rawToken.trim();
        if (trimmed.isEmpty()) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.MISSING,
                    "",
                    null,
                    "Choose a .fxs license file to continue.");
        }
        LicenseTokenSource candidate = new LicenseTokenSource() {
            @Override
            public Optional<String> read() {
                return Optional.of(trimmed);
            }

            @Override
            public String sourceName() {
                return "input";
            }
        };
        boolean allowAnyFingerprint = Boolean.parseBoolean(System.getenv(LicenseRules.ALLOW_ANY_FINGERPRINT_ENV));
        DefaultEntitlementService verifier = new DefaultEntitlementService(
                new ChainedTokenSource(List.of(candidate)),
                Rs256TokenVerifier.withEmbeddedKeys(allowAnyFingerprint, new SystemDeviceFingerprint()),
                new ClockGuard(workspaceHome, Rs256TokenVerifier.DEFAULT_CLOCK_SKEW),
                Clock.systemUTC(),
                Rs256TokenVerifier.DEFAULT_CLOCK_SKEW);
        return verifier.check(Feature.MCP_SERVER);
    }

    public static EntitlementResult activateRaw(Path workspaceHome, String rawToken) throws IOException {
        String trimmed = rawToken == null ? "" : rawToken.trim();
        EntitlementResult result = verifyRaw(workspaceHome, trimmed);
        if (result.allowed()) {
            Path file = tokenFile(workspaceHome);
            if (file == null) {
                throw new IOException("Workspace home is not available.");
            }
            AtomicFiles.write(file, trimmed + "\n");
        }
        return result;
    }

    public static EntitlementResult activateFile(Path workspaceHome, Path licenseFile) throws IOException {
        String raw = Files.readString(licenseFile, StandardCharsets.UTF_8).trim();
        if (raw.isEmpty()) {
            return new EntitlementResult(
                    false,
                    EntitlementResult.Reason.MISSING,
                    "",
                    null,
                    "Selected license file is empty.");
        }
        return activateRaw(workspaceHome, raw);
    }

    public static void signOut(Path workspaceHome) throws IOException {
        Path file = tokenFile(workspaceHome);
        if (file != null) {
            Files.deleteIfExists(file);
        }
    }

    /**
     * Lightweight change fingerprint checked on window focus so Desktop picks up
     * CLI activation or sign-out with zero idle CPU and zero background threads.
     */
    public static String stateSignature(Path workspaceHome) {
        String env = System.getenv(EnvTokenSource.ENV_VAR);
        String envFlag = (env == null || env.isBlank()) ? "0" : ("1:" + env.trim().hashCode());
        Path file = tokenFile(workspaceHome);
        if (file == null) {
            return envFlag + "|none";
        }
        try {
            if (!Files.isRegularFile(file)) {
                return envFlag + "|absent";
            }
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            return envFlag + "|present|" + attrs.lastModifiedTime().toMillis() + "|" + attrs.size();
        } catch (IOException error) {
            return envFlag + "|err";
        }
    }

    public static String friendlyMessage(EntitlementResult result) {
        if (result == null) {
            return "This license file is not valid for this device or product.";
        }
        return switch (result.reason()) {
            case OK -> "License is active.";
            case MISSING -> "No active license found.";
            case EXPIRED -> "This license has expired. Request a new .fxs file from us.";
            case NOT_ENTITLED -> "This license does not include MCP access.";
            case CLOCK -> "Please check your device date and time and try again.";
            case UNREACHABLE -> "Unable to check license right now. Please try again.";
            case INVALID -> "This license file is not valid for this device or product.";
        };
    }
}
