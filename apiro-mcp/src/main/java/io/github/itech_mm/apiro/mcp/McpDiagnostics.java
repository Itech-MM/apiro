package io.github.itech_mm.apiro.mcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Diagnostics runner powering `apiro mcp doctor`. Never includes raw license tokens or secrets.
 */
public final class McpDiagnostics {

    public record Check(String name, String status, String message, String hint) {
        public boolean ok() {
            return !"ERROR".equals(status);
        }
    }

    public record Report(
            boolean ok,
            long startupMillis,
            String version,
            String profile,
            String policyFile,
            String auditFile,
            int auditEntries,
            String licenseState,
            List<Check> checks) {
    }

    private McpDiagnostics() {
    }

    public static Report run(McpServerConfig config) {
        List<Check> checks = new ArrayList<>();
        long startNanos = System.nanoTime();
        McpServer server = McpServer.create(config);
        long startupMillis = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);

        checks.add(new Check(
                "startup",
                startupMillis > 4000 ? "WARN" : "OK",
                "Server initialized in " + startupMillis + " ms.",
                startupMillis > 4000 ? "Cold JVM start is slow; consider lazy loading or fewer exposed projects." : ""));

        // Check stdout cleanliness by running discover + tools/list in-process
        String probe = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"server/discover\",\"params\":{}}\n"
                + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}\n";
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        server.serveStdio(
                new ByteArrayInputStream(probe.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));
        String stdoutText = outBytes.toString(StandardCharsets.UTF_8).strip();
        boolean stdoutClean = true;
        int lineCount = 0;
        if (stdoutText.isEmpty()) {
            stdoutClean = false;
        } else {
            for (String line : stdoutText.split("\n")) {
                lineCount++;
                try {
                    JsonObject obj = JsonParser.parseString(line).getAsJsonObject();
                    if (!"2.0".equals(obj.get("jsonrpc").getAsString())) {
                        stdoutClean = false;
                    }
                } catch (RuntimeException error) {
                    stdoutClean = false;
                }
            }
        }
        checks.add(new Check(
                "stdout",
                stdoutClean && lineCount == 2 ? "OK" : "ERROR",
                stdoutClean ? "Verified " + lineCount + " JSON-RPC frames with no noise on stdout."
                        : "Unexpected non-JSON-RPC output detected on stdout.",
                stdoutClean ? "" : "Ensure logging and banners go to stderr only."));

        // License check (masked; never emits token value)
        EntitlementResult license = server.context().entitlements().check(Feature.MCP_SERVER);
        String licenseState = license.allowed() ? "ACTIVE" : license.reason().name();
        String licenseDetail = licenseState
                + (license.tier().isBlank() ? "" : " (tier: " + license.tier() + ")")
                + (license.expiresAt() == null ? "" : ", expires " + license.expiresAt())
                + " [source: " + server.context().licenseSourceName() + "]";
        checks.add(new Check(
                "license",
                license.allowed() ? (license.inGracePeriod() ? "WARN" : "OK") : "WARN",
                licenseDetail,
                license.allowed() ? (license.inGracePeriod() ? "Renew soon before grace days expire." : "")
                        : "Set APIRO_LICENSE_TOKEN or pass --license-file <path>."));

        // Exposed projects check
        ProjectRegistry registry = server.context().workspace().registry();
        if (config.exposedProjects().isEmpty()) {
            checks.add(new Check(
                    "projects",
                    "WARN",
                    "No projects exposed (default safe mode).",
                    "Pass --project <name> when launching 'apiro mcp serve'."));
        } else {
            List<String> missing = new ArrayList<>();
            for (String name : config.exposedProjects()) {
                if (registry.find(name).isEmpty()) {
                    missing.add(name);
                }
            }
            if (missing.isEmpty()) {
                checks.add(new Check(
                        "projects",
                        "OK",
                        "All " + config.exposedProjects().size() + " exposed project(s) registered.",
                        ""));
            } else {
                checks.add(new Check(
                        "projects",
                        "ERROR",
                        "Unregistered project(s): " + String.join(", ", missing),
                        "Register them with 'apiro add <name> <file>' or check --project names."));
            }
        }

        // Local policy file check
        Path home = registry.home();
        McpPolicyFile.LoadResult policyLoad = McpPolicyFile.load(home);
        if (!policyLoad.exists()) {
            checks.add(new Check(
                    "policy",
                    "OK",
                    "No local mcp-policy.json found (using built-in safe defaults).",
                    "Optional: create " + policyLoad.file() + " to tighten limits or environment access."));
        } else if (policyLoad.ok()) {
            checks.add(new Check(
                    "policy",
                    "OK",
                    "Loaded " + policyLoad.file() + " (" + policyLoad.policy().projects().size() + " project override(s)).",
                    ""));
        } else {
            checks.add(new Check(
                    "policy",
                    "ERROR",
                    "Invalid mcp-policy.json at " + policyLoad.file() + ": " + policyLoad.error(),
                    "Fix JSON syntax or remove invalid access values (none, read, execute)."));
        }

        // Audit log check
        AuditLog audit = AuditLog.at(home);
        int auditCount = audit.readAll().size();
        checks.add(new Check(
                "audit",
                "OK",
                auditCount + " audit entry(s) at " + audit.file() + ".",
                ""));

        boolean ok = checks.stream().allMatch(Check::ok);
        return new Report(
                ok,
                startupMillis,
                config.serverVersion(),
                config.profile().name().toLowerCase(),
                policyLoad.file() == null ? "" : policyLoad.file().toString(),
                audit.file() == null ? "" : audit.file().toString(),
                auditCount,
                licenseState,
                List.copyOf(checks));
    }
}
