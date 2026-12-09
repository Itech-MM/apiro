package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import io.github.itech_mm.apiro.spec.AccessLevel;
import io.github.itech_mm.apiro.spec.Application;
import io.github.itech_mm.apiro.spec.Authentication;
import io.github.itech_mm.apiro.spec.Authorization;
import io.github.itech_mm.apiro.spec.Endpoint;
import io.github.itech_mm.apiro.spec.Manifest;
import io.github.itech_mm.apiro.spec.Parameter;
import io.github.itech_mm.apiro.spec.ParameterLocation;
import io.github.itech_mm.apiro.spec.Schema;
import io.github.itech_mm.apiro.spec.SchemaType;
import io.github.itech_mm.apiro.spec.Security;
import io.github.itech_mm.apiro.spec.SecurityStatus;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ManifestImporter {

    public static final String BASE_URL_VARIABLE = "baseUrl";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^/{}]+)}");
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Za-z0-9_.\\-]+");
    private static final String DEFAULT_GROUP = "Endpoints";

    public record Result(List<Folder> folders, List<String> warnings, int requestCount, Set<String> anyMethodIds,
                         List<MockRule> mocks, MockProfile profile) {

        public Result(List<Folder> folders, List<String> warnings, int requestCount, Set<String> anyMethodIds,
                      List<MockRule> mocks) {
            this(folders, warnings, requestCount, anyMethodIds, mocks, MockProfile.defaults());
        }

        public Result(List<Folder> folders, List<String> warnings, int requestCount, Set<String> anyMethodIds) {
            this(folders, warnings, requestCount, anyMethodIds, List.of(), MockProfile.defaults());
        }

        public Result {
            folders = List.copyOf(folders);
            warnings = List.copyOf(warnings);
            anyMethodIds = Set.copyOf(anyMethodIds);
            mocks = mocks == null ? List.of() : List.copyOf(mocks);
            profile = profile == null ? MockProfile.defaults() : profile;
        }
    }

    record DetailedResult(Result result, Map<String, List<MockRule>> mocksByRequestId) {
    }

    private record IndexedEndpoint(int index, Endpoint endpoint) {
    }

    private ManifestImporter() {
    }

    public static Result importManifest(Manifest manifest) {
        return importManifest(new ManifestDocument(manifest, ManifestExtras.EMPTY), MockProfile.defaults());
    }

    public static Result importManifest(ManifestDocument document) {
        return importManifest(document, MockProfile.defaults());
    }

    public static Result importManifest(ManifestDocument document, MockProfile profile) {
        return importDetailed(document, profile).result();
    }

    static DetailedResult importDetailed(ManifestDocument document, MockProfile profile) {
        Manifest manifest = document.manifest();
        ManifestExtras extras = document.extras();
        List<String> warnings = new ArrayList<>();
        Map<String, List<IndexedEndpoint>> groups = new LinkedHashMap<>();
        String fallbackGroup = fallbackGroup(manifest.getApplication());
        Set<String> anyMethodIds = new HashSet<>();
        List<Endpoint> endpoints = manifest.getEndpoints();
        for (int i = 0; i < endpoints.size(); i++) {
            Endpoint endpoint = endpoints.get(i);
            String problem = unusable(endpoint);
            if (problem != null) {
                warnings.add("Skipped " + label(endpoint) + ": " + problem);
                continue;
            }
            if (isAnyMethod(endpoint)) {
                warnings.add("ANY " + endpoint.getPath() + ": accepts any method, imported as GET");
                if (!isBlank(endpoint.getId())) {
                    anyMethodIds.add(endpoint.getId());
                }
            }
            String group = isBlank(endpoint.getGroup()) ? fallbackGroup : endpoint.getGroup();
            groups.computeIfAbsent(group, key -> new ArrayList<>()).add(new IndexedEndpoint(i, endpoint));
        }
        String prefix = prefix(manifest.getApplication());
        MockProfile seededProfile = ManifestMockGenerator.seedProfile(profile, extras.errors(), manifest.getSchemas(),
                warnings);
        List<Folder> folders = new ArrayList<>();
        List<MockRule> mocks = new ArrayList<>();
        Map<String, List<MockRule>> mocksByRequestId = new LinkedHashMap<>();
        int count = 0;
        boolean anyGeneratedMocks = false;
        for (Map.Entry<String, List<IndexedEndpoint>> group : groups.entrySet()) {
            List<MockRule> folderMocks = new ArrayList<>();
            Folder folder = folder(group.getKey(), group.getValue(), prefix, manifest.getSchemas(), extras,
                    seededProfile, warnings, folderMocks, mocksByRequestId);
            folders.add(folder);
            mocks.addAll(folderMocks);
            if (!folderMocks.isEmpty()) {
                anyGeneratedMocks = true;
            }
            count += group.getValue().size();
        }
        if (anyGeneratedMocks) {
            for (int i = 0; i < extras.errors().size(); i++) {
                DeclaredError err = extras.errors().get(i);
                if (err.status() == null) {
                    String errLabel = err.exception().isBlank() ? "error-" + (i + 1) : err.exception();
                    warnings.add("Global error handler " + errLabel
                            + " has unknown status; generated cases default to 500 (set it in Mocks)");
                }
            }
        }
        return new DetailedResult(new Result(folders, warnings, count, anyMethodIds, mocks, seededProfile),
                Map.copyOf(mocksByRequestId));
    }

    public static boolean hasBaseUrl(Project project) {
        boolean inProject = project.variables().stream()
                .anyMatch(v -> v.enabled() && v.key().equals(BASE_URL_VARIABLE));
        return inProject || project.environments().stream().anyMatch(e -> e.find(BASE_URL_VARIABLE).isPresent());
    }

    public static Project withBaseUrl(Project project, String baseUrl) {
        if (isBlank(baseUrl) || hasBaseUrl(project)) {
            return project;
        }
        List<Variable> variables = new ArrayList<>(project.variables());
        variables.add(Variable.of(BASE_URL_VARIABLE, baseUrl.trim()));
        return project.withVariables(variables);
    }

    public static Project addTo(Project project, Result result) {
        Project updated = project;
        for (Folder folder : result.folders()) {
            updated = ProjectTree.withAdded(updated, "", folder);
        }
        if (!result.mocks().isEmpty()) {
            List<MockRule> nextMocks = new ArrayList<>(updated.mocks());
            nextMocks.addAll(result.mocks());
            updated = updated.withMocks(nextMocks);
        }
        if (!result.profile().equals(updated.mockProfile())) {
            updated = updated.withMockProfile(result.profile());
        }
        return updated;
    }

    private static Folder folder(String name, List<IndexedEndpoint> endpoints, String prefix,
                                 Map<String, Schema> schemas, ManifestExtras extras, MockProfile profile,
                                 List<String> warnings, List<MockRule> mocks,
                                 Map<String, List<MockRule>> mocksByRequestId) {
        Map<String, Variable> variables = new LinkedHashMap<>();
        Set<String> usedNames = new HashSet<>();
        List<Endpoint> rawEndpoints = endpoints.stream().map(IndexedEndpoint::endpoint).toList();
        AuthType folderAuth = folderAuth(name, rawEndpoints, warnings);
        List<ProjectItem> items = new ArrayList<>();
        int skippedCookies = 0;
        for (IndexedEndpoint indexed : endpoints) {
            Endpoint endpoint = indexed.endpoint();
            skippedCookies += (int) endpoint.getParameters().stream()
                    .filter(p -> ParameterLocation.COOKIE.equals(p.getIn())).count();
            String url = "${" + BASE_URL_VARIABLE + "}" + prefix + url(endpoint.getPath(), variables, warnings, endpoint);
            List<DeclaredResponse> responses = extras.responsesAt(indexed.index());
            String responseSchemaHash = ManifestMockGenerator.responseSchemaHash(responses, schemas);
            RequestItem request = new RequestItem(null, uniqueName(endpoint, usedNames),
                    method(endpoint),
                    url, pairs(endpoint, ParameterLocation.QUERY), pairs(endpoint, ParameterLocation.HEADER),
                    requestAuth(endpoint, folderAuth), body(endpoint, schemas), null,
                    isBlank(endpoint.getId()) ? null : endpoint.getId(),
                    isBlank(endpoint.getId()) ? null : snapshot(endpoint, url, schemas, responseSchemaHash, responses));
            items.add(request);
            List<MockRule> generated = ManifestMockGenerator.generateForEndpoint(endpoint, responses, extras.errors(),
                    prefix, schemas, profile, warnings);
            if (!generated.isEmpty()) {
                mocks.addAll(generated);
                mocksByRequestId.put(request.id(), generated);
            }
        }
        if (skippedCookies > 0) {
            warnings.add(name + ": " + skippedCookies + " cookie parameter(s) were not imported");
        }
        AuthConfig auth = folderAuth == null ? null : placeholder(folderAuth);
        return new Folder(null, name, auth, null, new ArrayList<>(variables.values()), null, items);
    }

    private static ImportedSnapshot snapshot(Endpoint endpoint, String url, Map<String, Schema> schemas,
                                             String responseSchemaHash, List<DeclaredResponse> responses) {
        List<ImportedSnapshot.Parameter> parameters = new ArrayList<>();
        for (Parameter parameter : endpoint.getParameters()) {
            parameters.add(new ImportedSnapshot.Parameter(parameter.getName(), parameter.getIn(),
                    parameter.isRequired(), SchemaFingerprint.of(parameter.getSchema(), schemas)));
        }
        ImportedSnapshot.Handler handler = endpoint.getHandler() == null ? null
                : new ImportedSnapshot.Handler(endpoint.getHandler().getClassName(),
                        endpoint.getHandler().getMethodName(), endpoint.getHandler().getParameterTypes());
        String bodyContentType = endpoint.getBody() == null ? null : endpoint.getBody().getContentType();
        String bodySchemaHash = endpoint.getBody() == null ? null
                : SchemaFingerprint.of(endpoint.getBody().getSchema(), schemas);
        Map<String, ImportedSnapshot.ResponseSchema> responseSchemas = responseContracts(responses, schemas);
        return new ImportedSnapshot(endpoint.getMethod().toUpperCase(Locale.ROOT), endpoint.getPath(), url, handler,
                parameters, bodyContentType, bodySchemaHash, responseSchemaHash, responseSchemas);
    }

    private static Map<String, ImportedSnapshot.ResponseSchema> responseContracts(List<DeclaredResponse> responses,
                                                                                Map<String, Schema> schemas) {
        if (responses == null || responses.isEmpty()) {
            return Map.of();
        }
        Map<String, ImportedSnapshot.ResponseSchema> contracts = new LinkedHashMap<>();
        for (DeclaredResponse response : responses) {
            if (response.status() == null) {
                continue;
            }
            String key = String.valueOf(response.status());
            if (!contracts.containsKey(key)) {
                ImportedSnapshot.ResponseSchema converted = toResponseSchema(response.schema(), schemas,
                        new HashSet<>(), 0);
                contracts.put(key, converted != null
                        ? converted
                        : new ImportedSnapshot.ResponseSchema(SchemaType.ANY, true, List.of(), Map.of(), null));
            }
        }
        return contracts;
    }

    private static ImportedSnapshot.ResponseSchema toResponseSchema(Schema schema, Map<String, Schema> schemas,
                                                                    Set<String> active, int depth) {
        if (schema == null || depth > 5) {
            return null;
        }
        if (schema.getRef() != null) {
            String ref = schema.getRef();
            Schema target = schemas == null ? null : schemas.get(ref);
            if (target == null || !active.add(ref)) {
                return null;
            }
            try {
                return toResponseSchema(target, schemas, active, depth + 1);
            } finally {
                active.remove(ref);
            }
        }
        String type = schema.getType() == null || schema.getType().isBlank() ? SchemaType.ANY : schema.getType();
        boolean nullable = Boolean.TRUE.equals(schema.getNullable());
        List<String> required = schema.getRequired() == null ? List.of() : List.copyOf(schema.getRequired());
        Map<String, ImportedSnapshot.ResponseSchema> properties = new LinkedHashMap<>();
        if (schema.getProperties() != null) {
            for (Map.Entry<String, Schema> entry : schema.getProperties().entrySet()) {
                ImportedSnapshot.ResponseSchema prop = toResponseSchema(entry.getValue(), schemas, active, depth + 1);
                if (prop != null) {
                    properties.put(entry.getKey(), prop);
                }
            }
        }
        ImportedSnapshot.ResponseSchema items = toResponseSchema(schema.getItems(), schemas, active, depth + 1);
        return new ImportedSnapshot.ResponseSchema(type, nullable, required, properties, items);
    }

    private static String unusable(Endpoint endpoint) {
        if (endpoint == null) {
            return "empty endpoint";
        }
        if (isBlank(endpoint.getPath())) {
            return "no path";
        }
        if (isBlank(endpoint.getMethod())) {
            return "no method";
        }
        try {
            method(endpoint);
        } catch (IllegalArgumentException error) {
            return "unsupported method " + endpoint.getMethod();
        }
        return null;
    }

    private static boolean isAnyMethod(Endpoint endpoint) {
        return Endpoint.ANY_METHOD.equalsIgnoreCase(endpoint.getMethod());
    }

    private static HttpMethod method(Endpoint endpoint) {
        return isAnyMethod(endpoint) ? HttpMethod.GET
                : HttpMethod.valueOf(endpoint.getMethod().toUpperCase(Locale.ROOT));
    }

    private static String label(Endpoint endpoint) {
        if (endpoint == null) {
            return "an endpoint";
        }
        if (!isBlank(endpoint.getId())) {
            return endpoint.getId();
        }
        return (endpoint.getMethod() == null ? "?" : endpoint.getMethod()) + " "
                + (endpoint.getPath() == null ? "?" : endpoint.getPath());
    }

    private static String fallbackGroup(Application application) {
        return application == null || isBlank(application.getName()) ? DEFAULT_GROUP : application.getName();
    }

    private static String prefix(Application application) {
        if (application == null) {
            return "";
        }
        return slashed(application.getContextPath()) + slashed(application.getServletPath());
    }

    private static String slashed(String value) {
        if (isBlank(value)) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    private static String url(String path, Map<String, Variable> variables, List<String> warnings, Endpoint endpoint) {
        String rooted = path.startsWith("/") ? path : "/" + path;
        Matcher matcher = PLACEHOLDER.matcher(rooted);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (VARIABLE_NAME.matcher(name).matches()) {
                variables.computeIfAbsent(name, key -> Variable.of(key, ""));
                matcher.appendReplacement(result, Matcher.quoteReplacement("${" + name + "}"));
            } else {
                warnings.add(label(endpoint) + ": path parameter \"" + name + "\" is not a valid variable name");
                matcher.appendReplacement(result, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String uniqueName(Endpoint endpoint, Set<String> used) {
        String method = endpoint.getMethod().toUpperCase(Locale.ROOT);
        String base = isBlank(endpoint.getName()) ? method + " " + endpoint.getPath() : endpoint.getName();
        String candidate = base;
        if (!used.add(candidate)) {
            candidate = base + " " + method;
            int number = 2;
            while (!used.add(candidate)) {
                candidate = base + " " + method + " " + number++;
            }
        }
        return candidate;
    }

    private static List<KeyValue> pairs(Endpoint endpoint, String location) {
        List<KeyValue> result = new ArrayList<>();
        for (Parameter parameter : endpoint.getParameters()) {
            if (location.equals(parameter.getIn()) && !isBlank(parameter.getName())) {
                result.add(new KeyValue(parameter.getName(), valueOf(parameter), startsEnabled(parameter)));
            }
        }
        return result;
    }

    private static boolean startsEnabled(Parameter parameter) {
        return parameter.isRequired() || parameter.getDefaultValue() != null;
    }

    private static String valueOf(Parameter parameter) {
        return parameter.getDefaultValue() == null ? "" : parameter.getDefaultValue();
    }

    private static AuthType folderAuth(String group, List<Endpoint> endpoints, List<String> warnings) {
        Map<AuthType, Integer> counts = new LinkedHashMap<>();
        Set<String> unknown = new LinkedHashSet<>();
        for (Endpoint endpoint : endpoints) {
            List<String> schemes = declaredSchemes(endpoint.getSecurity());
            if (isOpen(endpoint.getSecurity()) || schemes.isEmpty()) {
                continue;
            }
            AuthType type = authType(schemes.get(0));
            if (type == null) {
                unknown.add(schemes.get(0));
            } else {
                counts.merge(type, 1, Integer::sum);
            }
        }
        if (!unknown.isEmpty()) {
            warnings.add(group + ": unknown security scheme " + String.join(", ", unknown) + ", authorization left empty");
        }
        AuthType best = null;
        for (Map.Entry<AuthType, Integer> entry : counts.entrySet()) {
            if (best == null || entry.getValue() > counts.get(best)) {
                best = entry.getKey();
            }
        }
        if (counts.size() > 1) {
            warnings.add(group + ": endpoints use different security schemes, the folder uses " + best);
        }
        return best;
    }

    private static AuthType authType(String scheme) {
        if (scheme == null) {
            return null;
        }
        String key = scheme.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return switch (key) {
            case "bearer", "jwt", "oauth" -> AuthType.BEARER;
            case "basic" -> AuthType.BASIC;
            case "apikey" -> AuthType.API_KEY;
            default -> null;
        };
    }

    private static AuthConfig requestAuth(Endpoint endpoint, AuthType folderAuth) {
        if (isOpen(endpoint.getSecurity())) {
            return folderAuth == null ? null : AuthConfig.none();
        }
        List<String> schemes = declaredSchemes(endpoint.getSecurity());
        AuthType own = schemes.isEmpty() ? null : authType(schemes.get(0));
        return own != null && own != folderAuth ? placeholder(own) : null;
    }

    private static List<String> declaredSchemes(Security security) {
        Authentication authentication = security == null ? null : security.getAuthentication();
        if (authentication == null || !SecurityStatus.DECLARED.equals(authentication.getStatus())) {
            return List.of();
        }
        return authentication.getSchemes();
    }

    private static boolean isOpen(Security security) {
        Authorization authorization = security == null ? null : security.getAuthorization();
        return authorization != null && SecurityStatus.DECLARED.equals(authorization.getStatus())
                && AccessLevel.OPEN.equals(authorization.getAccess());
    }

    private static AuthConfig placeholder(AuthType type) {
        return switch (type) {
            case BEARER -> AuthConfig.bearer("");
            case BASIC -> AuthConfig.basic("", "");
            case API_KEY -> AuthConfig.apiKey("", "");
            default -> AuthConfig.none();
        };
    }

    private static RequestBody body(Endpoint endpoint, Map<String, Schema> schemas) {
        String contentType = contentType(endpoint);
        List<Parameter> formFields = fields(endpoint, ParameterLocation.FORM);
        List<Parameter> partFields = fields(endpoint, ParameterLocation.PART);
        Schema schema = endpoint.getBody() == null ? null : SchemaSample.resolve(endpoint.getBody().getSchema(), schemas);
        if (!partFields.isEmpty() || contentType.startsWith("multipart/")) {
            return new RequestBody(BodyType.MULTIPART, null, null, null, null, parts(partFields, schema, schemas), null);
        }
        if (!formFields.isEmpty() || contentType.equals("application/x-www-form-urlencoded")) {
            return new RequestBody(BodyType.FORM, null, null, null, form(formFields, schema), null, null);
        }
        if (endpoint.getBody() == null) {
            return null;
        }
        BodyType type = bodyType(contentType);
        String text = type == BodyType.JSON ? SchemaSample.json(endpoint.getBody().getSchema(), schemas) : "";
        String declared = contentType.isEmpty() || contentType.equals(type.defaultContentType()) ? null : contentType;
        return new RequestBody(type, text, declared, null, null, null, null);
    }

    private static String contentType(Endpoint endpoint) {
        String declared = endpoint.getBody() != null && !isBlank(endpoint.getBody().getContentType())
                ? endpoint.getBody().getContentType()
                : endpoint.getConsumes().isEmpty() ? "" : endpoint.getConsumes().get(0);
        if (declared == null) {
            return "";
        }
        int semicolon = declared.indexOf(';');
        String bare = semicolon < 0 ? declared : declared.substring(0, semicolon);
        return bare.trim().toLowerCase(Locale.ROOT);
    }

    private static BodyType bodyType(String contentType) {
        if (contentType.isEmpty() || contentType.contains("json")) {
            return BodyType.JSON;
        }
        if (contentType.contains("xml")) {
            return BodyType.XML;
        }
        if (contentType.equals("text/html")) {
            return BodyType.HTML;
        }
        if (contentType.equals("application/octet-stream")) {
            return BodyType.BINARY;
        }
        return BodyType.TEXT;
    }

    private static List<Parameter> fields(Endpoint endpoint, String location) {
        List<Parameter> result = new ArrayList<>();
        for (Parameter parameter : endpoint.getParameters()) {
            if (location.equals(parameter.getIn()) && !isBlank(parameter.getName())) {
                result.add(parameter);
            }
        }
        return result;
    }

    private static List<KeyValue> form(List<Parameter> fields, Schema schema) {
        List<KeyValue> result = new ArrayList<>();
        for (Parameter field : fields) {
            result.add(new KeyValue(field.getName(), valueOf(field), startsEnabled(field)));
        }
        if (result.isEmpty() && schema != null) {
            for (Map.Entry<String, Schema> property : schema.getProperties().entrySet()) {
                result.add(new KeyValue(property.getKey(), "", schema.getRequired().contains(property.getKey())));
            }
        }
        return result;
    }

    private static List<FormPart> parts(List<Parameter> fields, Schema schema, Map<String, Schema> schemas) {
        List<FormPart> result = new ArrayList<>();
        for (Parameter field : fields) {
            result.add(isFile(field.getSchema(), schemas) ? new FormPart(field.getName(), PartKind.FILE, "", "", field.isRequired())
                    : new FormPart(field.getName(), PartKind.TEXT, valueOf(field), "", startsEnabled(field)));
        }
        if (result.isEmpty() && schema != null) {
            for (Map.Entry<String, Schema> property : schema.getProperties().entrySet()) {
                boolean required = schema.getRequired().contains(property.getKey());
                result.add(isFile(property.getValue(), schemas)
                        ? new FormPart(property.getKey(), PartKind.FILE, "", "", required)
                        : new FormPart(property.getKey(), PartKind.TEXT, "", "", required));
            }
        }
        return result;
    }

    private static boolean isFile(Schema schema, Map<String, Schema> schemas) {
        Schema resolved = SchemaSample.resolve(schema, schemas);
        return resolved != null && SchemaType.FILE.equals(resolved.getType());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
