package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.EntitlementService;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.PolicyEngine;
import io.github.itech_mm.apiro.mcp.tools.CheckProjectTool;
import io.github.itech_mm.apiro.mcp.tools.CompareContractTool;
import io.github.itech_mm.apiro.mcp.tools.CompareRunsTool;
import io.github.itech_mm.apiro.mcp.tools.DiffResponsesTool;
import io.github.itech_mm.apiro.mcp.tools.DryRunRequestTool;
import io.github.itech_mm.apiro.mcp.tools.ExplainVariableTool;
import io.github.itech_mm.apiro.mcp.tools.ExportCurlTool;
import io.github.itech_mm.apiro.mcp.tools.GetHistoryTool;
import io.github.itech_mm.apiro.mcp.tools.GetRunReportTool;
import io.github.itech_mm.apiro.mcp.tools.GetStepDetailTool;
import io.github.itech_mm.apiro.mcp.tools.LicenseStatusTool;
import io.github.itech_mm.apiro.mcp.tools.ListEnvironmentsTool;
import io.github.itech_mm.apiro.mcp.tools.ListProjectsTool;
import io.github.itech_mm.apiro.mcp.tools.ListRequestsTool;
import io.github.itech_mm.apiro.mcp.tools.ListScenariosTool;
import io.github.itech_mm.apiro.mcp.tools.ListVariablesTool;
import io.github.itech_mm.apiro.mcp.tools.OverviewTool;
import io.github.itech_mm.apiro.mcp.tools.RunScenarioTool;
import io.github.itech_mm.apiro.mcp.tools.RunSuiteTool;
import io.github.itech_mm.apiro.mcp.tools.SendRequestTool;
import io.github.itech_mm.apiro.mcp.tools.ShowRequestTool;
import io.github.itech_mm.apiro.mcp.tools.ShowScenarioTool;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public final class McpServer {

    public static final int EXIT_LICENSE_ERROR = 4;

    private final McpServerConfig config;
    private final ToolRegistry registry;
    private final ToolContext context;
    private final StdioMcpHost host;

    public McpServer(
            McpServerConfig config,
            ProjectWorkspace workspace,
            PolicyEngine policy,
            EntitlementService entitlements,
            String licenseSourceName) {
        this(config, workspace, policy, entitlements, licenseSourceName,
                ExecutionContext.defaults(AuditLog.at(workspace == null ? null : workspace.registry().home())));
    }

    public McpServer(
            McpServerConfig config,
            ProjectWorkspace workspace,
            PolicyEngine policy,
            EntitlementService entitlements,
            String licenseSourceName,
            ExecutionContext execution) {
        this.config = config;
        PolicyContext policyContext = new PolicyContext(
                config.exposedProjects(),
                config.allowUnsafe(),
                config.allowedHosts(),
                Map.of(),
                config.outputBytes());
        String sourceLabel = licenseSourceName == null || licenseSourceName.isBlank() ? "none" : licenseSourceName;
        this.registry = new ToolRegistry(defaultTools(), config.profile(), entitlements);
        this.context = new ToolContext(
                workspace, policy, policyContext, config.profile(), config.serverVersion(), entitlements,
                sourceLabel, execution, null, null);
        this.host = new StdioMcpHost(registry, context);
    }

    public static McpServer create(McpServerConfig config) {
        return create(config, null);
    }

    public static McpServer create(McpServerConfig config, RequestTransport transport) {
        ProjectWorkspace workspace = config.workspaceHome() == null
                ? ProjectWorkspace.standard()
                : ProjectWorkspace.at(config.workspaceHome());
        Path home = workspace.registry().home();
        DefaultEntitlementService entitlements = DefaultEntitlementService.standard(home, config.licenseFile());
        ExecutionContext execution = new ExecutionContext(transport, new ExecutionGuard(), AuditLog.at(home));
        return new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements,
                entitlements.tokenSourceName(), execution);
    }

    public static List<McpTool> defaultTools() {
        return List.of(
                new OverviewTool(),
                new ListProjectsTool(),
                new LicenseStatusTool(),
                new ListRequestsTool(),
                new ShowRequestTool(),
                new ListScenariosTool(),
                new ShowScenarioTool(),
                new ListEnvironmentsTool(),
                new ListVariablesTool(),
                new CheckProjectTool(),
                new ExplainVariableTool(),
                new DryRunRequestTool(),
                new GetHistoryTool(),
                new DiffResponsesTool(),
                new GetRunReportTool(),
                new GetStepDetailTool(),
                new ExportCurlTool(),
                new CompareContractTool(),
                new SendRequestTool(),
                new RunScenarioTool(),
                new RunSuiteTool(),
                new CompareRunsTool());
    }

    public McpServerConfig config() {
        return config;
    }

    public ToolRegistry registry() {
        return registry;
    }

    public ToolContext context() {
        return context;
    }

    public StdioMcpHost host() {
        return host;
    }

    public void serveStdio(InputStream in, PrintStream out, PrintStream err) {
        host.serve(in, out, err);
    }
}
