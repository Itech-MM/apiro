package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import io.github.itech_mm.apiro.service.manifest.ManifestReimport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class SyncPreviewTool implements McpTool {

    @Override
    public String name() {
        return "apiro_sync_preview";
    }

    @Override
    public String title() {
        return "Preview manifest sync";
    }

    @Override
    public String description() {
        return "Diff a manifest file against a project using ManifestDiff and return a ProposalSet (removed endpoints are reported only).";
    }

    @Override
    public Level level() {
        return Level.AUTHOR;
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject props = new JsonObject();
        props.add("project", Schemas.string("Exposed project name."));
        props.add("manifestFile", Schemas.string("Manifest JSON path inside the project directory."));
        return Schemas.object(props, List.of("project", "manifestFile"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Saved proposal set id."));
        props.add("addedCount", Schemas.integer("Added endpoints count."));
        props.add("updatedCount", Schemas.integer("Updated endpoints count."));
        props.add("removedCount", Schemas.integer("Removed endpoints count (report only)."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String manifestFile = Schemas.str(args, "manifestFile");
        Path file = ExecuteSupport.resolveContainedPath(opened.file(), manifestFile, "manifestFile");
        if (!Files.isRegularFile(file)) {
            throw new McpException(McpError.notFound(
                    "Manifest file not found inside the project directory.",
                    "Place the manifest file in the project folder and pass its relative path."));
        }
        ManifestDocument doc;
        try {
            doc = ManifestReader.readDocument(file);
        } catch (IOException | RuntimeException error) {
            throw new McpException(McpError.validation(
                    "Could not read manifest file: " + error.getMessage(),
                    "Verify the file is valid Apiro manifest JSON."));
        }

        ManifestDiff diff = ManifestReimport.diff(project, doc);
        JsonObject payload = new JsonObject();

        JsonArray added = new JsonArray();
        for (ManifestDiff.Added a : diff.added()) {
            JsonObject o = new JsonObject();
            o.addProperty("endpointId", a.endpointId());
            o.addProperty("folder", a.folderName());
            o.addProperty("name", a.request().name());
            o.addProperty("method", a.request().method().name());
            o.addProperty("url", a.request().url());
            if (a.request().manifestEndpointId() != null) {
                o.addProperty("manifestEndpointId", a.request().manifestEndpointId());
            }
            added.add(o);
        }
        payload.add("added", added);

        JsonArray updated = new JsonArray();
        for (ManifestDiff.Updated u : diff.updated()) {
            JsonObject o = new JsonObject();
            o.addProperty("requestId", u.requestId());
            o.addProperty("name", u.request().name());
            o.addProperty("method", u.request().method().name());
            o.addProperty("url", u.request().url());
            JsonArray changeList = new JsonArray();
            u.changes().forEach(changeList::add);
            o.add("changes", changeList);
            updated.add(o);
        }
        payload.add("updated", updated);

        JsonArray removed = new JsonArray();
        for (ManifestDiff.Removed r : diff.removed()) {
            JsonObject o = new JsonObject();
            o.addProperty("requestId", r.requestId());
            o.addProperty("requestName", r.requestName());
            o.addProperty("endpointId", r.endpointId());
            removed.add(o);
        }
        payload.add("removed", removed);

        String summaryText = diff.added().size() + " added, " + diff.updated().size()
                + " updated, " + diff.removed().size() + " removed (report only), "
                + diff.unchanged() + " unchanged.";
        ProposedChange change = new ProposedChange(
                null,
                ProposedChange.APPLY_MANIFEST_SYNC,
                summaryText,
                "",
                payload);
        Validation validation = ProposalValidator.validate(project, List.of(change));
        ProposalSet set = new ProposalSet(
                null,
                opened.name(),
                "Manifest sync preview: " + file.getFileName(),
                summaryText,
                List.of(change),
                List.of(new Evidence("manifest", file.getFileName().toString())),
                validation,
                Verification.notAttempted(),
                ProposalSet.Status.PENDING,
                ProposalValidator.projectHash(project),
                null,
                "",
                List.of());
        ProposalSupport.store(context).save(set);

        JsonObject root = ProposalSupport.toDetailJson(set);
        root.addProperty("schemaVersion", 1);
        root.addProperty("addedCount", diff.added().size());
        root.addProperty("updatedCount", diff.updated().size());
        root.addProperty("removedCount", diff.removed().size());
        root.addProperty("unchangedCount", diff.unchanged());
        return ToolResult.ok("Created manifest sync preview '" + set.id() + "': " + summaryText, root);
    }
}
