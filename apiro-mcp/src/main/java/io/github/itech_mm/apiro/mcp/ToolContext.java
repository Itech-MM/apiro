package io.github.itech_mm.apiro.mcp;

import io.github.itech_mm.apiro.mcp.license.EntitlementService;
import io.github.itech_mm.apiro.mcp.policy.PolicyContext;
import io.github.itech_mm.apiro.mcp.policy.PolicyEngine;
import io.github.itech_mm.apiro.repository.ProjectStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.workspace.ProjectRegistry;
import io.github.itech_mm.apiro.service.workspace.ProjectWorkspace;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public record ToolContext(
        ProjectWorkspace workspace,
        PolicyEngine policy,
        PolicyContext policyContext,
        Profile profile,
        String serverVersion,
        EntitlementService entitlements,
        String licenseSourceName) {

    public record OpenedProject(String name, Path file, ProjectStore.Opened opened, Redactor redactor) {
    }

    public Set<String> exposedProjects() {
        return policyContext.exposedProjects();
    }

    public List<ProjectRegistry.Entry> listExposedEntries() {
        return workspace.listProjects().stream()
                .filter(entry -> policyContext.isProjectExposed(entry.name()))
                .toList();
    }

    public OpenedProject openProject(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            throw new McpException(McpError.validation(
                    "Missing required parameter 'project'.",
                    "Call apiro_list_projects to see exposed project names."));
        }
        if (policyContext.exposedProjects().isEmpty()) {
            throw new McpException(McpError.policyDenied(
                    "No projects are exposed to this MCP server.",
                    "Restart the server with --project <name> to expose a project."));
        }
        if (!policyContext.isProjectExposed(projectName)) {
            throw new McpException(McpError.policyDenied(
                    "Project '" + projectName + "' is not exposed to this MCP server.",
                    "Call apiro_list_projects to see exposed projects, or restart with --project " + projectName + "."));
        }
        ProjectRegistry.Entry entry = workspace.registry().find(projectName)
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "Project '" + projectName + "' is not registered in the CLI workspace.",
                        "Run 'apiro add " + projectName + " <file.apiro.json>' or check apiro_list_projects.")));
        ProjectStore.Opened opened = workspace.openFile(entry.file());
        Redactor redactor = Redactor.fromProject(opened.project(), opened.state());
        return new OpenedProject(entry.name(), Path.of(entry.file()), opened, redactor);
    }
}
