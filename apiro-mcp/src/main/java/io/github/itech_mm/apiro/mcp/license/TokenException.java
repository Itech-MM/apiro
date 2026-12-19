package io.github.itech_mm.apiro.mcp.license;

public final class TokenException extends Exception {

    private static final long serialVersionUID = 1L;
    private final EntitlementResult.Reason reason;

    public TokenException(EntitlementResult.Reason reason, String message) {
        super(message);
        this.reason = reason == null ? EntitlementResult.Reason.INVALID : reason;
    }

    public EntitlementResult.Reason reason() {
        return reason;
    }
}
