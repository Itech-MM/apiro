package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.assist.Evidence;
import io.github.itech_mm.apiro.service.assist.FileProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalSet;
import io.github.itech_mm.apiro.service.assist.ProposalStore;
import io.github.itech_mm.apiro.service.assist.ProposalValidator;
import io.github.itech_mm.apiro.service.assist.ProposedChange;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class ProposalSupport {

    private ProposalSupport() {
    }

    static ProposalStore store(ToolContext context) {
        Path home = context.workspace().registry().home();
        return FileProposalStore.at(home);
    }

    static ProposalSet withStaleness(ProposalSet set, Project currentProject) {
        if (set == null) {
            return null;
        }
        if (ProposalValidator.isStale(set, currentProject) && set.status() == ProposalSet.Status.PENDING) {
            return set.withStatus(ProposalSet.Status.STALE);
        }
        return set;
    }

    static JsonObject toSummaryJson(ProposalSet set) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", set.id());
        obj.addProperty("project", set.project());
        obj.addProperty("title", set.title());
        obj.addProperty("rationale", set.rationale());
        obj.addProperty("status", set.status().name());
        obj.addProperty("changeCount", set.changes().size());
        obj.addProperty("valid", set.validation().valid());
        obj.addProperty("errorCount", set.validation().errors().size());
        obj.addProperty("warningCount", set.validation().warnings().size());
        obj.addProperty("createdAt", set.createdAt());
        if (!set.decidedAt().isBlank()) {
            obj.addProperty("decidedAt", set.decidedAt());
        }
        return obj;
    }

    static JsonObject toDetailJson(ProposalSet set) {
        JsonObject obj = toSummaryJson(set);
        obj.addProperty("baseHash", set.baseHash());

        JsonArray changes = new JsonArray();
        for (ProposedChange c : set.changes()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", c.id());
            item.addProperty("type", c.type());
            item.addProperty("summary", c.summary());
            if (!c.targetId().isBlank()) {
                item.addProperty("targetId", c.targetId());
            }
            item.add("payload", c.payload());
            changes.add(item);
        }
        obj.add("changes", changes);

        JsonArray evidence = new JsonArray();
        for (Evidence e : set.evidence()) {
            JsonObject item = new JsonObject();
            item.addProperty("kind", e.kind());
            item.addProperty("reference", e.reference());
            evidence.add(item);
        }
        obj.add("evidence", evidence);

        JsonObject validation = new JsonObject();
        validation.addProperty("valid", set.validation().valid());
        JsonArray errors = new JsonArray();
        set.validation().errors().forEach(errors::add);
        JsonArray warnings = new JsonArray();
        set.validation().warnings().forEach(warnings::add);
        validation.add("errors", errors);
        validation.add("warnings", warnings);
        obj.add("validation", validation);

        JsonObject verification = new JsonObject();
        verification.addProperty("attempted", set.verification().attempted());
        verification.addProperty("environment", set.verification().environment());
        verification.addProperty("runId", set.verification().runId());
        verification.addProperty("outcome", set.verification().outcome());
        obj.add("verification", verification);

        JsonArray accepted = new JsonArray();
        set.acceptedChangeIds().forEach(accepted::add);
        obj.add("acceptedChangeIds", accepted);
        return obj;
    }

    static List<ProposedChange> parseChanges(JsonObject args) {
        List<ProposedChange> out = new ArrayList<>();
        if (!args.has("changes") || !args.get("changes").isJsonArray()) {
            return out;
        }
        for (JsonElement elem : args.getAsJsonArray("changes")) {
            if (elem == null || !elem.isJsonObject()) {
                continue;
            }
            JsonObject c = elem.getAsJsonObject();
            String id = Schemas.str(c, "id");
            String type = Schemas.str(c, "type");
            String summary = Schemas.str(c, "summary");
            String targetId = Schemas.str(c, "targetId");
            JsonObject payload = c.has("payload") && c.get("payload").isJsonObject()
                    ? c.getAsJsonObject("payload").deepCopy()
                    : new JsonObject();
            out.add(new ProposedChange(id, type, summary, targetId, payload));
        }
        return out;
    }

    static List<Evidence> parseEvidence(JsonObject args) {
        List<Evidence> out = new ArrayList<>();
        if (!args.has("evidence") || !args.get("evidence").isJsonArray()) {
            return out;
        }
        for (JsonElement elem : args.getAsJsonArray("evidence")) {
            if (elem == null || !elem.isJsonObject()) {
                continue;
            }
            JsonObject e = elem.getAsJsonObject();
            out.add(new Evidence(Schemas.str(e, "kind"), Schemas.str(e, "reference")));
        }
        return out;
    }
}
