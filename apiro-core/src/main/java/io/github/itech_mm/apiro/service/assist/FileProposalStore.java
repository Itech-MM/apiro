package io.github.itech_mm.apiro.service.assist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Atomic JSON-file implementation of ProposalStore under <home>/proposals/<project>/<id>.json.
 */
public final class FileProposalStore implements ProposalStore {

    public static final String PROPOSALS_DIR = "proposals";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path rootDir;

    public FileProposalStore(Path home) {
        this.rootDir = home == null ? null : home.resolve(PROPOSALS_DIR);
    }

    public static FileProposalStore at(Path home) {
        return new FileProposalStore(home);
    }

    public Path rootDir() {
        return rootDir;
    }

    public Path directoryFor(String project) {
        if (rootDir == null) {
            return null;
        }
        return rootDir.resolve(sanitize(project));
    }

    @Override
    public ProposalSet save(ProposalSet set) {
        if (set == null) {
            throw new IllegalArgumentException("ProposalSet must not be null.");
        }
        if (rootDir == null) {
            throw new IllegalStateException("Proposal store home directory is not configured.");
        }
        Path dir = directoryFor(set.project());
        Path file = dir.resolve(sanitize(set.id()) + ".json");
        try {
            AtomicFiles.write(file, GSON.toJson(set) + "");
            return set;
        } catch (IOException error) {
            throw new IllegalStateException("Failed to save proposal set: " + error.getMessage(), error);
        }
    }

    @Override
    public Optional<ProposalSet> find(String project, String id) {
        if (rootDir == null || project == null || project.isBlank() || id == null || id.isBlank()) {
            return Optional.empty();
        }
        Path file = directoryFor(project).resolve(sanitize(id) + ".json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return readFile(file);
    }

    @Override
    public List<ProposalSet> list(String project, ProposalSet.Status status) {
        if (rootDir == null || !Files.isDirectory(rootDir)) {
            return List.of();
        }
        List<ProposalSet> found = new ArrayList<>();
        if (project == null || project.isBlank()) {
            try (Stream<Path> dirs = Files.list(rootDir)) {
                for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                    collectDir(dir, status, found);
                }
            } catch (IOException ignored) {
                return List.of();
            }
        } else {
            collectDir(directoryFor(project), status, found);
        }
        found.sort(Comparator.comparing(ProposalSet::createdAt).reversed());
        return List.copyOf(found);
    }

    private static void collectDir(Path dir, ProposalSet.Status status, List<ProposalSet> into) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                readFile(file).ifPresent(set -> {
                    if (status == null || set.status() == status) {
                        into.add(set);
                    }
                });
            }
        } catch (IOException ignored) {
        }
    }

    private static Optional<ProposalSet> readFile(Path file) {
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            ProposalSet parsed = GSON.fromJson(raw, ProposalSet.class);
            if (parsed == null || parsed.id().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(parsed);
        } catch (IOException | JsonParseException ignored) {
            return Optional.empty();
        }
    }

    static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "default";
        }
        String cleaned = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        while (cleaned.contains("..")) {
            cleaned = cleaned.replace("..", "_");
        }
        return cleaned.isBlank() ? "default" : cleaned;
    }
}
