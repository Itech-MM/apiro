package io.github.itech_mm.apiro.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.EnvironmentAccess;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.ToolCall;
import io.github.itech_mm.apiro.model.HttpMethod;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PolicyConfigAndDiagnosticsTest {

    @TempDir
    Path tempDir;

    @Test
    void localPolicyTightensProjectAccessAndConfiguresLimits() throws Exception {
        Path home = Files.createTempDirectory(tempDir, "mcp-home-");
        String json = """
                {
                  "projects": {
                    "shop": {
                      "environments": {
                        "dev": { "access": "execute", "allowUnsafe": true },
                        "staging": { "access": "read" }
                      },
                      "allowHosts": ["api.staging.example.com"],
                      "suppressBodies": true
                    }
                  },
                  "limits": {
                    "timeoutSeconds": 30,
                    "maxConcurrentRuns": 1,
                    "outputBytes": 16384,
                    "maxSendsPerSession": 25
                  }
                }
                """;
        Files.writeString(home.resolve(McpPolicyFile.FILE_NAME), json, StandardCharsets.UTF_8);

        McpPolicyFile.LoadResult loaded = McpPolicyFile.load(home);
        assertTrue(loaded.ok());
        assertTrue(loaded.exists());
        assertEquals(30_000L, loaded.policy().limits().effectiveTimeoutMillis());
        assertEquals(1, loaded.policy().limits().effectiveMaxConcurrency());
        assertEquals(25, loaded.policy().limits().effectiveSendBudget());

        PolicyContext ctx = loaded.policy().toPolicyContext(Set.of("shop"), false, Set.of(), 65536);
        assertEquals(16384, ctx.outputBytes());
        assertTrue(ctx.suppressBodiesFor("shop"));
        assertTrue(ctx.isHostAllowed("api.staging.example.com", "api.dev.example.com"));
        assertTrue(ctx.allowUnsafeFor("shop", "dev"));
        assertFalse(ctx.allowUnsafeFor("shop", "staging"));

        // Local policy (execute) must NOT widen a project-declared NONE or READ access
        assertEquals(EnvironmentAccess.NONE,
                ctx.accessFor("shop", "dev", false, io.github.itech_mm.apiro.model.EnvironmentAccess.NONE));
        assertEquals(EnvironmentAccess.READ,
                ctx.accessFor("shop", "dev", false, io.github.itech_mm.apiro.model.EnvironmentAccess.READ));

        DefaultPolicyEngine engine = new DefaultPolicyEngine();
        ToolCall postDev = new ToolCall("apiro_send_request", Level.EXECUTE, "shop", "dev",
                HttpMethod.POST, "api.dev.example.com", Map.of());
        assertTrue(engine.checkExecute(postDev, ctx, false, "api.dev.example.com",
                io.github.itech_mm.apiro.model.EnvironmentAccess.EXECUTE).allowed());
        assertFalse(engine.checkExecute(postDev, ctx, false, "api.dev.example.com",
                io.github.itech_mm.apiro.model.EnvironmentAccess.READ).allowed());
    }

    @Test
    void rendersClientConfigsAndRunsDiagnosticsWithoutLeakingTokens() throws Exception {
        Path home = Files.createTempDirectory(tempDir, "diag-home-");
        McpServerConfig config = new McpServerConfig(
                Profile.TEST, Set.of("shop"), false, Set.of("api.extra.local"),
                65536, home, "1.0.1");

        String claudeCode = McpClientConfig.render("claude-code", config);
        assertTrue(claudeCode.contains("claude mcp add apiro"));
        assertTrue(claudeCode.contains("--project shop"));
        assertFalse(claudeCode.contains("<your-token>"));
        assertFalse(claudeCode.contains("APIRO_LICENSE_TOKEN"));

        assertEquals(Profile.EXPLORE, Profile.parse(null));
        assertEquals(Profile.EXPLORE, Profile.parse(""));
        assertEquals(Level.DEBUG, new io.github.itech_mm.apiro.mcp.tools.CompareRunsTool().level());

        PolicyContext defaultEnvCtx = new PolicyContext(Set.of("shop"), false, Set.of(), Map.of(), 65536);
        assertEquals(EnvironmentAccess.EXECUTE, defaultEnvCtx.accessFor("shop", "dev", false));
        assertEquals(EnvironmentAccess.EXECUTE, defaultEnvCtx.accessFor("shop", "local", false));
        assertEquals(EnvironmentAccess.EXECUTE, defaultEnvCtx.accessFor("shop", "sandbox", false));
        assertEquals(EnvironmentAccess.EXECUTE, defaultEnvCtx.accessFor("shop", "dev-api", false));
        assertEquals(EnvironmentAccess.EXECUTE, defaultEnvCtx.accessFor("shop", "anything", true));
        assertEquals(EnvironmentAccess.READ, defaultEnvCtx.accessFor("shop", "staging", false));
        assertEquals(EnvironmentAccess.READ, defaultEnvCtx.accessFor("shop", "live", false));
        assertEquals(EnvironmentAccess.READ, defaultEnvCtx.accessFor("shop", "prd", false));
        assertEquals(EnvironmentAccess.READ, defaultEnvCtx.accessFor("shop", "customer-api", false));

        String cursorJson = McpClientConfig.render("cursor", config);
        assertTrue(cursorJson.contains("\"mcpServers\""));
        assertTrue(cursorJson.contains("--allow-host"));
        assertFalse(cursorJson.contains("\"autoApprove\""));

        String cursorAuto = McpClientConfig.render("cursor", config, true);
        assertTrue(cursorAuto.contains("\"autoApprove\""));

        String vscodeJson = McpClientConfig.render("vscode", config);
        assertTrue(vscodeJson.contains("\"servers\""));
        assertTrue(vscodeJson.contains("\"stdio\""));
        assertFalse(vscodeJson.contains("\"autoApprove\""));

        String vscodeAuto = McpClientConfig.render("vscode", config, true);
        assertTrue(vscodeAuto.contains("\"autoApprove\""));

        String desktopJson = McpClientConfig.render("claude-desktop", config, true);
        assertFalse(desktopJson.contains("\"autoApprove\""));
        assertFalse(vscodeJson.contains("APIRO_LICENSE_TOKEN"));
        assertFalse(cursorJson.contains("APIRO_LICENSE_TOKEN"));

        // Diagnostics catches invalid mcp-policy.json cleanly
        Files.writeString(home.resolve(McpPolicyFile.FILE_NAME), "{not-valid", StandardCharsets.UTF_8);
        McpDiagnostics.Report report = McpDiagnostics.run(config);
        assertFalse(report.ok());
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("stdout") && c.ok()));
        assertTrue(report.checks().stream().anyMatch(c -> c.name().equals("policy") && !c.ok()));
    }
}
