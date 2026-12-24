package io.github.itech_mm.apiro.service.assist;

import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.repository.SecretSplitter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * Stores pre-apply project snapshots under <home>/mcp-backups/<project>/<proposalId>.json
 * so auto-applied MCP changes can be undone in one click without writing raw secrets.
 */
public final class ProposalBackupStore {

    public static final String BACKUPS_DIR = "mcp-backups";

    private final Path rootDir;

    public ProposalBackupStore(Path home) {
        this.rootDir = home == null ? null : home.resolve(BACKUPS_DIR);
    }

    public static ProposalBackupStore at(Path home) {
        return new ProposalBackupStore(home);
    }

    public Path rootDir() {
        return rootDir;
    }

    public Path fileFor(String project, String proposalId) {
        if (rootDir == null || project == null || project.isBlank() || proposalId == null || proposalId.isBlank()) {
            return null;
        }
        return rootDir.resolve(sanitize(project)).resolve(sanitize(proposalId) + ".json");
    }

    public boolean exists(String project, String proposalId) {
        Path file = fileFor(project, proposalId);
        return file != null && Files.isRegularFile(file);
    }

    public void save(String project, String proposalId, Project snapshot, LocalState state) throws IOException {
        Path file = fileFor(project, proposalId);
        if (file == null) {
            throw new IOException("Backup path is not configured.");
        }
        if (snapshot == null) {
            throw new IllegalArgumentException("Snapshot project must not be null.");
        }
        LocalState safeState = state == null ? LocalState.empty() : state;
        Project sanitized = SecretSplitter.split(snapshot, safeState).project();
        AtomicFiles.write(file, ProjectJson.toJson(sanitized));
    }

    public Optional<Project> load(String project, String proposalId, LocalState currentState) throws IOException {
        Path file = fileFor(project, proposalId);
        if (file == null || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        Project stored = ProjectJson.fromJson(raw);
        LocalState safeState = currentState == null ? LocalState.empty() : currentState;
        return Optional.of(SecretSplitter.merge(stored, safeState));
    }

    public void delete(String project, String proposalId) {
        Path file = fileFor(project, proposalId);
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    private static String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return "default";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }
}
