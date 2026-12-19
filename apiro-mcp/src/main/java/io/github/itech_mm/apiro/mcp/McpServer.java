package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.PolicyEngine;
import io.github.itech_mm.apiro.mcp.tools.ListEnvironmentsTool;
import io.github.itech_mm.apiro.mcp.tools.ListProjectsTool;
import io.github.itech_mm.apiro.mcp.tools.ListRequestsTool;
import io.github.itech_mm.apiro.mcp.tools.ListScenariosTool;
import io.github.itech_mm.apiro.mcp.tools.ListVariablesTool;
import io.github.itech_mm.apiro.mcp.tools.OverviewTool;
import io.github.itech_mm.apiro.mcp.tools.ShowRequestTool;
import io.github.itech_mm.apiro.mcp.tools.ShowScenarioTool;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.Map;

public final class McpServer {

    private final McpServerConfig config;
    private final ToolRegistry registry;
    private final ToolContext context;
    private final StdioMcpHost host;

    public McpServer(McpServerConfig config, ProjectWorkspace workspace, PolicyEngine policy) {
        this.config = config;
        PolicyContext policyContext = new PolicyContext(
                config.exposedProjects(),
                config.allowUnsafe(),
                config.allowedHosts(),
                Map.of(),
                config.outputBytes());
        this.registry = new ToolRegistry(defaultTools(), config.profile());
        this.context = new ToolContext(workspace, policy, policyContext, config.profile(), config.serverVersion());
        this.host = new StdioMcpHost(registry, context);
    }

    public static McpServer create(McpServerConfig config) {
        ProjectWorkspace workspace = config.workspaceHome() == null
                ? ProjectWorkspace.standard()
                : ProjectWorkspace.at(config.workspaceHome());
        return new McpServer(config, workspace, new DefaultPolicyEngine());
    }

    public static List<McpTool> defaultTools() {
        return List.of(
                new OverviewTool(),
                new ListProjectsTool(),
                new ListRequestsTool(),
                new ShowRequestTool(),
                new ListScenariosTool(),
                new ShowScenarioTool(),
                new ListEnvironmentsTool(),
                new ListVariablesTool());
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
