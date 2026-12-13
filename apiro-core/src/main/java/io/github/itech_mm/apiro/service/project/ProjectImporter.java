package io.github.itech_mm.apiro.service.project;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestException;
import io.github.itech_mm.apiro.service.manifest.ManifestImporter;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import io.github.itech_mm.apiro.service.manifest.ManifestReimport;
import io.github.itech_mm.apiro.service.manifest.OpenApiManifestConverter;
import io.github.itech_mm.apiro.service.manifest.PostmanImporter;
import io.github.itech_mm.apiro.service.project.ProjectExporter.ProgressListener;
import io.github.itech_mm.apiro.spec.Application;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Reads and parses project files with streaming progress and cancellation support.
 * Auto-detects native Apiro project files ({@code .apiro.json}), Postman v2.x collections,
 * OpenAPI 3.x / Swagger 2.0 JSON specifications, and Apiro manifest JSON files.
 */
public final class ProjectImporter {

    public enum SourceFormat {
        APIRO_PROJECT("Apiro Project"),
        POSTMAN("Postman Collection"),
        OPENAPI("OpenAPI / Swagger"),
        APIRO_MANIFEST("Apiro Manifest");

        private final String displayName;

        SourceFormat(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public record ImportedProject(
            Project project,
            SourceFormat sourceFormat,
            Path sourceFile,
            int requestCount,
            int folderCount,
            int scenarioCount,
            int mockCount,
            int environmentCount,
            List<String> warnings) {

        public ImportedProject {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }

        public String summaryLine() {
            List<String> parts = new ArrayList<>();
            parts.add("Imported from " + sourceFormat.displayName());
            parts.add(plural(requestCount, "request"));
            if (folderCount > 0) {
                parts.add(plural(folderCount, "folder"));
            }
            if (scenarioCount > 0) {
                parts.add(plural(scenarioCount, "scenario"));
            }
            if (mockCount > 0) {
                parts.add(plural(mockCount, "mock"));
            }
            if (environmentCount > 0) {
                parts.add(plural(environmentCount, "environment"));
            }
            return String.join(" · ", parts);
        }
    }

    private static final long MAX_IMPORT_BYTES = 50L * 1024L * 1024L;
    private static final int READ_BUFFER_BYTES = 64 * 1024;

    private ProjectImporter() {
    }

    public static boolean isSupportedFileName(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".apiro.json") || name.endsWith(".json");
    }

    public static ImportedProject importFile(Path file) throws IOException {
        return importFile(file, ProgressListener.NONE, () -> false);
    }

    public static ImportedProject importFile(Path file, ProgressListener progress, BooleanSupplier cancelled)
            throws IOException {
        Objects.requireNonNull(file, "file");
        ProgressListener listener = progress == null ? ProgressListener.NONE : progress;
        BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;

        if (!Files.exists(file)) {
            throw new IOException("File does not exist: " + file.getFileName());
        }
        if (!Files.isRegularFile(file)) {
            throw new IOException("Selected path is not a file: " + file.getFileName());
        }
        long totalBytes = Files.size(file);
        if (totalBytes <= 0) {
            throw new IOException("The selected file is empty.");
        }
        if (totalBytes > MAX_IMPORT_BYTES) {
            throw new IOException("File is larger than 50 MB and cannot be imported.");
        }

        checkCancelled(cancelCheck);
        String fileName = file.getFileName() == null ? "file" : file.getFileName().toString();
        listener.onProgress(0.05, "Reading " + fileName + "...");
        String content = readWithProgress(file, totalBytes, fileName, listener, cancelCheck);

        checkCancelled(cancelCheck);
        listener.onProgress(0.50, "Detecting project format...");
        JsonObject root = parseRootObject(content);

        checkCancelled(cancelCheck);
        Project project;
        SourceFormat format;
        List<String> warnings = new ArrayList<>();

        if (isApiroProject(root)) {
            format = SourceFormat.APIRO_PROJECT;
            listener.onProgress(0.70, "Parsing Apiro project...");
            Project parsed;
            try {
                parsed = ProjectJson.fromJson(content);
            } catch (JsonParseException error) {
                throw new IOException("Invalid Apiro project file: " + error.getMessage(), error);
            }
            String name = parsed.name().isBlank() ? stemOf(fileName) : parsed.name();
            // Assign a fresh project ID so importing a copy never collides with existing local state/history.
            project = new Project(
                    parsed.format(),
                    parsed.version(),
                    UUID.randomUUID().toString(),
                    name,
                    parsed.description(),
                    parsed.settings(),
                    parsed.auth(),
                    parsed.headers(),
                    parsed.variables(),
                    parsed.environments(),
                    parsed.items(),
                    parsed.computed(),
                    parsed.prerequisites(),
                    parsed.mocks(),
                    parsed.mockProfile());
        } else {
            format = detectNonNativeFormat(root);
            listener.onProgress(0.65, "Converting " + format.displayName() + "...");
            ManifestDocument document;
            try {
                document = ManifestReader.readDocument(content);
            } catch (ManifestException error) {
                throw new IOException(error.getMessage(), error);
            }
            checkCancelled(cancelCheck);
            listener.onProgress(0.82, "Building project structure...");
            String projectName = deriveManifestProjectName(document, fileName);
            String description = extractDescription(root);
            Project blank = new Project(null, 0, UUID.randomUUID().toString(), projectName, description,
                    null, null, null, null, null, null);
            ManifestDiff diff = ManifestReimport.diff(blank, document);
            project = ManifestReimport.applyAll(blank, diff);
            String baseUrl = extractBaseUrl(root);
            if (!baseUrl.isBlank()) {
                project = ManifestImporter.withBaseUrl(project, baseUrl);
            }
            warnings.addAll(diff.warnings());
        }

        checkCancelled(cancelCheck);
        listener.onProgress(0.95, "Preparing New Project dialog...");
        int[] counts = new int[3];
        countItems(project.items(), counts);
        listener.onProgress(1.0, "Import ready.");
        return new ImportedProject(
                project,
                format,
                file,
                counts[0],
                counts[1],
                counts[2],
                project.mocks().size(),
                project.environments().size(),
                warnings);
    }

