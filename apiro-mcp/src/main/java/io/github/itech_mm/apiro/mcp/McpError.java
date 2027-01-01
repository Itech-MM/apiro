package io.github.itech_mm.apiro.mcp;

public record McpError(String code, String message, String hint) {

    public static McpError licenseRequired(String message, String hint) {
        return new McpError("LICENSE_REQUIRED", message, hint);
    }

    public static McpError licenseExpired(String message, String hint) {
        return new McpError("LICENSE_EXPIRED", message, hint);
    }

    public static McpError policyDenied(String message, String hint) {
        return new McpError("POLICY_DENIED", message, hint);
    }

    public static McpError notFound(String message, String hint) {
        return new McpError("NOT_FOUND", message, hint);
    }

    public static McpError ambiguous(String message, String hint) {
        return new McpError("AMBIGUOUS", message, hint);
    }

    public static McpError validation(String message, String hint) {
        return new McpError("VALIDATION", message, hint);
    }

    public static McpError secretRequired(String message, String hint) {
        return new McpError("SECRET_REQUIRED", message, hint);
    }

    public static McpError tooLarge(String message, String hint) {
        return new McpError("TOO_LARGE", message, hint);
    }

    public static McpError rateLimited(String message, String hint) {
        return new McpError("RATE_LIMITED", message, hint);
    }

    public static McpError quotaExceeded(String message, String hint) {
        return new McpError("QUOTA_EXCEEDED", message, hint);
    }

    public static McpError cancelled(String message, String hint) {
        return new McpError("CANCELLED", message, hint);
    }

    public static McpError timeout(String message, String hint) {
        return new McpError("TIMEOUT", message, hint);
    }

    public static McpError sendFailed(String message, String hint) {
        return new McpError("SEND_FAILED", message, hint);
    }

    public static McpError internal(String message, String hint) {
        return new McpError("INTERNAL", message, hint);
    }
}
