package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff.Added;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff.Match;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff.Removed;
import io.github.itech_mm.apiro.service.manifest.ManifestDiff.Updated;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.spec.Manifest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ManifestReimport {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^}]+)}");

    private record Fresh(Folder folder, RequestItem request) {
    }

    /**
     * A folder that directly holds requests linked to a manifest. {@code id} is the folder id, or the empty
     * string for requests that sit at the project root. {@code path} is the folder names from the root,
     * joined with " / ".
     */
    public record LinkedFolder(String id, String path, int requests) {
    }

    private ManifestReimport() {
    }

    /** Folders that directly hold manifest-linked requests, in project order. Used to let the user pick a scope. */
    public static List<LinkedFolder> linkedFolders(Project project) {
        List<LinkedFolder> result = new ArrayList<>();
        int atRoot = linkedCount(project.items());
        if (atRoot > 0) {
            result.add(new LinkedFolder("", "(project root)", atRoot));
        }
        collectFolders(project.items(), "", result);
        return result;
    }

    /** Compares the whole project: every linked request is a candidate for matching and for "removed". */
    public static ManifestDiff diff(Project project, Manifest manifest) {
        return diff(project, new ManifestDocument(manifest, ManifestExtras.EMPTY), null);
    }

    public static ManifestDiff diff(Project project, ManifestDocument document) {
        return diff(project, document, null);
    }

    /**
     * Compares the manifest with the linked requests whose direct parent is in {@code scope} (folder ids, with the
     * empty string for the project root). Linked requests in other folders are left out completely: they are not
     * matched, never reported as removed, and new requests are never placed into those folders. A null scope
     * means the whole project.
     */
    public static ManifestDiff diff(Project project, Manifest manifest, Set<String> scope) {
        return diff(project, new ManifestDocument(manifest, ManifestExtras.EMPTY), scope);
    }

    public static ManifestDiff diff(Project project, ManifestDocument document, Set<String> scope) {
        ManifestImporter.DetailedResult detailed = ManifestImporter.importDetailed(document, MockProfile.defaults());
        ManifestImporter.Result imported = detailed.result();
        List<String> warnings = new ArrayList<>(imported.warnings());
        List<Fresh> fresh = new ArrayList<>();
        for (Folder folder : imported.folders()) {
            for (ProjectItem item : folder.items()) {
                fresh.add(new Fresh(folder, (RequestItem) item));
            }
        }
        List<RequestItem> existing = new ArrayList<>();
        collect("", project.items(), scope, existing);

        Map<Integer, Integer> pairs = new LinkedHashMap<>();
        Map<Integer, Match> kinds = new LinkedHashMap<>();
        pass(existing, fresh, RequestItem::manifestEndpointId, Match.ID, pairs, kinds);
        pass(existing, fresh, ManifestReimport::route, Match.ROUTE, pairs, kinds);
        pass(existing, fresh, ManifestReimport::handler, Match.HANDLER, pairs, kinds);

        List<Updated> updated = new ArrayList<>();
        int unchanged = 0;
        for (Map.Entry<Integer, Integer> pair : pairs.entrySet()) {
            RequestItem old = existing.get(pair.getKey());
            Fresh next = fresh.get(pair.getValue());
            List<String> changes = new ArrayList<>();
            RequestItem refreshed = refreshed(old, next.request(), changes, warnings);
            if (changes.isEmpty()) {
                unchanged++;
            } else {
                updated.add(new Updated(old.id(), old.name(), kinds.get(pair.getKey()), changes, refreshed,
                        placeholders(next)));
            }
        }
        List<Added> added = new ArrayList<>();
        for (int i = 0; i < fresh.size(); i++) {
            if (!pairs.containsValue(i)) {
                Fresh entry = fresh.get(i);
                List<MockRule> endpointMocks = detailed.mocksByRequestId()
                        .getOrDefault(entry.request().id(), List.of());
                added.add(new Added(entry.request().manifestEndpointId(), entry.folder().name(), entry.request(),
                        placeholders(entry), entry.folder().auth(), endpointMocks));
            }
        }
        List<Removed> removed = new ArrayList<>();
        for (int i = 0; i < existing.size(); i++) {
            if (!pairs.containsKey(i)) {
                RequestItem old = existing.get(i);
                removed.add(new Removed(old.id(), old.name(), old.manifestEndpointId()));
            }
        }
        return new ManifestDiff(updated, added, removed, unchanged, warnings, scope);
    }

    public static Project apply(Project project, ManifestDiff diff, Set<String> accepted) {
        Set<String> outside = outsideScope(project, diff.scope());
        Project result = project;
        for (Updated entry : diff.updated()) {
            if (accepted.contains(entry.key()) && result.findItem(entry.requestId()).isPresent()) {
                result = ProjectTree.withRequest(result, entry.request());
                result = withVariables(result, ProjectTree.parentOf(result, entry.requestId()).orElse(""),
                        entry.variables());
            }
        }
        List<MockRule> addedMocks = new ArrayList<>();
        for (Added entry : diff.added()) {
            if (!accepted.contains(entry.key())) {
                continue;
            }
            Optional<String> target = linkedFolder(result.items(), entry.folderName(), outside);
            if (target.isEmpty()) {
                Folder folder = new Folder(null, entry.folderName(), entry.folderAuth(), null, entry.variables(), null,
                        List.of(entry.request()));
                result = ProjectTree.withAdded(result, "", folder);
            } else {
                result = ProjectTree.withAdded(result, target.get(), entry.request());
                result = withVariables(result, target.get(), entry.variables());
            }
            addedMocks.addAll(entry.mocks());
        }
        if (!addedMocks.isEmpty()) {
            List<MockRule> mocks = new ArrayList<>(result.mocks());
            mocks.addAll(addedMocks);
            result = result.withMocks(mocks);
        }
        return result;
    }

    public static Project applyAll(Project project, ManifestDiff diff) {
        return apply(project, diff, diff.applicableKeys());
    }

    private static void collect(String folderId, List<ProjectItem> items, Set<String> scope, List<RequestItem> into) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request && request.manifestEndpointId() != null) {
                if (scope == null || scope.contains(folderId)) {
                    into.add(request);
                }
            } else if (item instanceof Folder folder) {
                collect(folder.id(), folder.items(), scope, into);
            }
        }
    }

    private static int linkedCount(List<ProjectItem> items) {
        int count = 0;
        for (ProjectItem item : items) {
            if (item instanceof RequestItem request && request.manifestEndpointId() != null) {
                count++;
            }
        }
        return count;
    }

    private static void collectFolders(List<ProjectItem> items, String prefix, List<LinkedFolder> into) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                String path = prefix.isEmpty() ? folder.name() : prefix + " / " + folder.name();
                int own = linkedCount(folder.items());
                if (own > 0) {
                    into.add(new LinkedFolder(folder.id(), path, own));
                }
                collectFolders(folder.items(), path, into);
            }
        }
    }

    /** Ids of folders that hold linked requests but are not in the scope. Empty when the scope is the whole project. */
    private static Set<String> outsideScope(Project project, Set<String> scope) {
        Set<String> outside = new HashSet<>();
        if (scope != null) {
            for (LinkedFolder folder : linkedFolders(project)) {
                if (!scope.contains(folder.id())) {
                    outside.add(folder.id());
                }
            }
        }
        return outside;
    }

    private static void pass(List<RequestItem> existing, List<Fresh> fresh, Function<RequestItem, String> key, Match match,
            Map<Integer, Integer> pairs, Map<Integer, Match> kinds) {
        Map<String, List<Integer>> olds = new LinkedHashMap<>();
        for (int i = 0; i < existing.size(); i++) {
            String k = pairs.containsKey(i) ? null : key.apply(existing.get(i));
            if (k != null) {
                olds.computeIfAbsent(k, x -> new ArrayList<>()).add(i);
            }
        }
        Map<String, List<Integer>> news = new LinkedHashMap<>();
        Set<Integer> taken = new HashSet<>(pairs.values());
        for (int i = 0; i < fresh.size(); i++) {
            String k = taken.contains(i) ? null : key.apply(fresh.get(i).request());
            if (k != null) {
                news.computeIfAbsent(k, x -> new ArrayList<>()).add(i);
            }
        }
        for (Map.Entry<String, List<Integer>> entry : olds.entrySet()) {
            List<Integer> other = news.get(entry.getKey());
            if (other != null && other.size() == 1 && entry.getValue().size() == 1) {
                pairs.put(entry.getValue().get(0), other.get(0));
                kinds.put(entry.getValue().get(0), match);
            }
        }
    }

    private static String route(RequestItem request) {
        return request.imported() == null ? null : request.imported().routeKey();
    }

    private static String handler(RequestItem request) {
        return request.imported() == null ? null : request.imported().handlerKey();
    }

    private static RequestItem refreshed(RequestItem old, RequestItem next, List<String> changes,
            List<String> warnings) {
        ImportedSnapshot before = old.imported();
        ImportedSnapshot after = next.imported();
        boolean tracked = before != null && after != null;
        boolean anyMethod = after != null && ImportedSnapshot.ANY.equals(after.method());
        boolean sameMethod = tracked && before.method().equals(after.method());
        HttpMethod method = anyMethod || sameMethod ? old.method() : next.method();
        if (old.method() != method) {
            changes.add("Method " + old.method() + " to " + method);
        }
        String url = tracked && before.url().equals(after.url()) ? old.url() : next.url();
        if (!old.url().equals(url)) {
            changes.add("URL " + old.url() + " to " + url);
        }
        List<KeyValue> query = withMissing(old.query(), next.query(), "query parameter", changes);
        List<KeyValue> headers = withMissing(old.headers(), next.headers(), "header", changes);
        RequestBody body = body(old, next.body(), changes, warnings);
        if (tracked && body.equals(old.body())
                && !Objects.equals(before.bodySchemaHash(), after.bodySchemaHash())) {
            changes.add("Body schema changed, your body text was kept");
        }
        if (!Objects.equals(old.manifestEndpointId(), next.manifestEndpointId())) {
            changes.add("Linked endpoint is now " + next.manifestEndpointId());
        }
        if (before == null && changes.isEmpty()) {
            changes.add("Recorded the imported endpoint details");
        }
        return new RequestItem(old.id(), old.name(), method, url, query, headers, old.auth(), body,
                old.settings(), next.manifestEndpointId(), after, old.computed(), old.captures(),
                old.prerequisites());
    }

    private static List<KeyValue> withMissing(List<KeyValue> current, List<KeyValue> wanted, String what,
            List<String> changes) {
        List<KeyValue> result = new ArrayList<>(current);
        Set<String> keys = new HashSet<>();
        current.forEach(pair -> keys.add(pair.key()));
        for (KeyValue pair : wanted) {
            if (keys.add(pair.key())) {
                result.add(pair);
                changes.add("Added " + what + " " + pair.key());
            }
        }
        return result;
    }

    private static RequestBody body(RequestItem old, RequestBody wanted, List<String> changes, List<String> warnings) {
        RequestBody current = old.body();
        if (current.type() == BodyType.NONE && wanted.type() != BodyType.NONE) {
            changes.add("Added " + wanted.type() + " body");
            return wanted;
        }
        if (current.type() != wanted.type()) {
            warnings.add(old.name() + ": the endpoint body is now " + wanted.type() + ", your " + current.type()
                    + " body was kept");
            return current;
        }
        if (current.type() == BodyType.JSON && current.text().isBlank() && !wanted.text().isBlank()) {
            changes.add("Filled the empty JSON body");
            return new RequestBody(current.type(), wanted.text(), current.contentType(), current.charset(),
                    current.form(), current.parts(), current.filePath());
        }
        if (current.type() == BodyType.FORM) {
            List<KeyValue> form = withMissing(current.form(), wanted.form(), "form field", changes);
            return form.size() == current.form().size() ? current
                    : new RequestBody(current.type(), current.text(), current.contentType(), current.charset(), form,
                            current.parts(), current.filePath());
        }
        if (current.type() == BodyType.MULTIPART) {
            List<FormPart> parts = new ArrayList<>(current.parts());
            Set<String> names = new HashSet<>();
            current.parts().forEach(part -> names.add(part.name()));
            for (FormPart part : wanted.parts()) {
                if (names.add(part.name())) {
                    parts.add(part);
                    changes.add("Added multipart part " + part.name());
                }
            }
            return parts.size() == current.parts().size() ? current
                    : new RequestBody(current.type(), current.text(), current.contentType(), current.charset(),
                            current.form(), parts, current.filePath());
        }
        return current;
    }

    private static List<Variable> placeholders(Fresh entry) {
        Set<String> used = new HashSet<>();
        Matcher matcher = REFERENCE.matcher(entry.request().url());
        while (matcher.find()) {
            used.add(matcher.group(1));
        }
        List<Variable> result = new ArrayList<>();
        for (Variable variable : entry.folder().variables()) {
            if (used.contains(variable.key())) {
                result.add(variable);
            }
        }
        return result;
    }

    private static Optional<String> linkedFolder(List<ProjectItem> items, String name, Set<String> outside) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                boolean linked = folder.items().stream()
                        .anyMatch(child -> child instanceof RequestItem r && r.manifestEndpointId() != null);
                if (linked && !outside.contains(folder.id()) && folder.name().equals(name)) {
                    return Optional.of(folder.id());
                }
                Optional<String> nested = linkedFolder(folder.items(), name, outside);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }

    private static Project withVariables(Project project, String folderId, List<Variable> wanted) {
        if (folderId.isEmpty() || wanted.isEmpty()) {
            return project;
        }
        Optional<ProjectItem> found = project.findItem(folderId);
        if (found.isEmpty() || !(found.get() instanceof Folder folder)) {
            return project;
        }
        Set<String> keys = new HashSet<>();
        folder.variables().forEach(variable -> keys.add(variable.key()));
        List<Variable> merged = new ArrayList<>(folder.variables());
        for (Variable variable : wanted) {
            if (keys.add(variable.key())) {
                merged.add(variable);
            }
        }
        if (merged.size() == folder.variables().size()) {
            return project;
        }
        return ProjectTree.withFolder(project, folder.withVariables(merged));
    }
}
