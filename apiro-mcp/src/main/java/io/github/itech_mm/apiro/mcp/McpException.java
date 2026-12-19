package io.github.itech_mm.apiro.mcp;

public final class McpException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final McpError error;

    public McpException(McpError error) {
        super(error.message());
        this.error = error;
    }

    public McpError error() {
        return error;
    }
}
