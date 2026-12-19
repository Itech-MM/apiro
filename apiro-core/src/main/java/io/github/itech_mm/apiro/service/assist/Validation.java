package io.github.itech_mm.apiro.service.assist;

import java.util.List;

/**
 * Validation outcome for a ProposalSet before human review or verification run.
 */
public record Validation(boolean valid, List<String> errors, List<String> warnings) {
    public Validation {
        errors = errors == null ? List.of() : List.copyOf(errors);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static Validation ok(List<String> warnings) {
        return new Validation(true, List.of(), warnings);
    }

    public static Validation invalid(List<String> errors, List<String> warnings) {
        return new Validation(false, errors, warnings);
    }
}
