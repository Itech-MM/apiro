package io.github.itech_mm.apiro.mcp.license;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

public final class FileTokenSource implements LicenseTokenSource {

    private final Path file;
    private final String label;

    public FileTokenSource(Path file) {
        this(file, "file");
    }

    public FileTokenSource(Path file, String label) {
        this.file = file;
        this.label = label == null || label.isBlank() ? "file" : label;
    }

    public Path file() {
        return file;
    }

    @Override
    public Optional<String> read() {
        if (file == null || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String trimmed = Files.readString(file, StandardCharsets.UTF_8).trim();
            return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
        } catch (IOException error) {
            return Optional.empty();
        }
    }

    @Override
    public String sourceName() {
        return label;
    }
}
