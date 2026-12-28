package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.insight.CoverageReport;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class CoverageTool implements McpTool {

    @Override
    public String name() {
        return "apiro_coverage";
    }

    @Override
    public String title() {
        return "Analyse test coverage";
    }

    @Override
    public String description() {
        return "Report which requests and manifest endpoints have scenarios, assertions, or captures, and list gaps.";
    }

    @Override
    public Level level() {
        return Level.AUTHOR;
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
        props.add("excludeDocRoutes", Schemas.bool("Exclude Swagger and OpenAPI documentation routes from coverage counts."));
        props.add("excludePatterns", Schemas.array("Optional path substrings to exclude from coverage counts."));
        return Schemas.object(props, List.of("project"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("totalRequests", Schemas.integer("Total requests in the project."));
        props.add("coveredRequests", Schemas.integer("Requests referenced by at least one scenario."));
        props.add("uncoveredRequests", Schemas.integer("Requests without any scenario."));
        props.add("items", Schemas.array("Per-request coverage breakdown."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        ManifestDocument doc = null;
        String manifestFile = Schemas.str(args, "manifestFile");
        if (manifestFile != null) {
            Path resolved = ExecuteSupport.resolveContainedPath(opened.file(), manifestFile, "manifestFile");
            if (!Files.isRegularFile(resolved)) {
                throw new McpException(McpError.notFound(
                        "Manifest file not found inside the project directory.",
                        "Pass a valid path relative to the project folder."));
            }
            try {
                doc = ManifestReader.readDocument(resolved);
            } catch (IOException error) {
                throw new McpException(McpError.validation(
                        "Could not read manifest file: " + error.getMessage(),
                        "Check that the file is valid Apiro manifest JSON."));
            }
        }

        boolean excludeDocRoutes = ExecuteSupport.boolArg(args, "excludeDocRoutes", false);
        List<String> excludePatterns = readStringArray(args, "excludePatterns");

        CoverageReport report = CoverageReport.analyze(project, doc, excludeDocRoutes, excludePatterns);
        JsonArray items = new JsonArray();
        for (CoverageReport.ItemCoverage item : report.items()) {
            JsonObject o = new JsonObject();
            o.addProperty("requestId", item.requestId());
            o.addProperty("name", item.name());
            o.addProperty("method", item.method());
            o.addProperty("url", item.url());
            if (!item.manifestEndpointId().isBlank()) {
                o.addProperty("manifestEndpointId", item.manifestEndpointId());
            }
            o.addProperty("covered", item.covered());
            o.addProperty("scenarioCount", item.scenarioCount());
            o.addProperty("assertionCount", item.assertionCount());
            o.addProperty("captureCount", item.captureCount());
            items.add(o);
        }

        JsonArray missing = new JsonArray();
        for (CoverageReport.UncoveredEndpoint ep : report.missingManifestEndpoints()) {
            JsonObject o = new JsonObject();
            o.addProperty("endpointId", ep.endpointId());
            o.addProperty("method", ep.method());
            o.addProperty("path", ep.path());
            o.addProperty("group", ep.group());
            missing.add(o);
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("project", opened.name());
        root.addProperty("totalRequests", report.totalRequests());
        root.addProperty("coveredRequests", report.coveredRequests());
        root.addProperty("requestsWithAssertions", report.requestsWithAssertions());
        root.addProperty("requestsWithCaptures", report.requestsWithCaptures());
        root.addProperty("uncoveredRequests", report.uncoveredRequests());
        root.addProperty("excludedRequests", report.excludedRequests());
        root.addProperty("manifestLoaded", report.manifestLoaded());
        root.addProperty("linkedManifestEndpoints", report.linkedManifestEndpoints());
        root.addProperty("manifestEndpointsTotal", report.manifestEndpointsTotal());
        root.addProperty("manifestEndpointsUncovered", report.manifestEndpointsUncovered());
        if (!report.manifestLoaded()) {
            root.addProperty("manifestNote",
                    "No manifest file was loaded; pass manifestFile to compare against full manifest endpoints. "
                            + report.linkedManifestEndpoints()
                            + " distinct manifestEndpointId(s) are linked from project requests.");
        }
        root.add("items", items);
        root.add("missingManifestEndpoints", missing);

        String summary = report.coveredRequests() + "/" + report.totalRequests() + " request(s) covered ("
                + report.uncoveredRequests() + " uncovered"
                + (report.excludedRequests() > 0 ? ", " + report.excludedRequests() + " excluded" : "")
                + ")."
                + (report.manifestLoaded() ? "" : " No manifest file loaded.");
        return ToolResult.ok(summary, root);
    }

    private static List<String> readStringArray(JsonObject args, String key) {
        if (args == null || !args.has(key) || !args.get(key).isJsonArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement element : args.getAsJsonArray(key)) {
            if (element != null && element.isJsonPrimitive()) {
                String value = element.getAsString().trim();
                if (!value.isEmpty()) {
                    out.add(value);
                }
            }
        }
        return List.copyOf(out);
    }
}