    private static String readWithProgress(Path file, long totalBytes, String fileName,
                                           ProgressListener listener, BooleanSupplier cancelCheck) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(totalBytes, 1024 * 1024));
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        long readSoFar = 0;
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                checkCancelled(cancelCheck);
                out.write(buffer, 0, n);
                readSoFar += n;
                double ratio = totalBytes > 0 ? Math.min(1.0, (double) readSoFar / totalBytes) : 1.0;
                listener.onProgress(0.05 + ratio * 0.40, "Reading " + fileName + "...");
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static JsonObject parseRootObject(String content) throws IOException {
        if (content == null || content.isBlank()) {
            throw new IOException("The selected file is empty.");
        }
        try {
            JsonElement parsed = JsonParser.parseString(content);
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IOException("Project file must be a JSON object.");
            }
            return parsed.getAsJsonObject();
        } catch (JsonParseException error) {
            String trimmed = content.stripLeading();
            if (trimmed.startsWith("openapi:") || trimmed.startsWith("swagger:")) {
                throw new IOException(
                        "OpenAPI YAML is not supported yet; export as OpenAPI JSON, Postman v2.1 JSON, or .apiro.json.",
                        error);
            }
            throw new IOException("The file is not valid JSON: " + error.getMessage(), error);
        }
    }

    private static boolean isApiroProject(JsonObject root) {
        JsonElement format = root.get("format");
        return format != null && format.isJsonPrimitive() && Project.FORMAT.equals(format.getAsString());
    }

    private static SourceFormat detectNonNativeFormat(JsonObject root) {
        if (OpenApiManifestConverter.supports(root)) {
            return SourceFormat.OPENAPI;
        }
        if (PostmanImporter.supports(root)) {
            return SourceFormat.POSTMAN;
        }
        return SourceFormat.APIRO_MANIFEST;
    }

    private static String deriveManifestProjectName(ManifestDocument document, String fileName) {
        Application app = document.manifest() == null ? null : document.manifest().getApplication();
        if (app != null && app.getName() != null && !app.getName().isBlank()) {
            return app.getName().trim();
        }
        return stemOf(fileName);
    }

    private static String extractDescription(JsonObject root) {
        if (root.has("info") && root.get("info").isJsonObject()) {
            JsonElement desc = root.getAsJsonObject("info").get("description");
            if (desc != null && desc.isJsonPrimitive()) {
                return desc.getAsString().trim();
            }
        }
        return "";
    }

    private static String extractBaseUrl(JsonObject root) {
        // OpenAPI 3.x servers[0].url
        if (root.has("servers") && root.get("servers").isJsonArray()) {
            var servers = root.getAsJsonArray("servers");
            if (!servers.isEmpty() && servers.get(0).isJsonObject()) {
                JsonElement url = servers.get(0).getAsJsonObject().get("url");
                if (url != null && url.isJsonPrimitive() && !url.getAsString().isBlank()) {
                    return url.getAsString().trim();
                }
            }
        }
        // Postman collection variable baseUrl
        if (root.has("variable") && root.get("variable").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("variable")) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject obj = el.getAsJsonObject();
                JsonElement k = obj.get("key");
                JsonElement v = obj.get("value");
                if (k != null && k.isJsonPrimitive() && "baseUrl".equalsIgnoreCase(k.getAsString())
                        && v != null && v.isJsonPrimitive() && !v.getAsString().isBlank()) {
                    return v.getAsString().trim();
                }
            }
        }
        return "";
    }

    private static String stemOf(String fileName) {
        String name = fileName == null ? "" : fileName.trim();
        String lower = name.toLowerCase(Locale.ROOT);
        for (String suffix : List.of(".apiro.json", ".postman_collection.json", ".openapi.json", ".json")) {
            if (lower.endsWith(suffix)) {
                name = name.substring(0, name.length() - suffix.length());
                break;
            }
        }
        return name.isBlank() ? "Imported Project" : name;
    }

    private static void countItems(List<ProjectItem> items, int[] counts) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem) {
                counts[0]++;
            } else if (item instanceof Folder folder) {
                counts[1]++;
                countItems(folder.items(), counts);
            } else if (item instanceof ScenarioItem) {
                counts[2]++;
            }
        }
    }

    private static String plural(int count, String word) {
        return count + " " + (count == 1 ? word : word + "s");
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Import cancelled");
        }
    }
}
