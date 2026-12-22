package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.McpTool;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.ToolResult;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.format.XmlPretty;
import io.github.itech_mm.apiro.service.insight.JsonDiff;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class DiffResponsesTool implements McpTool {

    @Override
    public String name() {
        return "apiro_diff_responses";
    }

    @Override
    public String title() {
        return "Diff Responses";
    }

    @Override
    public String description() {
        return "Compute a redacted structured diff between two stored request history responses.";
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
        props.add("leftEntryId", Schemas.string("History entryId for the baseline response."));
        props.add("rightEntryId", Schemas.string("History entryId for the response to compare."));
        return Schemas.object(props, List.of("project", "leftEntryId", "rightEntryId"));
    }

    @Override
    public JsonObject outputSchema() {
        JsonObject props = new JsonObject();
        props.add("schemaVersion", Schemas.integer("Schema version."));
        props.add("equal", Schemas.bool("Whether status, headers, and bodies match."));
        props.add("differences", Schemas.array("Structured body differences."));
        props.add("headerDifferences", Schemas.array("Redacted header differences."));
        return Schemas.openObject(props);
    }

    @Override
    public ToolResult execute(JsonObject args, ToolContext context) {
        ToolContext.OpenedProject opened = context.openProject(Schemas.str(args, "project"));
        Project project = opened.opened().project();
        String leftId = Schemas.str(args, "leftEntryId");
        String rightId = Schemas.str(args, "rightEntryId");
        Map<String, HistoryPayload> payloads = RequestHistoryPayloadStore.load(opened.file(), project.id());
        HistoryPayload left = payloads.get(leftId);
        if (left == null) {
            throw new McpException(McpError.notFound(
                    "Stored response payload not found for entryId '" + leftId + "'.",
                    "Call apiro_get_history to see available entryId values."));
        }
        HistoryPayload right = payloads.get(rightId);
        if (right == null) {
            throw new McpException(McpError.notFound(
                    "Stored response payload not found for entryId '" + rightId + "'.",
                    "Call apiro_get_history to see available entryId values."));
        }

        Redactor redactor = opened.redactor();
        String leftBody = formatIfXml(left.responseBodySnippet());
        String rightBody = formatIfXml(right.responseBodySnippet());
        JsonDiff.Result bodyDiff = JsonDiff.diff(leftBody, rightBody, redactor);
        JsonArray headerDiffs = diffHeaders(left.responseHeaders(), right.responseHeaders(), redactor);
        JsonArray diffs = new JsonArray();
        for (JsonDiff.Entry entry : bodyDiff.differences()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("path", entry.path());
            obj.addProperty("kind", entry.kind().name());
            if (entry.before() != null) {
                obj.addProperty("before", entry.before());
            }
            if (entry.after() != null) {
                obj.addProperty("after", entry.after());
            }
            diffs.add(obj);
        }

        boolean statusEqual = left.status() == right.status();
        boolean equal = statusEqual && headerDiffs.isEmpty() && bodyDiff.equal();

        JsonObject statusObj = new JsonObject();
        statusObj.addProperty("left", left.status());
        statusObj.addProperty("right", right.status());
        statusObj.addProperty("equal", statusEqual);

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("equal", equal);
        root.addProperty("jsonCompared", bodyDiff.jsonCompared());
        root.add("status", statusObj);
        root.add("headerDifferences", headerDiffs);
        root.add("differences", diffs);

        String summary = equal
                ? "Responses match (status " + left.status() + ")."
                : "Found " + diffs.size() + " body diff(s) and " + headerDiffs.size() + " header diff(s).";
        return ToolResult.ok(summary, root);
    }

    private static JsonArray diffHeaders(List<KeyValue> left, List<KeyValue> right, Redactor redactor) {
        Map<String, String> lm = new LinkedHashMap<>();
        Map<String, String> rm = new LinkedHashMap<>();
        left.forEach(h -> lm.put(h.key().toLowerCase(), redactor.redactHeader(h.key(), h.value())));
        right.forEach(h -> rm.put(h.key().toLowerCase(), redactor.redactHeader(h.key(), h.value())));
        Set<String> names = new LinkedHashSet<>();
        names.addAll(lm.keySet());
        names.addAll(rm.keySet());
        JsonArray out = new JsonArray();
        for (String name : names) {
            String lv = lm.get(name);
            String rv = rm.get(name);
            if (!Objects.equals(lv, rv)) {
                JsonObject obj = new JsonObject();
                obj.addProperty("header", name);
                if (lv != null) {
                    obj.addProperty("before", lv);
                }
                if (rv != null) {
                    obj.addProperty("after", rv);
                }
                out.add(obj);
            }
        }
        return out;
    }

    private static String formatIfXml(String raw) {
        if (raw == null || raw.isBlank()) {
            return raw;
        }
        return XmlPretty.looksLikeXml(raw) ? XmlPretty.format(raw).orElse(raw) : raw;
    }
}
