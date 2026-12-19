package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import io.github.itech_mm.apiro.service.manifest.ManifestReimport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public final class CompareContractTool implements McpTool {

    @Override
    public String name() {
        return "apiro_compare_contract";
    }

    @Override
    public String title() {
        return "Compare Contract";
    }

    @Override
    public String description() {
        return "Compare project requests against a manifest file inside the project directory (ManifestDiff) or inspect stored snapshots.";
    }

    @Override
    public Level level() {
        return Level.DEBUG;
    }

    @Override
    public boolean readOnly() {
        return true;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("manifestFile", Schemas.string("Optional manifest JSON path inside the project directory."));
        props.add("folderId", Schemas.string("Optional folder id to scope comparison."));
        props.add("requestId", Schemas.string("Optional request id when inspecting stored snapshots."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("mode", Schemas.string("Either 'diff' or 'snapshot'."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String manifestFile = Schemas.str(args, "manifestFile");
        if (manifestFile != null) {
            return diffAgainstFile(opened, project, manifestFile, Schemas.str(args, "folderId"));
        }
        return inspectSnapshots(project, Schemas.str(args, "requestId"));
    }

    private static ToolResult diffAgainstFile(
            ToolContext.OpenedProject opened, Project project, String rawPath, String folderId) {
        Path projectDir = opened.file().toAbsolutePath().normalize().getParent();
        Path candidate = Path.of(rawPath);
        if (!candidate.isAbsolute()) {
            candidate = projectDir.resolve(candidate);
        }
        Path normalized = candidate.toAbsolutePath().normalize();
        if (!normalized.startsWith(projectDir)) {
            throw new McpException(McpError.policyDenied(
                    "Manifest path must be inside the exposed project directory.",
                    "Copy or reference a manifest file within the project folder."));
        }
        if (!Files.isRegularFile(normalized)) {
            throw new McpException(McpError.notFound(
                    "Manifest file was not found inside the project directory.",
                    "Check the relative manifest filename and retry."));
        }
        ManifestDocument document;
        try {
            document = ManifestReader.readDocument(normalized);
        } catch (IOException error) {
            throw new McpException(McpError.validation(
                    "Could not read manifest file.",
                    "Verify the file is valid Apiro manifest JSON."));
        }
        Set<String> scope = folderId == null ? null : Set.of(folderId);
        ManifestDiff diff = ManifestReimport.diff(project, document, scope);

        JsonArray added = new JsonArray();
        for (ManifestDiff.Added item : diff.added()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("endpointId", item.endpointId());
            obj.addProperty("folder", item.folderName());
            obj.addProperty("method", item.request().method().name());
            obj.addProperty("url", item.request().url());
            obj.addProperty("name", item.request().name());
            added.add(obj);
        }
        JsonArray updated = new JsonArray();
        for (ManifestDiff.Updated item : diff.updated()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("requestId", item.requestId());
            obj.addProperty("name", item.requestName());
            obj.addProperty("match", item.match().name());
            JsonArray changes = new JsonArray();
            item.changes().forEach(changes::add);
            obj.add("changes", changes);
            updated.add(obj);
        }
        JsonArray removed = new JsonArray();
        for (ManifestDiff.Removed item : diff.removed()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("requestId", item.requestId());
            obj.addProperty("name", item.requestName());
            obj.addProperty("endpointId", item.endpointId());
            removed.add(obj);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("mode", "diff");
        root.addProperty("unchanged", diff.unchanged());
        root.add("added", added);
        root.add("updated", updated);
        root.add("removed", removed);

        String summary = "Contract diff: " + added.size() + " added, " + updated.size() + " updated, "
                + removed.size() + " removed, " + diff.unchanged() + " unchanged.";
        return ToolResult.ok(summary, root);
    }

    private static ToolResult inspectSnapshots(Project project, String requestId) {
        List<RequestItem> requests = OutputSupport.collectRequests(project.items());
        JsonArray snapshots = new JsonArray();
        for (RequestItem request : requests) {
            if (requestId != null && !request.id().equals(requestId)) {
                continue;
            }
            ImportedSnapshot snapshot = request.imported();
            if (snapshot == null) {
                continue;
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("requestId", request.id());
            obj.addProperty("name", request.name());
            obj.addProperty("endpointId", request.manifestEndpointId() == null ? "" : request.manifestEndpointId());
            obj.addProperty("method", snapshot.method());
            obj.addProperty("path", snapshot.path());
            obj.addProperty("parameterCount", snapshot.parameters().size());
            obj.addProperty("bodyContentType", snapshot.bodyContentType() == null ? "" : snapshot.bodyContentType());
            obj.addProperty("bodySchemaHash", snapshot.bodySchemaHash() == null ? "" : snapshot.bodySchemaHash());
            obj.addProperty("responseSchemaHash",
                    snapshot.responseSchemaHash() == null ? "" : snapshot.responseSchemaHash());
            JsonArray statuses = new JsonArray();
            snapshot.responseSchemas().keySet().forEach(statuses::add);
            obj.add("responseStatuses", statuses);
            snapshots.add(obj);
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("mode", "snapshot");
        root.add("snapshots", snapshots);
        return ToolResult.ok("Found " + snapshots.size() + " request(s) with imported contract snapshots.", root);
    }
}
