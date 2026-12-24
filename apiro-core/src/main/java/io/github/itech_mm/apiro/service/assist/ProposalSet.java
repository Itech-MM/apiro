package io.github.itech_mm.apiro.service.assist;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A reviewable bundle of proposed non-destructive changes against a project.
 */
public record ProposalSet(
        String id,
        String project,
        String title,
        String rationale,
        List<ProposedChange> changes,
        List<Evidence> evidence,
        Validation validation,
        Verification verification,
        Status status,
        String baseHash,
        String createdAt,
        String decidedAt,
        List<String> acceptedChangeIds) {

    public enum Status {
        PENDING,
        ACCEPTED,
        PARTIAL,
        REJECTED,
        STALE,
        AUTO_APPLIED,
        UNDONE
    }

    public ProposalSet {
        id = id == null || id.isBlank() ? "prop-" + UUID.randomUUID().toString().substring(0, 8) : id.trim();
        project = project == null ? "" : project.trim();
        title = title == null ? "" : title.trim();
        rationale = rationale == null ? "" : rationale.trim();
        changes = changes == null ? List.of() : List.copyOf(changes);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        validation = validation == null ? Validation.ok(List.of()) : validation;
        verification = verification == null ? Verification.notAttempted() : verification;
        status = status == null ? Status.PENDING : status;
        baseHash = baseHash == null ? "" : baseHash;
        createdAt = createdAt == null || createdAt.isBlank() ? Instant.now().toString() : createdAt;
        decidedAt = decidedAt == null ? "" : decidedAt;
        acceptedChangeIds = acceptedChangeIds == null ? List.of() : List.copyOf(acceptedChangeIds);
    }

    public ProposalSet withStatus(Status next, List<String> acceptedIds, String decidedAtIso) {
        return new ProposalSet(id, project, title, rationale, changes, evidence, validation, verification,
                next, baseHash, createdAt, decidedAtIso == null ? Instant.now().toString() : decidedAtIso,
                acceptedIds == null ? List.of() : acceptedIds);
    }

    public ProposalSet withStatus(Status next) {
        return new ProposalSet(id, project, title, rationale, changes, evidence, validation, verification,
                next, baseHash, createdAt, decidedAt, acceptedChangeIds);
    }

    public ProposalSet withValidation(Validation next) {
        return new ProposalSet(id, project, title, rationale, changes, evidence, next, verification,
                status, baseHash, createdAt, decidedAt, acceptedChangeIds);
    }

    public ProposalSet withVerification(Verification next) {
        return new ProposalSet(id, project, title, rationale, changes, evidence, validation, next,
                status, baseHash, createdAt, decidedAt, acceptedChangeIds);
    }
}
