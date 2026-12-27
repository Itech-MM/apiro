package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.manifest.DeclaredResponse;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.SchemaSample;
import io.github.itech_mm.apiro.service.scenario.SuggestedScenario.Confidence;
import io.github.itech_mm.apiro.spec.AccessLevel;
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
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ScenarioSuggester {

    private enum Role {
        CREATE, READ, UPDATE, DELETE, OTHER
    }

    private enum TargetKind {
        PATH, QUERY, BODY_JSON
    }

    private record Candidate(int index, Endpoint endpoint, String folder, RequestItem request,
                             List<DeclaredResponse> responses) {
    }

    private record ResponseField(String name, String canonical, String jsonPath, boolean identifier) {
    }

    private record ConsumerTarget(TargetKind kind, String name, String canonical, String jsonPath,
                                  FieldOverride.ValueType valueType) {
    }

    private record Binding(ResponseField output, ConsumerTarget input, String variableName) {
    }

    private static final Pattern BRACE_PARAM = Pattern.compile("\\{([^/{}]+)}");
    private static final Pattern VERSION_SEGMENT = Pattern.compile("^v\\d+$");

    private static final Set<String> AUTH_KEYWORDS = Set.of("login", "signin", "sign-in", "auth", "authenticate",
            "token", "oauth");
    private static final Set<String> NON_FLOW_AUTH_KEYWORDS = Set.of("logout", "signout", "sign-out");
    private static final Set<String> TOKEN_FIELD_KEYS = Set.of("token", "accesstoken", "jwt", "jwttoken",
            "idtoken", "authtoken", "bearertoken");
    private static final Set<String> WRAPPER_KEYS = Set.of("data", "result", "payload", "body", "response",
            "item", "record");
    private static final Set<String> PREFIX_PATH_SEGMENTS = Set.of("api", "rest", "rpc", "public", "internal",
            "private", "external", "service");
    private static final Set<String> VERB_WORDS = Set.of("create", "add", "insert", "new", "save", "submit",
            "place", "do", "make", "register", "post", "get", "fetch", "find", "load", "read", "list",
            "search", "query", "lookup", "view", "show", "update", "edit", "modify", "patch", "put",
            "change", "set", "delete", "remove", "cancel", "destroy", "drop", "archive");
    private static final Set<String> CREATE_VERBS = Set.of("create", "add", "insert", "new", "save", "submit",
            "place", "do", "make", "register");
    private static final Set<String> READ_VERBS = Set.of("get", "fetch", "find", "load", "read", "list",
            "search", "query", "lookup", "view", "show");
    private static final Set<String> UPDATE_VERBS = Set.of("update", "edit", "modify", "patch", "put", "change",
            "set");
    private static final Set<String> DELETE_VERBS = Set.of("delete", "remove", "cancel", "destroy", "drop",
            "archive");
    private static final Set<String> NOISE_NOUNS = Set.of("details", "detail", "info", "list", "all", "by",
            "byid", "req", "request", "resp", "response", "dto", "data", "item", "items", "record", "records");

    private ScenarioSuggester() {
    }

    public static List<String> availableFolders(ManifestDocument document) {
        if (document == null || document.manifest() == null) {
            return List.of();
        }
        Manifest manifest = document.manifest();
        Set<String> folders = new LinkedHashSet<>();
        for (Endpoint endpoint : manifest.getEndpoints()) {
            String folder = folderName(endpoint, manifest);
            if (!folder.isBlank()) {
                folders.add(folder);
            }
        }
        return List.copyOf(folders);
    }

    public static List<SuggestedScenario> suggest(Project importedProject, ManifestDocument document) {
        return suggest(importedProject, document, SuggestionScope.all());
    }

    public static List<SuggestedScenario> suggest(Project importedProject, ManifestDocument document,
                                                  SuggestionScope scope) {
        if (importedProject == null || document == null || document.manifest() == null) {
            return List.of();
        }
        SuggestionScope effectiveScope = scope == null ? SuggestionScope.all() : scope;
        Manifest manifest = document.manifest();
        Map<String, Schema> schemas = manifest.getSchemas() == null ? Map.of() : manifest.getSchemas();
        Map<String, RequestItem> byEndpointId = new LinkedHashMap<>();
        Map<String, RequestItem> byRoute = new LinkedHashMap<>();
        indexRequests(importedProject.items(), byEndpointId, byRoute);

        List<Candidate> scoped = new ArrayList<>();
        List<Endpoint> endpoints = manifest.getEndpoints();
        for (int i = 0; i < endpoints.size(); i++) {
            Endpoint endpoint = endpoints.get(i);
            String folder = folderName(endpoint, manifest);
            if (!effectiveScope.includes(folder)) {
                continue;
            }
            RequestItem matched = resolveRequest(endpoint, byEndpointId, byRoute);
            if (matched == null) {
                continue;
            }
            scoped.add(new Candidate(i, endpoint, folder, matched, document.extras().responsesAt(i)));
        }
        if (scoped.isEmpty()) {
            return List.of();
        }

        List<SuggestedScenario> suggestions = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        suggestAuthFlow(importedProject, scoped, schemas).ifPresent(item -> {
            if (seenIds.add(item.id())) {
                suggestions.add(item);
            }
        });

        for (SuggestedScenario lifecycle : suggestLifecycles(importedProject, scoped, schemas)) {
            if (seenIds.add(lifecycle.id())) {
                suggestions.add(lifecycle);
            }
        }

        return List.copyOf(suggestions);
    }

    private static Optional<SuggestedScenario> suggestAuthFlow(Project project,
                                                               List<Candidate> candidates,
                                                               Map<String, Schema> schemas) {
        Candidate authCandidate = null;
        ResponseField tokenField = null;
        for (Candidate candidate : candidates) {
            if (!isOpenEndpoint(candidate.endpoint()) || !hasAuthKeyword(candidate.endpoint())
                    || hasNonFlowAuthKeyword(candidate.endpoint())) {
                continue;
            }
            Optional<ResponseField> foundToken = findTokenField(candidate.responses(), schemas);
            if (foundToken.isPresent()) {
                authCandidate = candidate;
                tokenField = foundToken.get();
                break;
            }
        }
        if (authCandidate == null || tokenField == null) {
            return Optional.empty();
        }

        final String authReqId = authCandidate.request().id();
        Candidate restricted = candidates.stream()
                .filter(c -> !c.request().id().equals(authReqId))
                .filter(c -> isRestrictedEndpoint(c))
                .min(Comparator
                        .comparingInt((Candidate c) -> hasAuthKeyword(c.endpoint()) ? 1 : 0)
                        .thenComparingInt(c -> methodPreference(c.request().method()))
                        .thenComparingInt(c -> countPathParams(c.endpoint().getPath()))
                        .thenComparingInt(Candidate::index))
                .orElse(null);
        if (restricted == null) {
            return Optional.empty();
        }

        String tokenVar = "token";
        int authStatus = preferredStatus(authCandidate.responses(), 200);
        int restrictedStatus = preferredStatus(restricted.responses(), 200);

        Step base1 = ScenarioEdit.snapshotStep(project, authCandidate.request().id(),
                authCandidate.request().name());
        Step step1 = new Step(UUID.randomUUID().toString(), authCandidate.request().id(),
                authCandidate.request().name(),
                List.of(new Extractor(tokenVar, Extractor.Source.JSON_PATH, tokenField.jsonPath())),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS,
                        String.valueOf(authStatus))),
                base1.headers(), base1.query(), base1.urlOverride(), 0, OnFailure.STOP, 0, 0,
                base1.bodyOverride(), base1.auth());

        AuthConfig stepAuth = authForExtractedToken(restricted, tokenVar);
        Step base2 = ScenarioEdit.snapshotStep(project, restricted.request().id(),
                restricted.request().name());
        Step step2 = new Step(UUID.randomUUID().toString(), restricted.request().id(),
                restricted.request().name(),
                List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS,
                        String.valueOf(restrictedStatus))),
                base2.headers(), base2.query(), base2.urlOverride(), 0, OnFailure.STOP, 0, 0,
                base2.bodyOverride(), stepAuth != null ? stepAuth : base2.auth());

        String id = "auth-" + slug(endpointIdentifier(authCandidate)) + "-" + slug(endpointIdentifier(restricted));
        String scenarioName = "Auth -> " + restricted.request().name();
        String rationale = "Authenticates via " + methodPath(authCandidate) + ", extracts " + tokenField.jsonPath()
                + " into ${" + tokenVar + "}, and calls restricted " + methodPath(restricted) + ".";
        ScenarioItem scenario = new ScenarioItem(null, scenarioName, List.of(), List.of(step1, step2),
                List.of(Edge.of(step1.id(), step2.id())), OnFailure.STOP, null);
        return Optional.of(new SuggestedScenario(id, scenarioName, rationale, Confidence.HIGH, scenario));
    }

    private static List<SuggestedScenario> suggestLifecycles(Project project,
                                                             List<Candidate> candidates,
                                                             Map<String, Schema> schemas) {
        Map<String, List<Candidate>> byResource = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            if (isAuthOnlyEndpoint(candidate.endpoint())) {
                continue;
            }
            String stem = resourceStem(candidate.endpoint());
            if (stem.isBlank()) {
                continue;
            }
            String bucketKey = candidate.folder().toLowerCase(Locale.ROOT) + "|" + stem;
            byResource.computeIfAbsent(bucketKey, ignored -> new ArrayList<>()).add(candidate);
        }

        List<SuggestedScenario> result = new ArrayList<>();
        for (List<Candidate> group : byResource.values()) {
            if (group.size() < 2) {
                continue;
            }
            Candidate producer = selectProducer(group);
            if (producer == null) {
                continue;
            }
            List<Candidate> consumers = selectConsumers(group, producer);
            if (consumers.isEmpty()) {
                continue;
            }

            List<ResponseField> producerOutputs = extractIdentifierOutputs(producer.responses(), schemas);
            String stem = resourceStem(producer.endpoint());
            List<Extractor> producerExtractors = new ArrayList<>();
            Map<String, String> varByJsonPath = new LinkedHashMap<>();
            List<Step> consumerSteps = new ArrayList<>();
            List<String> wiredDescriptions = new ArrayList<>();
            boolean anyWired = false;

            for (Candidate consumer : consumers) {
                List<ConsumerTarget> targets = extractConsumerTargets(consumer.endpoint(), schemas);
                List<Binding> bindings = matchBindings(producerOutputs, targets, stem, varByJsonPath);
                if (!bindings.isEmpty()) {
                    anyWired = true;
                }
                for (Binding binding : bindings) {
                    if (!varByJsonPath.containsKey(binding.output().jsonPath())) {
                        varByJsonPath.put(binding.output().jsonPath(), binding.variableName());
                        producerExtractors.add(new Extractor(binding.variableName(), Extractor.Source.JSON_PATH,
                                binding.output().jsonPath()));
                    }
                    wiredDescriptions.add(binding.output().jsonPath() + " -> " + binding.input().name());
                }
                consumerSteps.add(buildConsumerStep(project, consumer, bindings));
            }

            boolean hasParameterizedConsumer = consumers.stream()
                    .anyMatch(c -> countPathParams(c.endpoint().getPath()) > 0
                            || c.endpoint().getParameters().stream()
                                    .anyMatch(p -> ParameterLocation.PATH.equals(p.getIn())
                                            || ParameterLocation.QUERY.equals(p.getIn())));
            boolean hasExplicitCrudPair = consumers.stream()
                    .anyMatch(c -> classifyRole(c.endpoint()) != Role.OTHER);
            if (!anyWired && !hasParameterizedConsumer && !hasExplicitCrudPair) {
                continue;
            }

            Confidence confidence = anyWired ? Confidence.HIGH : Confidence.MEDIUM;
            Step producerBase = ScenarioEdit.snapshotStep(project, producer.request().id(),
                    producer.request().name());
            Step producerStep = new Step(UUID.randomUUID().toString(), producer.request().id(),
                    producer.request().name(),
                    producerExtractors,
                    List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS,
                            String.valueOf(preferredStatus(producer.responses(), 201)))),
                    producerBase.headers(), producerBase.query(), producerBase.urlOverride(), 0, OnFailure.STOP, 0, 0,
                    producerBase.bodyOverride(), producerBase.auth());

            List<Step> allSteps = new ArrayList<>();
            allSteps.add(producerStep);
            allSteps.addAll(consumerSteps);

            List<Edge> edges = new ArrayList<>();
            for (int i = 0; i < allSteps.size() - 1; i++) {
                edges.add(Edge.of(allSteps.get(i).id(), allSteps.get(i + 1).id()));
            }

            String displayStem = capitalize(stem);
            String scenarioName = producer.folder() + ": " + displayStem + " Lifecycle";
            String id = "lifecycle-" + slug(producer.folder() + "-" + stem);
            String rationale = confidence == Confidence.HIGH
                    ? "Detected " + displayStem + " lifecycle in " + producer.folder()
                            + " with data-flow bindings (" + String.join(", ", wiredDescriptions) + ")."
                    : "Grouped " + displayStem + " lifecycle endpoints in " + producer.folder()
                            + " without declared response identifier schema (review step parameters before running).";
            ScenarioItem scenario = new ScenarioItem(null, scenarioName, List.of(), allSteps, edges,
                    OnFailure.STOP, null);
            result.add(new SuggestedScenario(id, scenarioName, rationale, confidence, scenario));
        }
        return result;
    }

    private static Step buildConsumerStep(Project project, Candidate consumer, List<Binding> bindings) {
        Step base = ScenarioEdit.snapshotStep(project, consumer.request().id(), consumer.request().name());
        String urlOverride = base.urlOverride();
        List<KeyValue> queryOverrides = new ArrayList<>();
        List<FieldOverride> bodyFields = new ArrayList<>();

        for (Binding binding : bindings) {
            String placeholder = "${" + binding.variableName() + "}";
            ConsumerTarget target = binding.input();
            switch (target.kind()) {
                case PATH -> {
                    String currentUrl = urlOverride.isBlank() ? consumer.request().url() : urlOverride;
                    urlOverride = replacePathParam(currentUrl, target.name(), placeholder);
                }
                case QUERY -> queryOverrides.add(KeyValue.of(target.name(), placeholder));
                case BODY_JSON -> bodyFields.add(FieldOverride.of(target.jsonPath(), target.valueType(), placeholder));
            }
        }

        List<KeyValue> mergedQuery = mergeKeyValues(base.query(), queryOverrides);
        BodyOverride bodyOverride = bodyFields.isEmpty() ? base.bodyOverride() : BodyOverride.patch(bodyFields);
        int expectedStatus = preferredStatus(consumer.responses(), defaultConsumerStatus(consumer.endpoint()));
        return new Step(UUID.randomUUID().toString(), consumer.request().id(), consumer.request().name(),
                List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS,
                        String.valueOf(expectedStatus))),
                base.headers(), mergedQuery, urlOverride, 0, OnFailure.STOP, 0, 0, bodyOverride, base.auth());
    }

    private static List<KeyValue> mergeKeyValues(List<KeyValue> base, List<KeyValue> overrides) {
        Map<String, KeyValue> merged = new LinkedHashMap<>();
        for (KeyValue entry : base) {
            merged.put(entry.key().toLowerCase(Locale.ROOT), entry);
        }
        for (KeyValue entry : overrides) {
            merged.put(entry.key().toLowerCase(Locale.ROOT), entry);
        }
        return List.copyOf(merged.values());
    }

    private static Candidate selectProducer(List<Candidate> group) {
        return group.stream()
                .filter(c -> classifyRole(c.endpoint()) == Role.CREATE)
                .min(Comparator.comparingInt((Candidate c) -> countPathParams(c.endpoint().getPath()))
                        .thenComparingInt(Candidate::index))
                .orElse(null);
    }

    private static List<Candidate> selectConsumers(List<Candidate> group, Candidate producer) {
        List<Candidate> selected = new ArrayList<>();
        pickBestForRole(group, producer, Role.READ).ifPresent(selected::add);
        pickBestForRole(group, producer, Role.UPDATE).ifPresent(selected::add);
        pickBestForRole(group, producer, Role.DELETE).ifPresent(selected::add);
        return selected;
    }

    private static Optional<Candidate> pickBestForRole(List<Candidate> group, Candidate producer, Role role) {
        return group.stream()
                .filter(c -> !c.request().id().equals(producer.request().id()))
                .filter(c -> classifyRole(c.endpoint()) == role)
                .min(Comparator
                        .comparingInt((Candidate c) -> role == Role.READ && countPathParams(c.endpoint().getPath()) == 0
                                && c.endpoint().getBody() == null ? 1 : 0)
                        .thenComparingInt(Candidate::index));
    }

    private static List<Binding> matchBindings(List<ResponseField> outputs, List<ConsumerTarget> targets,
                                               String stem, Map<String, String> existingVarsByPath) {
        if (outputs.isEmpty() || targets.isEmpty()) {
            return List.of();
        }
        List<Binding> bindings = new ArrayList<>();
        Set<String> usedVars = new LinkedHashSet<>(existingVarsByPath.values());
        for (ConsumerTarget target : targets) {
            ResponseField matched = findMatchingOutput(outputs, target, stem);
            if (matched != null) {
                String varName = existingVarsByPath.get(matched.jsonPath());
                if (varName == null) {
                    varName = uniqueVarName(target.name().isBlank() ? matched.name() : target.name(), usedVars);
                }
                bindings.add(new Binding(matched, target, varName));
            }
        }
        return bindings;
    }

    private static ResponseField findMatchingOutput(List<ResponseField> outputs, ConsumerTarget target, String stem) {
        String targetCanon = target.canonical();
        if (targetCanon.isBlank()) {
            return null;
        }
        for (ResponseField output : outputs) {
            if (output.canonical().equals(targetCanon)) {
                return output;
            }
        }
        String stemId = canonical(stem) + "id";
        if ("id".equals(targetCanon) || targetCanon.equals(stemId)) {
            for (ResponseField output : outputs) {
                if ("id".equals(output.canonical()) || output.canonical().equals(stemId)) {
                    return output;
                }
            }
        }
        if (target.kind() == TargetKind.PATH && ("id".equals(targetCanon) || targetCanon.endsWith("id"))) {
            for (ResponseField output : outputs) {
                if (output.identifier()) {
                    return output;
                }
            }
        }
        return null;
    }

    private static Optional<ResponseField> findTokenField(List<DeclaredResponse> responses,
                                                        Map<String, Schema> schemas) {
        List<ResponseField> fields = extractSchemaFields(responses, schemas, false);
        for (String preferred : List.of("access_token", "accesstoken", "token", "jwt")) {
            String target = canonical(preferred);
            for (ResponseField field : fields) {
                if (field.canonical().equals(target)) {
                    return Optional.of(field);
                }
            }
        }
        for (ResponseField field : fields) {
            if (TOKEN_FIELD_KEYS.contains(field.canonical())) {
                return Optional.of(field);
            }
        }
        return Optional.empty();
    }

    private static List<ResponseField> extractIdentifierOutputs(List<DeclaredResponse> responses,
                                                                Map<String, Schema> schemas) {
        return extractSchemaFields(responses, schemas, true);
    }

    private static List<ResponseField> extractSchemaFields(List<DeclaredResponse> responses,
                                                           Map<String, Schema> schemas, boolean identifiersOnly) {
        if (responses == null || responses.isEmpty()) {
            return List.of();
        }
        List<DeclaredResponse> ordered = responses.stream()
                .sorted(Comparator.comparingInt(r -> statusPriority(r.status())))
                .toList();
        List<ResponseField> results = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();
        for (DeclaredResponse response : ordered) {
            if (response.status() != null && (response.status() < 200 || response.status() >= 300)) {
                continue;
            }
            Schema resolved = SchemaSample.resolve(response.schema(), schemas);
            if (resolved != null) {
                collectObjectFields(resolved, "$", 0, schemas, identifiersOnly, seenPaths, results);
            }
        }
        return results;
    }

    private static void collectObjectFields(Schema schema, String path, int depth, Map<String, Schema> schemas,
                                            boolean identifiersOnly, Set<String> seenPaths,
                                            List<ResponseField> results) {
        if (schema == null || depth > 3) {
            return;
        }
        Schema resolved = SchemaSample.resolve(schema, schemas);
        if (resolved == null || resolved.getProperties() == null || resolved.getProperties().isEmpty()) {
            return;
        }
        for (Map.Entry<String, Schema> entry : resolved.getProperties().entrySet()) {
            String key = entry.getKey();
            String childPath = path + "." + key;
            Schema child = SchemaSample.resolve(entry.getValue(), schemas);
            String type = child == null || child.getType() == null ? SchemaType.STRING : child.getType();
            String canon = canonical(key);
            if (SchemaType.OBJECT.equals(type) || (child != null && child.getProperties() != null
                    && !child.getProperties().isEmpty())) {
                if (WRAPPER_KEYS.contains(canon) || depth == 0) {
                    collectObjectFields(child, childPath, depth + 1, schemas, identifiersOnly, seenPaths, results);
                }
                continue;
            }
            if (SchemaType.ARRAY.equals(type)) {
                continue;
            }
            boolean identifier = isIdentifierName(canon);
            if ((!identifiersOnly || identifier) && seenPaths.add(childPath)) {
                results.add(new ResponseField(key, canon, childPath, identifier));
            }
        }
    }

    private static List<ConsumerTarget> extractConsumerTargets(Endpoint endpoint, Map<String, Schema> schemas) {
        List<ConsumerTarget> targets = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (endpoint.getParameters() != null) {
            for (Parameter param : endpoint.getParameters()) {
                if (param.getName() == null || param.getName().isBlank()) {
                    continue;
                }
                if (ParameterLocation.PATH.equals(param.getIn())) {
                    String key = "PATH:" + param.getName();
                    if (seen.add(key)) {
                        targets.add(new ConsumerTarget(TargetKind.PATH, param.getName(), canonical(param.getName()),
                                "", FieldOverride.ValueType.STRING));
                    }
                } else if (ParameterLocation.QUERY.equals(param.getIn())) {
                    String key = "QUERY:" + param.getName();
                    if (seen.add(key)) {
                        targets.add(new ConsumerTarget(TargetKind.QUERY, param.getName(), canonical(param.getName()),
                                "", FieldOverride.ValueType.STRING));
                    }
                }
            }
        }
        if (endpoint.getPath() != null) {
            Matcher matcher = BRACE_PARAM.matcher(endpoint.getPath());
            while (matcher.find()) {
                String param = matcher.group(1);
                String key = "PATH:" + param;
                if (seen.add(key)) {
                    targets.add(new ConsumerTarget(TargetKind.PATH, param, canonical(param), "",
                            FieldOverride.ValueType.STRING));
                }
            }
        }
        if (endpoint.getBody() != null && endpoint.getBody().getSchema() != null) {
            Schema bodySchema = SchemaSample.resolve(endpoint.getBody().getSchema(), schemas);
            collectConsumerBodyFields(bodySchema, "$", 0, schemas, seen, targets);
        }
        return targets;
    }

    private static void collectConsumerBodyFields(Schema schema, String path, int depth, Map<String, Schema> schemas,
                                                  Set<String> seen, List<ConsumerTarget> targets) {
        if (schema == null || depth > 3 || schema.getProperties() == null) {
            return;
        }
        for (Map.Entry<String, Schema> entry : schema.getProperties().entrySet()) {
            String key = entry.getKey();
            String childPath = path + "." + key;
            Schema child = SchemaSample.resolve(entry.getValue(), schemas);
            String type = child == null || child.getType() == null ? SchemaType.STRING : child.getType();
            if (SchemaType.OBJECT.equals(type) || (child != null && child.getProperties() != null
                    && !child.getProperties().isEmpty())) {
                collectConsumerBodyFields(child, childPath, depth + 1, schemas, seen, targets);
                continue;
            }
            if (SchemaType.ARRAY.equals(type)) {
                continue;
            }
            if (seen.add("BODY:" + childPath)) {
                targets.add(new ConsumerTarget(TargetKind.BODY_JSON, key, canonical(key), childPath,
                        overrideTypeForSchema(type)));
            }
        }
    }

    private static FieldOverride.ValueType overrideTypeForSchema(String schemaType) {
        if (SchemaType.INTEGER.equals(schemaType) || SchemaType.NUMBER.equals(schemaType)) {
            return FieldOverride.ValueType.NUMBER;
        }
        if (SchemaType.BOOLEAN.equals(schemaType)) {
            return FieldOverride.ValueType.BOOLEAN;
        }
        return FieldOverride.ValueType.STRING;
    }

    private static Role classifyRole(Endpoint endpoint) {
        List<String> actionWords = extractActionWords(endpoint);
        String method = endpoint.getMethod() == null ? "GET" : endpoint.getMethod().toUpperCase(Locale.ROOT);
        for (String word : actionWords) {
            if (DELETE_VERBS.contains(word)) {
                return Role.DELETE;
            }
        }
        if ("DELETE".equals(method)) {
            return Role.DELETE;
        }
        for (String word : actionWords) {
            if (UPDATE_VERBS.contains(word)) {
                return Role.UPDATE;
            }
        }
        if ("PUT".equals(method) || "PATCH".equals(method)) {
            return Role.UPDATE;
        }
        for (String word : actionWords) {
            if (READ_VERBS.contains(word)) {
                return Role.READ;
            }
        }
        if ("GET".equals(method)) {
            return Role.READ;
        }
        for (String word : actionWords) {
            if (CREATE_VERBS.contains(word)) {
                return Role.CREATE;
            }
        }
        if ("POST".equals(method)) {
            return Role.CREATE;
        }
        return Role.OTHER;
    }

    private static List<String> extractActionWords(Endpoint endpoint) {
        List<String> words = new ArrayList<>();
        String path = endpoint.getPath() == null ? "" : endpoint.getPath();
        for (String seg : path.split("/")) {
            if (!seg.isBlank() && !(seg.startsWith("{") && seg.endsWith("}"))) {
                words.addAll(splitTokens(seg));
            }
        }
        if (endpoint.getHandler() != null && endpoint.getHandler().getMethodName() != null) {
            words.addAll(splitTokens(endpoint.getHandler().getMethodName()));
        }
        if (endpoint.getName() != null) {
            words.addAll(splitTokens(endpoint.getName()));
        }
        return words;
    }

    static String resourceStem(Endpoint endpoint) {
        if (endpoint == null || endpoint.getPath() == null) {
            return "";
        }
        List<String> segments = new ArrayList<>();
        for (String raw : endpoint.getPath().split("/")) {
            String trimmed = raw == null ? "" : raw.trim();
            if (trimmed.isEmpty() || (trimmed.startsWith("{") && trimmed.endsWith("}"))
                    || (trimmed.startsWith("${") && trimmed.endsWith("}"))) {
                continue;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (PREFIX_PATH_SEGMENTS.contains(lower) || VERSION_SEGMENT.matcher(lower).matches()) {
                continue;
            }
            segments.add(trimmed);
        }
        if (segments.isEmpty()) {
            return "";
        }
        List<String> cleanedWords = new ArrayList<>();
        for (String seg : segments) {
            List<String> tokens = splitTokens(seg);
            for (String token : tokens) {
                if (VERB_WORDS.contains(token) || NOISE_NOUNS.contains(token)) {
                    continue;
                }
                cleanedWords.add(singularize(token));
            }
        }
        if (cleanedWords.isEmpty()) {
            List<String> fallback = splitTokens(segments.get(segments.size() - 1));
            return fallback.isEmpty() ? "" : singularize(fallback.get(fallback.size() - 1));
        }
        return String.join("-", cleanedWords);
    }

    private static List<String> splitTokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String spaced = text.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        String[] parts = spaced.split("[^A-Za-z0-9]+");
        List<String> words = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                words.add(part.toLowerCase(Locale.ROOT));
            }
        }
        return words;
    }

    private static String singularize(String word) {
        if (word.length() > 4 && word.endsWith("ies")) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us")
                && !word.endsWith("is")) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    private static boolean isAuthOnlyEndpoint(Endpoint endpoint) {
        return hasAuthKeyword(endpoint);
    }

    private static boolean hasAuthKeyword(Endpoint endpoint) {
        List<String> tokens = new ArrayList<>();
        if (endpoint.getPath() != null) {
            tokens.addAll(splitTokens(endpoint.getPath()));
        }
        if (endpoint.getId() != null) {
            tokens.addAll(splitTokens(endpoint.getId()));
        }
        if (endpoint.getName() != null) {
            tokens.addAll(splitTokens(endpoint.getName()));
        }
        for (String token : tokens) {
            if (AUTH_KEYWORDS.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNonFlowAuthKeyword(Endpoint endpoint) {
        List<String> tokens = new ArrayList<>();
        if (endpoint.getPath() != null) {
            tokens.addAll(splitTokens(endpoint.getPath()));
        }
        if (endpoint.getName() != null) {
            tokens.addAll(splitTokens(endpoint.getName()));
        }
        for (String token : tokens) {
            if (NON_FLOW_AUTH_KEYWORDS.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOpenEndpoint(Endpoint endpoint) {
        Security security = endpoint.getSecurity();
        if (security == null) {
            return true;
        }
        Authorization authz = security.getAuthorization();
        if (authz != null && SecurityStatus.DECLARED.equals(authz.getStatus())) {
            return AccessLevel.OPEN.equals(authz.getAccess());
        }
        return security.getAuthentication() == null || security.getAuthentication().getSchemes() == null
                || security.getAuthentication().getSchemes().isEmpty();
    }

    private static boolean isRestrictedEndpoint(Candidate candidate) {
        Endpoint endpoint = candidate.endpoint();
        Security security = endpoint.getSecurity();
        if (security != null) {
            Authorization authz = security.getAuthorization();
            if (authz != null && SecurityStatus.DECLARED.equals(authz.getStatus())
                    && !AccessLevel.OPEN.equals(authz.getAccess())) {
                return true;
            }
            if (security.getAuthentication() != null && security.getAuthentication().getSchemes() != null
                    && !security.getAuthentication().getSchemes().isEmpty()) {
                return true;
            }
        }
        return candidate.request().auth() != null && candidate.request().auth().type() != AuthType.NONE;
    }

    private static AuthConfig authForExtractedToken(Candidate restricted, String tokenVar) {
        AuthType existing = restricted.request().auth() == null ? AuthType.NONE : restricted.request().auth().type();
        if (existing == AuthType.API_KEY) {
            String keyName = restricted.request().auth().keyName().isBlank() ? "X-API-Key"
                    : restricted.request().auth().keyName();
            return AuthConfig.apiKey(keyName, "${" + tokenVar + "}");
        }
        return AuthConfig.bearer("${" + tokenVar + "}");
    }

    private static void indexRequests(List<ProjectItem> items, Map<String, RequestItem> byEndpointId,
                                      Map<String, RequestItem> byRoute) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                if (req.manifestEndpointId() != null && !req.manifestEndpointId().isBlank()) {
                    byEndpointId.putIfAbsent(req.manifestEndpointId(), req);
                }
                if (req.imported() != null && req.imported().routeKey() != null
                        && !req.imported().routeKey().isBlank()) {
                    byRoute.putIfAbsent(req.imported().routeKey(), req);
                }
            } else if (item instanceof Folder folder) {
                indexRequests(folder.items(), byEndpointId, byRoute);
            }
        }
    }

    private static RequestItem resolveRequest(Endpoint endpoint, Map<String, RequestItem> byEndpointId,
                                              Map<String, RequestItem> byRoute) {
        if (endpoint.getId() != null && byEndpointId.containsKey(endpoint.getId())) {
            return byEndpointId.get(endpoint.getId());
        }
        String method = endpoint.getMethod() == null ? "GET" : endpoint.getMethod().toUpperCase(Locale.ROOT);
        String route = method + " " + (endpoint.getPath() == null ? "" : endpoint.getPath());
        return byRoute.get(route);
    }

    private static String folderName(Endpoint endpoint, Manifest manifest) {
        if (endpoint.getGroup() != null && !endpoint.getGroup().isBlank()) {
            return endpoint.getGroup().trim();
        }
        if (manifest.getApplication() != null && manifest.getApplication().getName() != null
                && !manifest.getApplication().getName().isBlank()) {
            return manifest.getApplication().getName().trim();
        }
        return "General";
    }

    private static boolean isIdentifierName(String canonicalName) {
        return "id".equals(canonicalName) || "uuid".equals(canonicalName) || "code".equals(canonicalName)
                || "ref".equals(canonicalName) || "key".equals(canonicalName) || canonicalName.endsWith("id")
                || canonicalName.endsWith("no") || canonicalName.endsWith("number") || canonicalName.endsWith("code")
                || canonicalName.endsWith("uuid") || canonicalName.endsWith("ref") || canonicalName.endsWith("key");
    }

    private static String canonical(String name) {
        return name == null ? "" : name.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private static String uniqueVarName(String base, Set<String> usedVars) {
        String clean = base == null || base.isBlank() ? "value" : toCamelCase(base);
        if (usedVars.add(clean)) {
            return clean;
        }
        int suffix = 2;
        while (!usedVars.add(clean + suffix)) {
            suffix++;
        }
        return clean + suffix;
    }

    private static String toCamelCase(String name) {
        String[] parts = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2").split("[^A-Za-z0-9]+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            if (sb.isEmpty()) {
                sb.append(part.toLowerCase(Locale.ROOT));
            } else {
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return sb.isEmpty() ? "value" : sb.toString();
    }

    private static String replacePathParam(String url, String paramName, String replacement) {
        if (url == null || paramName == null || paramName.isBlank()) {
            return url == null ? "" : url;
        }
        String updated = url.replace("${" + paramName + "}", replacement);
        updated = updated.replace("{" + paramName + "}", replacement);
        return updated;
    }

    private static int preferredStatus(List<DeclaredResponse> responses, int fallback) {
        if (responses != null) {
            for (DeclaredResponse r : responses) {
                if (r.status() != null && r.status() >= 200 && r.status() < 300) {
                    return r.status();
                }
            }
        }
        return fallback;
    }

    private static int defaultConsumerStatus(Endpoint endpoint) {
        return "DELETE".equalsIgnoreCase(endpoint.getMethod()) ? 204 : 200;
    }

    private static int statusPriority(Integer status) {
        if (status == null) {
            return 999;
        }
        if (status == 201) {
            return 0;
        }
        if (status == 200) {
            return 1;
        }
        if (status >= 200 && status < 300) {
            return 2;
        }
        return 100;
    }

    private static int methodPreference(HttpMethod method) {
        if (method == HttpMethod.GET) {
            return 0;
        }
        if (method == HttpMethod.POST) {
            return 1;
        }
        if (method == HttpMethod.PUT || method == HttpMethod.PATCH) {
            return 2;
        }
        return 3;
    }

    private static int countPathParams(String path) {
        if (path == null) {
            return 0;
        }
        int count = 0;
        Matcher m = BRACE_PARAM.matcher(path);
        while (m.find()) {
            count++;
        }
        return count;
    }

    private static String endpointIdentifier(Candidate candidate) {
        if (candidate.endpoint().getId() != null && !candidate.endpoint().getId().isBlank()) {
            return candidate.endpoint().getId();
        }
        return candidate.request().name();
    }

    private static String methodPath(Candidate candidate) {
        String method = candidate.endpoint().getMethod() == null ? "GET" : candidate.endpoint().getMethod();
        String path = candidate.endpoint().getPath() == null ? "" : candidate.endpoint().getPath();
        return method + " " + path;
    }

    private static String slug(String text) {
        if (text == null || text.isBlank()) {
            return "scenario";
        }
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    private static String capitalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String[] parts = text.split("[-_\\s]+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!part.isBlank()) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return sb.toString();
    }
}
