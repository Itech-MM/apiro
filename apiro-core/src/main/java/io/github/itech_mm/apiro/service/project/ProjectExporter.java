package io.github.itech_mm.apiro.service.project;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.AtomicFiles;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.repository.SecretSplitter;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Filters, sanitizes, and serializes an Apiro {@link Project} into native {@code .apiro.json},
 * Postman Collection v2.1, or OpenAPI 3.0.3 JSON.
 */
public final class ProjectExporter {

    @FunctionalInterface
    public interface ProgressListener {
        ProgressListener NONE = (fraction, message) -> {
        };

        void onProgress(double fraction, String message);
    }

    public record ExportSummary(
            int requestCount,
            int folderCount,
            int scenarioCount,
            int mockCount,
            int environmentCount,
            int secretCount) {

        public String describe(ProjectExportOptions options) {
            List<String> parts = new ArrayList<>();
            parts.add(plural(requestCount, "request"));
            if (folderCount > 0) {
                parts.add(plural(folderCount, "folder"));
            }
            if (options == null || options.format() == ProjectTransferFormat.APIRO_JSON) {
                if (scenarioCount > 0) {
                    parts.add(plural(scenarioCount, "scenario"));
                }
                if (mockCount > 0) {
                    parts.add(plural(mockCount, "mock"));
                }
                if (environmentCount > 0) {
                    parts.add(plural(environmentCount, "environment"));
                }
            }
            return String.join(" · ", parts);
        }
    }

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final Pattern APIRO_VAR = Pattern.compile("\\$\\{([^}]+)}");
    private static final Pattern OPENAPI_PATH_PARAM = Pattern.compile("\\{([^/{}]+)}");
    private static final Pattern NON_SLUG = Pattern.compile("[^a-zA-Z0-9._-]+");

    private ProjectExporter() {
    }

    public static ExportSummary summarize(Project project, ProjectExportOptions options) {
        Objects.requireNonNull(project, "project");
        ProjectExportOptions opts = options == null ? ProjectExportOptions.defaults() : options;
        Project prepared = filterStructure(project, opts);
        int[] counts = new int[3]; // requests, folders, scenarios
        countItems(prepared.items(), counts);
        int secrets = countSecrets(prepared.environments());
        return new ExportSummary(
                counts[0],
                counts[1],
                counts[2],
                prepared.mocks().size(),
                prepared.environments().size(),
                secrets);
    }

    /**
     * Applies inclusion filters and secret redaction according to {@code options}.
     */
    public static Project prepare(Project project, ProjectExportOptions options) {
        Objects.requireNonNull(project, "project");
        ProjectExportOptions opts = options == null ? ProjectExportOptions.defaults() : options;
        Project filtered = filterStructure(project, opts);
        if (opts.includeSecrets()) {
            return filtered;
        }
        return SecretSplitter.split(filtered, LocalState.empty()).project();
    }

    public static String exportToString(Project project, ProjectExportOptions options) {
        return exportToString(project, options, ProgressListener.NONE, () -> false);
    }

    public static String exportToString(Project project, ProjectExportOptions options,
                                        ProgressListener progress, BooleanSupplier cancelled) {
        Objects.requireNonNull(project, "project");
        ProjectExportOptions opts = options == null ? ProjectExportOptions.defaults() : options;
        ProgressListener listener = progress == null ? ProgressListener.NONE : progress;
        BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;

        checkCancelled(cancelCheck);
        listener.onProgress(0.15, "Filtering project contents...");
        Project prepared = prepare(project, opts);

        checkCancelled(cancelCheck);
        listener.onProgress(0.55, "Serializing " + opts.format().displayName() + "...");
        String output = switch (opts.format()) {
            case APIRO_JSON -> ProjectJson.toJson(prepared);
            case POSTMAN_V21 -> toPostmanJson(prepared, opts.includeSecrets());
            case OPENAPI_30 -> toOpenApiJson(prepared);
        };

        checkCancelled(cancelCheck);
        listener.onProgress(0.90, "Finalizing export...");
        return output;
    }

