package io.github.itech_mm.apiro.service.workspace;

import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.repository.ProjectStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

public final class ProjectFiles {

    private ProjectFiles() {
    }

    public static ProjectStore.Opened open(String reference) {
        return openFile(resolve(reference));
    }

    public static ProjectStore.Opened open(ProjectRegistry registry, String reference) {
        return openFile(resolve(registry, reference));
    }

    public static String resolve(String reference) {
        return resolve(ProjectRegistry.standard(), reference);
    }

    public static String resolve(ProjectRegistry registry, String reference) {
        if (!ProjectRegistry.isName(reference)) {
            return reference;
        }
        Optional<ProjectRegistry.Entry> entry = registry.find(reference);
        if (entry.isPresent()) {
            return entry.get().file();
        }
        if (Files.isRegularFile(Path.of(reference))) {
            return reference;
        }
        throw new WorkspaceException(ProjectRegistry.unknown(reference));
    }

    public static ProjectStore.Opened openFile(String file) {
        Path path;
        try {
            path = Path.of(file);
        } catch (InvalidPathException error) {
            throw new WorkspaceException("Invalid project path: " + file);
        }
        if (!Files.isRegularFile(path)) {
            throw new WorkspaceException("Project file not found: " + file);
        }
        try {
            return ProjectStore.open(path);
        } catch (IOException | JsonParseException error) {
            throw new WorkspaceException("Cannot read " + file + ": " + error.getMessage());
        }
    }
}
