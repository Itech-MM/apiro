package io.github.itech_mm.apiro.mcp.policy;

import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.model.HttpMethod;
import java.util.Set;

public final class DefaultPolicyEngine implements PolicyEngine {

    private static final Set<HttpMethod> SAFE_METHODS = Set.of(
            HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS);

    @Override
    public Decision check(ToolCall call, PolicyContext context) {
        return checkExecute(call, context, false, null, null);
    }

    public Decision checkExecute(ToolCall call, PolicyContext context, boolean isMock, String environmentBaseHost) {
        return checkExecute(call, context, isMock, environmentBaseHost, null);
    }

    public Decision checkExecute(
            ToolCall call,
            PolicyContext context,
            boolean isMock,
            String environmentBaseHost,
            io.github.itech_mm.apiro.model.EnvironmentAccess projectDeclaredAccess) {
        if (call.level() == Level.ORIENT) {
            return Decision.allow();
        }
        if (call.project() != null && !call.project().isBlank()) {
            if (context.exposedProjects().isEmpty()) {
                return Decision.deny(
                        "POLICY_DENIED",
                        "No projects are exposed to this MCP server.",
                        "Restart the server with --project <name> to expose a project.");
            }
            if (!context.isProjectExposed(call.project())) {
                return Decision.deny(
                        "POLICY_DENIED",
                        "Project '" + call.project() + "' is not exposed to this MCP server.",
                        "Call apiro_list_projects to see exposed projects, or restart with --project " + call.project() + ".");
            }
        }
        if (call.environment() != null && !call.environment().isBlank() && call.project() != null) {
            EnvironmentAccess access = context.accessFor(call.project(), call.environment(), isMock, projectDeclaredAccess);
            if (access == EnvironmentAccess.NONE) {
                return Decision.deny(
                        "POLICY_DENIED",
                        "Environment '" + call.environment() + "' is blocked by policy.",
                        "Choose a different environment or ask the user to update MCP policy.");
            }
            if (call.level() == Level.EXECUTE && access != EnvironmentAccess.EXECUTE) {
                return Decision.deny(
                        "POLICY_DENIED",
                        "Environment '" + call.environment() + "' is read-only.",
                        "Use a dev or mock environment, or ask the user to change environment access.");
            }
        }
        boolean unsafeAllowed = context.allowUnsafeFor(call.project(), call.environment());
        if (call.level() == Level.EXECUTE && call.method() != null && !SAFE_METHODS.contains(call.method())
                && !unsafeAllowed) {
            return Decision.deny(
                    "POLICY_DENIED",
                    "HTTP method " + call.method().name() + " is blocked by default.",
                    "Ask the user to restart the MCP server with --allow-unsafe or allow it for this environment in mcp-policy.json.");
        }
        if (call.host() != null && !call.host().isBlank() && !context.isHostAllowed(call.host(), environmentBaseHost)) {
            return Decision.deny(
                    "POLICY_DENIED",
                    "Host '" + call.host() + "' is not in the allowed host list.",
                    "Ask the user to pass --allow-host " + call.host() + " when starting the MCP server.");
        }
        return Decision.allow();
    }

    public static boolean isSafeMethod(HttpMethod method) {
        return method == null || SAFE_METHODS.contains(method);
    }
}
