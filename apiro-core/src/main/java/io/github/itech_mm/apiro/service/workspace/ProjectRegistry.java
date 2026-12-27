package io.github.itech_mm.apiro.service.workspace;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public final class ProjectRegistry {

    private static final String HOME_VARIABLE = "APIRO_HOME";
    private static final String HOME_DIRECTORY = ".apiro-cli";
    private static final String FILE_NAME = "projects.json";
    private static final String PROJECTS_DIRECTORY = "projects";
    private static final String PROJECT_SUFFIX = ".apiro.json";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record Entry(String name, String file, String source) {
    }

    private record Content(List<Entry> projects) {
    }

    private final Path home;
    private final Path file;

    public ProjectRegistry(Path home) {
        this.home = home;
        this.file = home.resolve(FILE_NAME);
    }

    public static ProjectRegistry standard() {
        return new ProjectRegistry(home(System.getenv(), System.getProperty("user.home")));
    }

    public static Path home(Map<String, String> environment, String userHome) {
        String custom = environment.getOrDefault(HOME_VARIABLE, "").trim();
        try {
            Path home = custom.isEmpty() ? Path.of(userHome, HOME_DIRECTORY) : Path.of(custom);
            return home.toAbsolutePath().normalize();
        } catch (InvalidPathException error) {
            throw new WorkspaceException("Invalid " + HOME_VARIABLE + " folder: " + custom);
        }
    }

    public static boolean isName(String text) {
        return NAME.matcher(text).matches();
    }

    public Path home() {
        return home;
    }

    public List<Entry> entries() {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            Content content = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Content.class);
            if (content == null || content.projects() == null) {
                return List.of();
            }
            return content.projects().stream()
                    .filter(entry -> entry != null && entry.name() != null && entry.file() != null)
                    .sorted(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        } catch (IOException | JsonParseException error) {
            throw new WorkspaceException("Cannot read " + file + ": " + error.getMessage());
        }
    }

    public Optional<Entry> find(String name) {
        return entries().stream()
                .filter(entry -> entry.name().equalsIgnoreCase(name))
                .findFirst();
    }

    public Path projectFile(String name) {
        return home.resolve(PROJECTS_DIRECTORY).resolve(name).resolve(name + PROJECT_SUFFIX);
    }

    public void requireAvailable(String name) {
        if (!isName(name)) {
            throw new WorkspaceException("Invalid project name '" + name + "'. Use up to 64 letters, digits, "
                    + "'-' or '_', starting with a letter or digit.");
        }
        Optional<Entry> existing = find(name);
        if (existing.isPresent()) {
            throw new WorkspaceException("A project named '" + existing.get().name() + "' already exists: "
                    + existing.get().file());
        }
    }

    public void add(Entry added) throws IOException {
        requireAvailable(added.name());
        List<Entry> updated = new ArrayList<>(entries());
        updated.add(added);
        write(updated);
    }

    public void replace(Entry changed) throws IOException {
        List<Entry> updated = new ArrayList<>(entries());
        updated.removeIf(entry -> entry.name().equalsIgnoreCase(changed.name()));
        updated.add(changed);
        write(updated);
    }

    public Entry remove(String name) throws IOException {
        Entry removed = find(name).orElseThrow(() -> new WorkspaceException(unknown(name)));
        List<Entry> updated = new ArrayList<>(entries());
        updated.remove(removed);
        write(updated);
        return removed;
    }

    public Optional<Entry> findByFile(Path projectFile) {
        if (projectFile == null) {
            return Optional.empty();
        }
        String wanted = normalizedPathKey(projectFile);
        return entries().stream()
                .filter(entry -> entry.file() != null && normalizedPathKey(entry.file()).equals(wanted))
                .findFirst();
    }

    /**
     * Registers a Desktop project file in the shared CLI registry without duplicating
     * entries or overwriting a custom alias already pointing to the same file.
     */
    public Entry registerIfMissing(String preferredName, Path projectFile) throws IOException {
        if (projectFile == null) {
            throw new IllegalArgumentException("Project file is required.");
        }
        Path normalized = projectFile.toAbsolutePath().normalize();
        Optional<Entry> byFile = findByFile(normalized);
        if (byFile.isPresent()) {
            return byFile.get();
        }
        String candidate = sanitizeName(preferredName, normalized);
        String chosen = candidate;
        int suffix = 2;
        while (find(chosen).isPresent()) {
            String tail = "-" + suffix++;
            int maxBase = Math.max(1, 64 - tail.length());
            String trimmed = candidate.length() > maxBase ? candidate.substring(0, maxBase) : candidate;
            chosen = trimmed + tail;
        }
        Entry entry = new Entry(chosen, normalized.toString(), null);
        add(entry);
        return entry;
    }

    public Optional<Entry> removeIfFileMatches(Path projectFile) throws IOException {
        if (projectFile == null) {
            return Optional.empty();
        }
        Optional<Entry> found = findByFile(projectFile);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        List<Entry> updated = new ArrayList<>(entries());
        updated.remove(found.get());
        write(updated);
        return found;
    }

    public static String sanitizeName(String preferredName, Path fallbackFile) {
        String raw = preferredName == null ? "" : preferredName.trim();
        if (raw.isEmpty() && fallbackFile != null && fallbackFile.getFileName() != null) {
            String fileName = fallbackFile.getFileName().toString();
            raw = fileName.endsWith(PROJECT_SUFFIX)
                    ? fileName.substring(0, fileName.length() - PROJECT_SUFFIX.length())
                    : fileName.endsWith(".json")
                    ? fileName.substring(0, fileName.length() - ".json".length())
                    : fileName;
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9_-]+", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        if (cleaned.isEmpty() || !Character.isLetterOrDigit(cleaned.charAt(0))) {
            cleaned = "project" + (cleaned.isEmpty() ? "" : "-" + cleaned);
        }
        if (cleaned.length() > 64) {
            cleaned = cleaned.substring(0, 64);
        }
        return cleaned;
    }

    private static String normalizedPathKey(Path path) {
        return normalizedPathKey(path.toAbsolutePath().normalize().toString());
    }

    private static String normalizedPathKey(String rawPath) {
        String normalized;
        try {
            normalized = Path.of(rawPath).toAbsolutePath().normalize().toString();
        } catch (InvalidPathException ignored) {
            normalized = rawPath;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return windows ? normalized.toLowerCase(Locale.ROOT) : normalized;
    }

    public static String unknown(String name) {
        return "No project named '" + name + "'. Run 'apiro projects' to see them.";
    }

    private void write(List<Entry> entries) throws IOException {
        AtomicFiles.write(file, GSON.toJson(new Content(entries)));
    }
}
