package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.audit.AuditLog;
import io.github.itech_mm.apiro.mcp.license.DefaultEntitlementService;
import io.github.itech_mm.apiro.mcp.license.EntitlementResult;
import io.github.itech_mm.apiro.mcp.license.EntitlementService;
import io.github.itech_mm.apiro.mcp.license.Feature;
import io.github.itech_mm.apiro.mcp.license.LicenseLimits;
import io.github.itech_mm.apiro.mcp.license.UsageLedger;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.McpPolicyFile;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.PolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.UsageBudget;
import io.github.itech_mm.apiro.mcp.tools.CheckProjectTool;
import io.github.itech_mm.apiro.mcp.tools.CompareContractTool;
import io.github.itech_mm.apiro.mcp.tools.CompareRunsTool;
import io.github.itech_mm.apiro.mcp.tools.CoverageTool;
import io.github.itech_mm.apiro.mcp.tools.GetProposalTool;
import io.github.itech_mm.apiro.mcp.tools.ImportPreviewTool;
import io.github.itech_mm.apiro.mcp.tools.ListProposalsTool;
import io.github.itech_mm.apiro.mcp.tools.ProposeChangesTool;
import io.github.itech_mm.apiro.mcp.tools.SuggestScenariosTool;
import io.github.itech_mm.apiro.mcp.tools.SyncPreviewTool;
import io.github.itech_mm.apiro.mcp.tools.DiffResponsesTool;
import io.github.itech_mm.apiro.mcp.tools.DryRunRequestTool;
import io.github.itech_mm.apiro.mcp.tools.ExplainVariableTool;
import io.github.itech_mm.apiro.mcp.tools.ExportCurlTool;
import io.github.itech_mm.apiro.mcp.tools.GetHistoryTool;
import io.github.itech_mm.apiro.mcp.tools.GetRunReportTool;
import io.github.itech_mm.apiro.mcp.tools.GetStepDetailTool;
import io.github.itech_mm.apiro.mcp.tools.LicenseStatusTool;
import io.github.itech_mm.apiro.mcp.tools.ListEnvironmentsTool;
import io.github.itech_mm.apiro.mcp.tools.ListFoldersTool;
import io.github.itech_mm.apiro.mcp.tools.ListProjectsTool;
import io.github.itech_mm.apiro.mcp.tools.ListRequestsTool;
import io.github.itech_mm.apiro.mcp.tools.ListScenariosTool;
import io.github.itech_mm.apiro.mcp.tools.ListVariablesTool;
import io.github.itech_mm.apiro.mcp.tools.MockStartTool;
import io.github.itech_mm.apiro.mcp.tools.MockStatusTool;
import io.github.itech_mm.apiro.mcp.tools.MockStopTool;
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
        this(config, workspace, policy, entitlements, licenseSourceName, execution,
                new PolicyContext(
                        config.exposedProjects(),
                        config.allowUnsafe(),
                        config.allowedHosts(),
                        Map.of(),
                        config.outputBytes()));
    }

    public McpServer(
            McpServerConfig config,
            ProjectWorkspace workspace,
            PolicyEngine policy,
            EntitlementService entitlements,
            String licenseSourceName,
            ExecutionContext execution,
            PolicyContext policyContext) {
        this.config = config;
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
        EntitlementResult entitlement = entitlements.check(Feature.MCP_SERVER);
        LicenseLimits licenseLimits = entitlement.allowed() ? entitlement.limits() : LicenseLimits.legacyDefaults();
        if (entitlement.allowed() && licenseLimits.maxProjects() != null
                && config.exposedProjects().size() > licenseLimits.maxProjects()) {
            throw new IllegalArgumentException(
                    "License allows at most " + licenseLimits.maxProjects() + " exposed project(s), but "
                            + config.exposedProjects().size() + " requested.");
        }
        McpPolicyFile.LoadResult loadedPolicy = McpPolicyFile.load(home);
        McpPolicyFile policyFile = loadedPolicy.policy();
        McpPolicyFile.Limits limits = policyFile.limits();
        UsageBudget cliBudget = config.budget();
        boolean applyBudget = cliBudget != null && cliBudget.isPreset();
        long timeoutMillis = applyBudget
                ? Math.min(limits.effectiveTimeoutMillis(), cliBudget.timeoutSeconds() * 1000L)
                : limits.effectiveTimeoutMillis();
        int maxConcurrency = applyBudget
                ? Math.min(limits.effectiveMaxConcurrency(), cliBudget.maxConcurrentRuns())
                : limits.effectiveMaxConcurrency();
        int rateLimit = applyBudget
                ? Math.min(limits.effectiveRateLimit(), cliBudget.rateLimitPerMinute())
                : limits.effectiveRateLimit();
        int sendBudget = applyBudget
                ? Math.min(limits.effectiveSendBudget(), cliBudget.maxSendsPerSession())
                : limits.effectiveSendBudget();
        int baseOutputCap = config.outputBytes() <= 0 ? McpServerConfig.DEFAULT_OUTPUT_BYTES : config.outputBytes();
        int outputCap = applyBudget
                ? Math.min(baseOutputCap, cliBudget.outputBytes())
                : baseOutputCap;
        if (entitlement.allowed()) {
            timeoutMillis = LicenseLimits.clampMillis(timeoutMillis, licenseLimits.maxTimeoutSeconds());
            maxConcurrency = LicenseLimits.clamp(maxConcurrency, licenseLimits.maxConcurrentRuns());
            rateLimit = LicenseLimits.clamp(rateLimit, licenseLimits.maxRatePerMinute());
            sendBudget = LicenseLimits.clamp(sendBudget, licenseLimits.maxSendsPerSession());
            outputCap = LicenseLimits.clamp(outputCap, licenseLimits.maxOutputBytes());
        }
        int toolRateLimit = entitlement.allowed() && licenseLimits.maxToolCallsPerMinute() != null
                && licenseLimits.maxToolCallsPerMinute() > 0
                ? licenseLimits.maxToolCallsPerMinute()
                : ExecutionGuard.DEFAULT_TOOL_RATE_LIMIT_PER_MINUTE;
        boolean allowLiveUnsafeByLicense = !entitlement.allowed()
                || (licenseLimits.allowsLiveUnsafe() && entitlements.check(Feature.MCP_UNSAFE).allowed());
        boolean allowUnsafe = config.allowUnsafe() && allowLiveUnsafeByLicense;
        ExecutionGuard guard = new ExecutionGuard(
                timeoutMillis,
                maxConcurrency,
                rateLimit,
                sendBudget,
                System::currentTimeMillis,
                toolRateLimit);
        UsageLedger usageLedger = UsageLedger.at(home, entitlement.allowed() ? entitlement.licenseId() : "");
        ExecutionContext execution = new ExecutionContext(
                transport, guard, AuditLog.at(home), new MockServerManager(), usageLedger);
        PolicyContext basePolicy = policyFile.toPolicyContext(
                config.exposedProjects(), allowUnsafe, config.allowedHosts(), outputCap);
        boolean forceSuppress = (applyBudget && cliBudget.suppressBodies())
                || (entitlement.allowed() && licenseLimits.forcesSuppressBodies());
        boolean disallowAutoApply = entitlement.allowed()
                && (!licenseLimits.allowsAutoApply() || !entitlements.check(Feature.MCP_AUTO_APPLY).allowed());
        boolean disallowLiveUnsafe = entitlement.allowed() && !allowLiveUnsafeByLicense;
        boolean needsOverride = (forceSuppress && !basePolicy.globalSuppressBodies())
                || (disallowAutoApply && !basePolicy.autoApplyProjects().isEmpty())
                || (disallowLiveUnsafe && (basePolicy.allowUnsafe() || !basePolicy.environmentAllowUnsafe().isEmpty()));
        PolicyContext policyContext = needsOverride
                ? new PolicyContext(
                        basePolicy.exposedProjects(),
                        disallowLiveUnsafe ? false : basePolicy.allowUnsafe(),
                        basePolicy.allowedHosts(),
                        basePolicy.environmentAccess(),
                        basePolicy.outputBytes(),
                        disallowLiveUnsafe ? Map.of() : basePolicy.environmentAllowUnsafe(),
                        basePolicy.suppressBodiesProjects(),
                        basePolicy.globalSuppressBodies() || forceSuppress,
                        disallowAutoApply ? java.util.Set.of() : basePolicy.autoApplyProjects())
                : basePolicy;
        return new McpServer(config, workspace, new DefaultPolicyEngine(), entitlements,
                entitlements.tokenSourceName(), execution, policyContext);
    }

    public static List<McpTool> defaultTools() {
        return List.of(
                new OverviewTool(),
                new ListProjectsTool(),
                new LicenseStatusTool(),
                new ListRequestsTool(),
                new ShowRequestTool(),
                new ListFoldersTool(),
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
                new CompareRunsTool(),
                new MockStartTool(),
                new MockStatusTool(),
                new MockStopTool(),
                new CoverageTool(),
                new SuggestScenariosTool(),
                new ImportPreviewTool(),
                new SyncPreviewTool(),
                new ProposeChangesTool(),
                new ListProposalsTool(),
                new GetProposalTool());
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
