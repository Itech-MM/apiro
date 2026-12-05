package io.github.itech_mm.apiro.model;

public record Condition(Kind kind, String variable, String value) {

    public enum Kind {
        ALWAYS, IF_EMPTY, IF_EXPIRED, IF_MATCHES
    }

    public Condition {
        kind = kind == null ? Kind.ALWAYS : kind;
        variable = variable == null ? "" : variable.trim();
        value = value == null ? "" : value;
    }

    public static Condition always() {
        return new Condition(Kind.ALWAYS, "", "");
    }
}