    public static ExportSummary exportToFile(Project project, ProjectExportOptions options, Path destination,
                                             ProgressListener progress, BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(destination, "destination");
        ProjectExportOptions opts = options == null ? ProjectExportOptions.defaults() : options;
        ProgressListener listener = progress == null ? ProgressListener.NONE : progress;
        BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;

        ExportSummary summary = summarize(project, opts);
        String content = exportToString(project, opts, listener, cancelCheck);
        checkCancelled(cancelCheck);
        listener.onProgress(0.95, "Writing " + destination.getFileName() + "...");
        AtomicFiles.write(destination, content);
        listener.onProgress(1.0, "Export complete.");
        return summary;
    }

    public static String suggestedFileName(Project project, ProjectTransferFormat format) {
        ProjectTransferFormat fmt = format == null ? ProjectTransferFormat.APIRO_JSON : format;
        String rawName = project == null || project.name() == null ? "" : project.name().trim();
        String slug = NON_SLUG.matcher(rawName.toLowerCase(Locale.ROOT)).replaceAll("-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            slug = "apiro-project";
        }
        return slug + fmt.extension();
    }

    private static Project filterStructure(Project project, ProjectExportOptions opts) {
        List<ProjectItem> items = opts.includeScenarios()
                ? project.items()
                : stripScenarios(project.items());

        List<Environment> environments = new ArrayList<>();
        if (opts.includeEnvironments()) {
            for (Environment env : project.environments()) {
                if (opts.includesEnvironment(env.id())) {
                    environments.add(env);
                }
            }
        }

        List<MockRule> mocks = opts.includeMocks() ? project.mocks() : List.of();
        MockProfile profile = opts.includeMocks() ? project.mockProfile() : MockProfile.defaults();

        return new Project(
                project.format(),
                project.version(),
                project.id(),
                project.name(),
                project.description(),
                project.settings(),
                project.auth(),
                project.headers(),
                project.variables(),
                environments,
                items,
                project.computed(),
                project.prerequisites(),
                mocks,
                profile);
    }

