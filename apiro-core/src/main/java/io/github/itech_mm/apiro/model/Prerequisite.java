package io.github.itech_mm.apiro.model;

public record Prerequisite(String requestId, Condition when, boolean enabled) {

    public Prerequisite {
        requestId = requestId == null ? "" : requestId;
        when = when == null ? Condition.always() : when;
    }
}
