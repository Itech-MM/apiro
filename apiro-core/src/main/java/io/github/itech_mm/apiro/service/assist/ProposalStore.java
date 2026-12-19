package io.github.itech_mm.apiro.service.assist;

import java.util.List;
import java.util.Optional;

/**
 * Persistent storage for ProposalSet records scoped by project name.
 */
public interface ProposalStore {
    ProposalSet save(ProposalSet set);

    Optional<ProposalSet> find(String project, String id);

    List<ProposalSet> list(String project, ProposalSet.Status status);
}
