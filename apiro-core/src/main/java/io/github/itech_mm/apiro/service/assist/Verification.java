package io.github.itech_mm.apiro.service.assist;

/**
 * Optional verification run result produced by applying a ProposalSet to an in-memory project copy.
 */
public record Verification(boolean attempted, String environment, String runId, String outcome) {
    public Verification {
        environment = environment == null ? "" : environment;
        runId = runId == null ? "" : runId;
        outcome = outcome == null ? "" : outcome;
    }

    public static Verification notAttempted() {
        return new Verification(false, "", "", "");
    }
}
