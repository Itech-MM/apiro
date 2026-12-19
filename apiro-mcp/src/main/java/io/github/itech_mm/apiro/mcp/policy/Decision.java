package io.github.itech_mm.apiro.mcp.policy;

public record Decision(Outcome outcome, String code, String message, String hint) {

    public enum Outcome {
        ALLOW,
        DENY
    }

    public static Decision allow() {
        return new Decision(Outcome.ALLOW, "", "", "");
    }

    public static Decision deny(String code, String message, String hint) {
        return new Decision(Outcome.DENY, code, message, hint);
    }

    public boolean allowed() {
        return outcome == Outcome.ALLOW;
    }
}
