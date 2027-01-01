package io.github.itech_mm.apiro.ui.settings;

import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.LocalLicenseManager;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class McpLicenseAccess {

    public record Status(
            EntitlementResult result,
            String source,
            boolean envSet,
            boolean localFileExists,
            String fingerprint,
            boolean autoApplyFeatureAllowed) {

        public Status(
                EntitlementResult result,
                String source,
                boolean envSet,
                boolean localFileExists,
                String fingerprint) {
            this(result, source, envSet, localFileExists, fingerprint,
                    result != null && result.allowed() && result.limits().allowsAutoApply());
        }

        public boolean unlocked() {
            return result != null && result.allowed();
        }

        public boolean autoApplyAllowed() {
            return unlocked() && result.limits().allowsAutoApply() && autoApplyFeatureAllowed;
        }
    }

    private McpLicenseAccess() {
    }

    public static Path home() {
        return ProjectRegistry.standard().home();
    }

    public static boolean isEnvSet() {
        return LocalLicenseManager.isEnvSet();
    }

    public static String deviceFingerprint() {
        return LocalLicenseManager.deviceId();
    }

    public static String stateSignature() {
        return LocalLicenseManager.stateSignature(home());
    }

    public static boolean isUnlocked() {
        return check().allowed();
    }

    public static EntitlementResult check() {
        return LocalLicenseManager.check(home());
    }

    public static Status status() {
        Path workspaceHome = home();
        Path file = LocalLicenseManager.tokenFile(workspaceHome);
        DefaultEntitlementService service = DefaultEntitlementService.standard(workspaceHome, null);
        EntitlementResult result = service.check(Feature.MCP_SERVER);
        boolean autoApplyFeatureAllowed = result.allowed() && service.check(Feature.MCP_AUTO_APPLY).allowed();
        return new Status(
                result,
                service.tokenSourceName(),
                LocalLicenseManager.isEnvSet(),
                file != null && Files.isRegularFile(file),
                LocalLicenseManager.deviceId(),
                autoApplyFeatureAllowed);
    }

    public static EntitlementResult verify(String rawToken) {
        return LocalLicenseManager.verifyRaw(home(), rawToken);
    }

    public static EntitlementResult verifyAndSave(String rawToken) throws IOException {
        return LocalLicenseManager.activateRaw(home(), rawToken);
    }

    public static void clearLocalToken() throws IOException {
        LocalLicenseManager.signOut(home());
    }

    public static String friendlyMessage(EntitlementResult result) {
        return LocalLicenseManager.friendlyMessage(result);
    }
}
