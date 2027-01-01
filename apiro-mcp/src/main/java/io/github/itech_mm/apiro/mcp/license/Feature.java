package io.github.itech_mm.apiro.mcp.license;

public enum Feature {
    MCP_SERVER("mcp"),
    MCP_MOCK("mcp-mock"),
    MCP_EXECUTE("mcp-execute"),
    MCP_PROPOSALS("mcp-write"),
    MCP_AUTO_APPLY("mcp-auto-apply"),
    MCP_UNSAFE("mcp-unsafe"),
    MCP_HTTP("mcp-http");

    private final String claimValue;

    Feature(String claimValue) {
        this.claimValue = claimValue;
    }

    public String claimValue() {
        return claimValue;
    }
}
