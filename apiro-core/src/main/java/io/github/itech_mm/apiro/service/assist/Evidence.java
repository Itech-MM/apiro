package io.github.itech_mm.apiro.service.assist;

/**
 * Evidence item linking a proposed change to a history entry, manifest endpoint, or run id.
 */
public record Evidence(String kind, String reference) {
    public Evidence {
        kind = kind == null ? "" : kind.trim();
        reference = reference == null ? "" : reference.trim();
    }
}
