package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import io.github.itech_mm.apiro.service.assist.Validation;
import io.github.itech_mm.apiro.service.assist.Verification;
import io.github.itech_mm.apiro.service.project.ProjectImporter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class ImportPreviewTool implements McpTool {

    @Override
    public String name() {
        return "apiro_import_preview";
    }

    @Override
    public String title() {
        return "Preview importing API file";
    }

    @Override
    public String description() {
        return "Preview importing an Apiro project, Postman v2.x, OpenAPI JSON, or Apiro manifest file as a ProposalSet.";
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
        props.add("file", Schemas.string("Path to the file inside the project directory."));
        return Schemas.object(props, List.of("project", "file"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("id", Schemas.string("Saved proposal set id."));
        props.add("changes", Schemas.array("Previewed import changes."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String rawFile = Schemas.str(args, "file");
        Path file = ExecuteSupport.resolveContainedPath(opened.file(), rawFile, "file");
        if (!Files.isRegularFile(file)) {
            throw new McpException(McpError.notFound(
                    "Import file not found inside the project directory.",
                    "Place the file inside the project folder and pass its relative path."));
        }

        ProjectImporter.ImportedProject imported;
        try {
            imported = ProjectImporter.importFile(file);
        } catch (IOException | RuntimeException error) {
            throw new McpException(McpError.validation(
                    "Could not parse import file: " + error.getMessage(),
                    "Use an Apiro project JSON, Postman v2.x collection, OpenAPI JSON, or Apiro manifest."));
        }

        JsonObject payload = new JsonObject();
        payload.addProperty("sourceFormat", imported.sourceFormat().displayName());
        payload.addProperty("sourceFile", file.getFileName().toString());
        JsonArray foldersArr = new JsonArray();
        JsonArray rootRequestsArr = new JsonArray();
        for (ProjectItem item : imported.project().items()) {
            if (item instanceof Folder folder) {
                JsonObject fo = new JsonObject();
                fo.addProperty("name", folder.name());
                JsonArray reqs = new JsonArray();
                collectRequests(folder.items(), reqs);
                fo.add("requests", reqs);
                foldersArr.add(fo);
            } else if (item instanceof RequestItem req) {
                rootRequestsArr.add(toRequestJson(req));
            }
        }
        payload.add("folders", foldersArr);
        payload.add("requests", rootRequestsArr);

        ProposedChange change = new ProposedChange(
                null,
                ProposedChange.IMPORT_ITEMS,
                imported.summaryLine(),
                "",
                payload);
        Validation validation = ProposalValidator.validate(project, List.of(change));
        ProposalSet set = new ProposalSet(
                null,
                opened.name(),
                "Import preview: " + file.getFileName(),
                imported.summaryLine(),
                List.of(change),
                List.of(new Evidence("file", file.getFileName().toString())),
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
        return ToolResult.ok("Created import preview proposal '" + set.id() + "' (" + imported.summaryLine() + ").", root);
    }

    private static void collectRequests(List<ProjectItem> items, JsonArray out) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                out.add(toRequestJson(req));
            } else if (item instanceof Folder sub) {
                collectRequests(sub.items(), out);
            }
        }
    }

    private static JsonObject toRequestJson(RequestItem req) {
        JsonObject o = new JsonObject();
        o.addProperty("name", req.name());
        o.addProperty("method", req.method().name());
        o.addProperty("url", req.url());
        if (req.manifestEndpointId() != null) {
            o.addProperty("manifestEndpointId", req.manifestEndpointId());
        }
        if (req.body() != null && !req.body().text().isBlank()) {
            o.addProperty("bodyType", req.body().type().name());
            o.addProperty("body", req.body().text());
        }
        return o;
    }
}
