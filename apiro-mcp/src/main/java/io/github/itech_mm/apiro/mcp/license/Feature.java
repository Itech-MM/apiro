package io.github.itech_mm.apiro.mcp.license;

public enum Feature {
    MCP_SERVER("mcp"),
    MCP_PROPOSALS("mcp-write"),
    MCP_HTTP("mcp-http");

    private final String claimValue;

    Feature(String claimValue) {
        this.claimValue = claimValue;
    }

    public String claimValue() {
        return claimValue;
    }
}