    private static List<ProjectItem> stripScenarios(List<ProjectItem> items) {
        List<ProjectItem> kept = new ArrayList<>();
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem) {
                continue;
            }
            if (item instanceof Folder folder) {
                kept.add(new Folder(
                        folder.id(),
                        folder.name(),
                        folder.auth(),
                        folder.headers(),
                        folder.variables(),
                        folder.settings(),
                        stripScenarios(folder.items()),
                        folder.computed(),
                        folder.prerequisites()));
            } else {
                kept.add(item);
            }
        }
        return kept;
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

    private static int countSecrets(List<Environment> environments) {
        int count = 0;
        for (Environment env : environments) {
            for (Variable v : env.variables()) {
                if (v.secret() && !v.value().isEmpty()) {
                    count++;
                }
            }
        }
        return count;
    }

    // --- Postman Collection v2.1 Export ---

    private static String toPostmanJson(Project project, boolean includeSecrets) {
        JsonObject root = new JsonObject();
        JsonObject info = new JsonObject();
        info.addProperty("name", project.name().isBlank() ? "Apiro Project" : project.name());
        if (!project.description().isBlank()) {
            info.addProperty("description", project.description());
        }
        info.addProperty("schema", "https://schema.getpostman.com/json/collection/v2.1.0/collection.json");
        root.add("info", info);

        JsonObject projectAuth = toPostmanAuth(project.auth(), includeSecrets);
        if (projectAuth != null) {
            root.add("auth", projectAuth);
        }

        JsonArray variables = new JsonArray();
        for (Variable v : project.variables()) {
            JsonObject varObj = new JsonObject();
            varObj.addProperty("key", v.key());
            varObj.addProperty("value", (!includeSecrets && v.secret()) ? "" : v.value());
            if (!v.enabled()) {
                varObj.addProperty("disabled", true);
            }
            variables.add(varObj);
        }
        if (!variables.isEmpty()) {
            root.add("variable", variables);
        }

        root.add("item", toPostmanItems(project.items(), includeSecrets));
        return PRETTY_GSON.toJson(root);
    }

    private static JsonArray toPostmanItems(List<ProjectItem> items, boolean includeSecrets) {
        JsonArray arr = new JsonArray();
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                JsonObject folderObj = new JsonObject();
                folderObj.addProperty("name", folder.name());
                JsonObject folderAuth = toPostmanAuth(folder.auth(), includeSecrets);
                if (folderAuth != null) {
                    folderObj.add("auth", folderAuth);
                }
                folderObj.add("item", toPostmanItems(folder.items(), includeSecrets));
                arr.add(folderObj);
            } else if (item instanceof RequestItem req) {
                arr.add(toPostmanRequestItem(req, includeSecrets));
            }
        }
        return arr;
    }

    private static JsonObject toPostmanRequestItem(RequestItem req, boolean includeSecrets) {
        JsonObject itemObj = new JsonObject();
        itemObj.addProperty("name", req.name().isBlank() ? req.url() : req.name());

        JsonObject requestObj = new JsonObject();
        requestObj.addProperty("method", req.method().name());

        JsonObject authObj = toPostmanAuth(req.auth(), includeSecrets);
        if (authObj != null) {
            requestObj.add("auth", authObj);
        }

        JsonArray headers = new JsonArray();
        for (KeyValue kv : req.headers()) {
            JsonObject h = new JsonObject();
            h.addProperty("key", kv.key());
            h.addProperty("value", toPostmanVarSyntax(kv.value()));
            if (!kv.enabled()) {
                h.addProperty("disabled", true);
            }
            headers.add(h);
        }
        requestObj.add("header", headers);

        requestObj.add("url", toPostmanUrl(req.url(), req.query()));

        JsonObject body = toPostmanBody(req.body());
        if (body != null) {
            requestObj.add("body", body);
        }

        itemObj.add("request", requestObj);
        itemObj.add("response", new JsonArray());
        return itemObj;
    }

    private static JsonObject toPostmanUrl(String rawUrl, List<KeyValue> query) {
        String converted = toPostmanVarSyntax(rawUrl == null ? "" : rawUrl);
        JsonObject urlObj = new JsonObject();
        StringBuilder fullRaw = new StringBuilder(converted);
        JsonArray queryArr = new JsonArray();
        boolean hasQ = converted.contains("?");
        for (KeyValue q : query) {
            JsonObject qObj = new JsonObject();
            qObj.addProperty("key", q.key());
            qObj.addProperty("value", toPostmanVarSyntax(q.value()));
            if (!q.enabled()) {
                qObj.addProperty("disabled", true);
            } else if (!q.key().isBlank()) {
                fullRaw.append(hasQ ? '&' : '?').append(q.key()).append('=').append(toPostmanVarSyntax(q.value()));
                hasQ = true;
            }
            queryArr.add(qObj);
        }
        urlObj.addProperty("raw", fullRaw.toString());
        if (!queryArr.isEmpty()) {
            urlObj.add("query", queryArr);
        }
        return urlObj;
    }

    private static JsonObject toPostmanBody(RequestBody body) {
        if (body == null || body.type() == BodyType.NONE) {
            return null;
        }
        JsonObject out = new JsonObject();
        switch (body.type()) {
            case JSON, XML, TEXT, HTML -> {
                out.addProperty("mode", "raw");
                out.addProperty("raw", toPostmanVarSyntax(body.text()));
                JsonObject options = new JsonObject();
                JsonObject rawOpt = new JsonObject();
                rawOpt.addProperty("language", switch (body.type()) {
                    case JSON -> "json";
                    case XML -> "xml";
                    case HTML -> "html";
                    default -> "text";
                });
                options.add("raw", rawOpt);
                out.add("options", options);
            }
            case FORM -> {
                out.addProperty("mode", "urlencoded");
                JsonArray arr = new JsonArray();
                for (KeyValue kv : body.form()) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("key", kv.key());
                    entry.addProperty("value", toPostmanVarSyntax(kv.value()));
                    entry.addProperty("type", "text");
                    if (!kv.enabled()) {
                        entry.addProperty("disabled", true);
                    }
                    arr.add(entry);
                }
                out.add("urlencoded", arr);
            }
            case MULTIPART -> {
                out.addProperty("mode", "formdata");
                JsonArray arr = new JsonArray();
                for (FormPart part : body.parts()) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("key", part.name());
                    if (part.kind() == PartKind.FILE) {
                        entry.addProperty("type", "file");
                        entry.addProperty("src", part.filePath());
                    } else {
                        entry.addProperty("type", "text");
                        entry.addProperty("value", toPostmanVarSyntax(part.value()));
                    }
                    if (!part.enabled()) {
                        entry.addProperty("disabled", true);
                    }
                    arr.add(entry);
                }
                out.add("formdata", arr);
            }
            case BINARY -> {
                out.addProperty("mode", "file");
                JsonObject fileObj = new JsonObject();
                fileObj.addProperty("src", body.filePath());
                out.add("file", fileObj);
            }
            case NONE -> {
                return null;
            }
        }
        return out;
    }

    private static JsonObject toPostmanAuth(AuthConfig auth, boolean includeSecrets) {
        if (auth == null || auth.type() == AuthType.INHERIT || auth.type() == AuthType.NONE) {
            return null;
        }
        JsonObject out = new JsonObject();
        switch (auth.type()) {
            case BEARER -> {
                out.addProperty("type", "bearer");
                JsonArray arr = new JsonArray();
                arr.add(postmanAuthParam("token", sanitizeAuthValue(auth.token(), includeSecrets)));
                out.add("bearer", arr);
            }
            case BASIC -> {
                out.addProperty("type", "basic");
                JsonArray arr = new JsonArray();
                arr.add(postmanAuthParam("username", toPostmanVarSyntax(auth.username())));
                arr.add(postmanAuthParam("password", sanitizeAuthValue(auth.password(), includeSecrets)));
                out.add("basic", arr);
            }
            case API_KEY -> {
                out.addProperty("type", "apikey");
                JsonArray arr = new JsonArray();
                arr.add(postmanAuthParam("key", auth.keyName()));
                arr.add(postmanAuthParam("value", sanitizeAuthValue(auth.keyValue(), includeSecrets)));
                arr.add(postmanAuthParam("in", "header"));
                out.add("apikey", arr);
            }
            default -> {
                return null;
            }
        }
        return out;
    }

    private static JsonObject postmanAuthParam(String key, String value) {
        JsonObject obj = new JsonObject();
        obj.addProperty("key", key);
        obj.addProperty("value", value == null ? "" : value);
        obj.addProperty("type", "string");
        return obj;
    }

    private static String sanitizeAuthValue(String raw, boolean includeSecrets) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (includeSecrets || APIRO_VAR.matcher(raw).find()) {
            return toPostmanVarSyntax(raw);
        }
        return "";
    }

    private static String toPostmanVarSyntax(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return APIRO_VAR.matcher(text).replaceAll("{{$1}}");
    }

    // --- OpenAPI 3.0.3 Export ---

    private static String toOpenApiJson(Project project) {
        JsonObject root = new JsonObject();
        root.addProperty("openapi", "3.0.3");

        JsonObject info = new JsonObject();
        info.addProperty("title", project.name().isBlank() ? "Apiro Project" : project.name());
        if (!project.description().isBlank()) {
            info.addProperty("description", project.description());
        }
        info.addProperty("version", "1.0.0");
        root.add("info", info);

        String baseUrl = detectBaseUrl(project);
        if (!baseUrl.isBlank()) {
            JsonArray servers = new JsonArray();
            JsonObject server = new JsonObject();
            server.addProperty("url", baseUrl);
            servers.add(server);
            root.add("servers", servers);
        }

        JsonObject paths = new JsonObject();
        List<TaggedRequest> collected = new ArrayList<>();
        collectTaggedRequests(project.items(), "", collected);

        for (TaggedRequest tagged : collected) {
            RequestItem req = tagged.request();
            String pathKey = extractOpenApiPath(req.url());
            JsonObject pathItem = paths.has(pathKey)
                    ? paths.getAsJsonObject(pathKey)
                    : new JsonObject();

            String methodKey = req.method().name().toLowerCase(Locale.ROOT);
            JsonObject op = new JsonObject();
            if (!req.name().isBlank()) {
                op.addProperty("summary", req.name());
            }
            if (!tagged.folderTag().isBlank()) {
                JsonArray tags = new JsonArray();
                tags.add(tagged.folderTag());
                op.add("tags", tags);
            }

            JsonArray parameters = buildOpenApiParameters(pathKey, req);
            if (!parameters.isEmpty()) {
                op.add("parameters", parameters);
            }

            JsonObject requestBody = buildOpenApiRequestBody(req.body());
            if (requestBody != null) {
                op.add("requestBody", requestBody);
            }

            JsonObject responses = new JsonObject();
            JsonObject ok = new JsonObject();
            ok.addProperty("description", "Successful response");
            responses.add("200", ok);
            op.add("responses", responses);

            pathItem.add(methodKey, op);
            paths.add(pathKey, pathItem);
        }
        root.add("paths", paths);
        return PRETTY_GSON.toJson(root);
    }

    private record TaggedRequest(String folderTag, RequestItem request) {
    }

    private static void collectTaggedRequests(List<ProjectItem> items, String folderName, List<TaggedRequest> out) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                out.add(new TaggedRequest(folderName, req));
            } else if (item instanceof Folder folder) {
                String tag = folderName.isBlank() ? folder.name() : folderName + " / " + folder.name();
                collectTaggedRequests(folder.items(), tag, out);
            }
        }
    }

    private static String detectBaseUrl(Project project) {
        for (Variable v : project.variables()) {
            if (v.enabled() && "baseUrl".equalsIgnoreCase(v.key()) && !v.value().isBlank()) {
                return v.value().trim();
            }
        }
        for (Environment env : project.environments()) {
            for (Variable v : env.variables()) {
                if (v.enabled() && "baseUrl".equalsIgnoreCase(v.key()) && !v.value().isBlank()) {
                    return v.value().trim();
                }
            }
        }
        return "";
    }

    private static String extractOpenApiPath(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "/";
        }
        String cleaned = rawUrl.trim();
        int q = cleaned.indexOf('?');
        if (q >= 0) {
            cleaned = cleaned.substring(0, q);
        }
        // Strip leading ${baseUrl} or scheme://host
        if (cleaned.startsWith("${baseUrl}")) {
            cleaned = cleaned.substring("${baseUrl}".length());
        } else if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            try {
                URI uri = URI.create(cleaned.replace("${", "__").replace("}", "__"));
                cleaned = uri.getRawPath();
                if (cleaned != null) {
                    cleaned = cleaned.replaceAll("__([^_]+)__", "{$1}");
                }
            } catch (IllegalArgumentException ignored) {
                int slash = cleaned.indexOf('/', cleaned.indexOf("://") + 3);
                cleaned = slash >= 0 ? cleaned.substring(slash) : "/";
            }
        }
        if (cleaned == null || cleaned.isBlank()) {
            return "/";
        }
        cleaned = APIRO_VAR.matcher(cleaned).replaceAll("{$1}");
        if (!cleaned.startsWith("/")) {
            cleaned = "/" + cleaned;
        }
        return cleaned;
    }

    private static JsonArray buildOpenApiParameters(String pathKey, RequestItem req) {
        JsonArray params = new JsonArray();
        Set<String> seenPath = new LinkedHashSet<>();
        Matcher pathMatcher = OPENAPI_PATH_PARAM.matcher(pathKey);
        while (pathMatcher.find()) {
            String name = pathMatcher.group(1);
            if (seenPath.add(name)) {
                JsonObject p = new JsonObject();
                p.addProperty("name", name);
                p.addProperty("in", "path");
                p.addProperty("required", true);
                JsonObject schema = new JsonObject();
                schema.addProperty("type", "string");
                p.add("schema", schema);
                params.add(p);
            }
        }
        for (KeyValue q : req.query()) {
            if (!q.enabled() || q.key().isBlank()) {
                continue;
            }
            JsonObject p = new JsonObject();
            p.addProperty("name", q.key());
            p.addProperty("in", "query");
            p.addProperty("required", false);
            JsonObject schema = new JsonObject();
            schema.addProperty("type", "string");
            if (!q.value().isBlank()) {
                schema.addProperty("example", q.value());
            }
            p.add("schema", schema);
            params.add(p);
        }
        for (KeyValue h : req.headers()) {
            if (!h.enabled() || h.key().isBlank()) {
                continue;
            }
            String lower = h.key().toLowerCase(Locale.ROOT);
            if ("content-type".equals(lower) || "authorization".equals(lower) || "accept".equals(lower)) {
                continue;
            }
            JsonObject p = new JsonObject();
            p.addProperty("name", h.key());
            p.addProperty("in", "header");
            p.addProperty("required", false);
            JsonObject schema = new JsonObject();
            schema.addProperty("type", "string");
            p.add("schema", schema);
            params.add(p);
        }
        return params;
    }

    private static JsonObject buildOpenApiRequestBody(RequestBody body) {
        if (body == null || body.type() == BodyType.NONE) {
            return null;
        }
        String mime = body.effectiveContentType();
        if (mime.isBlank()) {
            mime = "application/octet-stream";
        }
        JsonObject mediaType = new JsonObject();
        JsonObject schema = new JsonObject();
        if (body.type() == BodyType.JSON && !body.text().isBlank()) {
            try {
                JsonElement example = JsonParser.parseString(body.text());
                mediaType.add("example", example);
                schema.addProperty("type", example.isJsonArray() ? "array" : "object");
            } catch (JsonParseException ignored) {
                schema.addProperty("type", "object");
            }
        } else if (body.type() == BodyType.FORM || body.type() == BodyType.MULTIPART) {
            schema.addProperty("type", "object");
            JsonObject props = new JsonObject();
            if (body.type() == BodyType.FORM) {
                for (KeyValue kv : body.form()) {
                    if (kv.enabled() && !kv.key().isBlank()) {
                        JsonObject field = new JsonObject();
                        field.addProperty("type", "string");
                        props.add(kv.key(), field);
                    }
                }
            } else {
                for (FormPart part : body.parts()) {
                    if (part.enabled() && !part.name().isBlank()) {
                        JsonObject field = new JsonObject();
                        field.addProperty("type", "string");
                        if (part.kind() == PartKind.FILE) {
                            field.addProperty("format", "binary");
                        }
                        props.add(part.name(), field);
                    }
                }
            }
            schema.add("properties", props);
        } else {
            schema.addProperty("type", "string");
            if (body.type() == BodyType.BINARY) {
                schema.addProperty("format", "binary");
            }
        }
        mediaType.add("schema", schema);

        JsonObject content = new JsonObject();
        content.add(mime, mediaType);
        JsonObject reqBody = new JsonObject();
        reqBody.add("content", content);
        return reqBody;
    }

    private static String plural(int count, String word) {
        return count + " " + (count == 1 ? word : word + "s");
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Export cancelled");
        }
    }
}
