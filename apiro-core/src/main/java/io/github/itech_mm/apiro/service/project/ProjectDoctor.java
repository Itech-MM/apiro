package io.github.itech_mm.apiro.service.project;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.LocalState;
import io.github.itech_mm.apiro.repository.SecretSplitter;
import io.github.itech_mm.apiro.service.format.BodyValidator;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.service.scenario.CsvData;
import io.github.itech_mm.apiro.service.variables.DynamicVariables;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

public final class ProjectDoctor {

    public enum Severity {
        ERROR, WARNING, INFO
    }

    public enum Category {
        BASE_URL, AUTH_SECRET, UNRESOLVED_VAR, MOCK_SHADOW, INVALID_BODY, MISSING_FILE, INVALID_OVERRIDE
    }

    public record Issue(Severity severity, Category category, String code, String title, String detail,
                        String variableName, String suggestedCommand, String itemId) {

        public Issue {
            severity = severity == null ? Severity.WARNING : severity;
            category = category == null ? Category.UNRESOLVED_VAR : category;
            code = code == null ? "" : code;
            title = title == null ? "" : title;
            detail = detail == null ? "" : detail;
            variableName = variableName == null ? "" : variableName;
            suggestedCommand = suggestedCommand == null ? "" : suggestedCommand;
            itemId = itemId == null ? "" : itemId;
        }
    }

    public record Report(String projectName, String environmentName, List<Issue> issues) {

        public Report {
            projectName = projectName == null ? "" : projectName;
            environmentName = environmentName == null ? "" : environmentName;
            issues = issues == null ? List.of() : List.copyOf(issues);
        }

        public long errorCount() {
            return issues.stream().filter(i -> i.severity() == Severity.ERROR).count();
        }

        public long warningCount() {
            return issues.stream().filter(i -> i.severity() == Severity.WARNING).count();
        }

        public boolean isHealthy() {
            return errorCount() == 0;
        }
    }

    private static final Set<String> SECRET_NAMES = Set.of(
            "token", "accesstoken", "access_token", "apikey", "api_key", "password", "secret", "clientsecret",
            "client_secret", "bearertoken", "bearer_token");

    private ProjectDoctor() {
    }

    public static Report diagnose(Project rawProject, LocalState state, String environmentId) {
        if (rawProject == null) {
            return new Report("", "", List.of());
        }
        Project project = state == null ? rawProject : SecretSplitter.merge(rawProject, state);
        Environment env = environmentId == null || environmentId.isBlank()
                ? null
                : project.findEnvironment(environmentId).orElse(null);
        String envName = env == null ? "" : env.name();
        String slug = projectSlug(project.name());
        String envFlag = envName.isBlank() ? "" : " -e " + shellQuote(envName);

        List<Issue> issues = new ArrayList<>();
        Map<String, Set<String>> scenarioProvidedByRequest = collectScenarioProvidedVars(project);
        Map<String, Set<String>> referencesByVar = new LinkedHashMap<>();
        Map<String, String> firstItemIdByVar = new LinkedHashMap<>();

        scanItems(project, env == null ? "" : env.id(), project.items(), referencesByVar, firstItemIdByVar,
                scenarioProvidedByRequest, issues);
        scanGlobals(project, env == null ? "" : env.id(), referencesByVar);

        boolean needsBaseUrl = referencesByVar.containsKey("baseUrl");
        boolean hasBaseUrl = hasNonBlankValue(project, env, "baseUrl");
        if (needsBaseUrl && !hasBaseUrl) {
            issues.add(new Issue(Severity.ERROR, Category.BASE_URL, "MISSING_BASE_URL",
                    "Missing baseUrl variable",
                    "Requests reference ${baseUrl}, which has no value yet.",
                    "baseUrl",
                    "apiro var set " + slug + " baseUrl http://localhost:8080" + envFlag,
                    firstItemIdByVar.getOrDefault("baseUrl", "")));
        }

        Set<String> reportedVars = new HashSet<>();
        reportedVars.add("baseUrl");

        if (env != null) {
            for (Variable variable : env.variables()) {
                if (variable.enabled() && variable.secret() && variable.value().isBlank()) {
                    String key = variable.key();
                    reportedVars.add(key);
                    boolean referenced = referencesByVar.containsKey(key);
                    Severity sev = referenced ? Severity.ERROR : Severity.WARNING;
                    String where = referenced ? "Referenced by " + summarizeRefs(referencesByVar.get(key)) : "Declared in environment '" + env.name() + "'";
                    issues.add(new Issue(sev, Category.AUTH_SECRET, "EMPTY_SECRET",
                            "Empty secret variable '" + key + "'",
                            where + ", but its secret value is empty.",
                            key,
                            "apiro var set " + slug + " " + key + envFlag + " --secret",
                            firstItemIdByVar.getOrDefault(key, "")));
                }
            }
        }

        for (Map.Entry<String, Set<String>> entry : referencesByVar.entrySet()) {
            String varName = entry.getKey();
            if (reportedVars.contains(varName)) {
                continue;
            }
            if (looksLikeSecret(varName)) {
                issues.add(new Issue(Severity.ERROR, Category.AUTH_SECRET, "MISSING_AUTH_SECRET",
                        "Unset auth/secret variable '" + varName + "'",
                        "Referenced by " + summarizeRefs(entry.getValue()) + ", but no value is set.",
                        varName,
                        "apiro var set " + slug + " " + varName + envFlag + " --secret",
                        firstItemIdByVar.getOrDefault(varName, "")));
            } else {
                issues.add(new Issue(Severity.ERROR, Category.UNRESOLVED_VAR, "UNRESOLVED_VAR",
                        "Unresolved variable '${" + varName + "}'",
                        "Referenced by " + summarizeRefs(entry.getValue()) + ", but not defined in scope.",
                        varName,
                        "apiro var set " + slug + " " + varName + " <value>" + envFlag,
                        firstItemIdByVar.getOrDefault(varName, "")));
            }
        }

        Map<String, MockRule> shadowed = MockRules.shadowedBy(project.mocks());
        for (MockRule rule : project.mocks()) {
            MockRule blocker = shadowed.get(rule.id());
            if (blocker != null) {
                issues.add(new Issue(Severity.WARNING, Category.MOCK_SHADOW, "MOCK_SHADOWED",
                        "Shadowed mock rule '" + ruleLabel(rule) + "'",
                        "Shadowed by '" + ruleLabel(blocker) + "' (higher priority or equal specificity earlier in order).",
                        "",
                        "Open Mocks -> Fix priority for " + ruleLabel(rule),
                        rule.id()));
            }
        }

        return new Report(project.name(), envName, issues);
    }

    private static void scanItems(Project project, String envId, List<ProjectItem> items,
                                  Map<String, Set<String>> refsByVar, Map<String, String> firstItemIdByVar,
                                  Map<String, Set<String>> scenarioProvidedByRequest, List<Issue> issues) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                VariableResolver resolver = VariableResolver.forItem(project, envId, folder.id());
                List<String> folderTexts = new ArrayList<>();
                collectAuthTexts(folder.auth(), folderTexts);
                folder.headers().stream().filter(KeyValue::enabled).forEach(h -> {
                    folderTexts.add(h.key());
                    folderTexts.add(h.value());
                });
                recordUnresolved(folderTexts, resolver, "folder '" + folder.name() + "'", folder.id(), Set.of(),
                        refsByVar, firstItemIdByVar);
                scanItems(project, envId, folder.items(), refsByVar, firstItemIdByVar, scenarioProvidedByRequest,
                        issues);
            } else if (item instanceof RequestItem request) {
                VariableResolver resolver = VariableResolver.forItem(project, envId, request.id());
                Set<String> scenarioVars = scenarioProvidedByRequest.getOrDefault(request.id(), Set.of());
                List<String> texts = collectRequestTexts(request);
                recordUnresolved(texts, resolver, "request '" + request.name() + "'", request.id(), scenarioVars,
                        refsByVar, firstItemIdByVar);
                checkRequestBody(request, issues);
            } else if (item instanceof ScenarioItem scenario) {
                checkScenarioOverrides(project, scenario, issues);
            }
        }
    }

    private static void checkRequestBody(RequestItem request, List<Issue> issues) {
        RequestBody body = request.body();
        if (body == null || body.type() == BodyType.NONE) {
            return;
        }
        String language = bodyLanguage(body.type());
        if (language != null) {
            List<BodyValidator.Issue> syntax = BodyValidator.validate(language, body.text());
            if (!syntax.isEmpty()) {
                String format = language.toUpperCase(Locale.ROOT);
                issues.add(new Issue(Severity.ERROR, Category.INVALID_BODY, "INVALID_BODY",
                        "Invalid " + format + " body in '" + request.name() + "'",
                        BodyValidator.formatIssue(language, body.text(), syntax.get(0)),
                        "",
                        "Open request '" + request.name() + "' and fix the " + format + " body",
                        request.id()));
            }
            return;
        }
        if (body.type() == BodyType.BINARY) {
            checkFilePath(body.filePath(), "binary body of '" + request.name() + "'", request.id(), issues);
        } else if (body.type() == BodyType.MULTIPART) {
            for (FormPart part : body.parts()) {
                if (part.enabled() && !part.name().isBlank() && part.kind() == PartKind.FILE) {
                    checkFilePath(part.filePath(),
                            "multipart field '" + part.name() + "' of '" + request.name() + "'",
                            request.id(), issues);
                }
            }
        }
    }

    private static void checkFilePath(String filePath, String where, String itemId, List<Issue> issues) {
        if (filePath == null || filePath.isBlank()) {
            issues.add(new Issue(Severity.ERROR, Category.MISSING_FILE, "MISSING_FILE",
                    "Missing file path in " + where,
                    "No file is selected for " + where + ".",
                    "",
                    "Select an existing file for " + where,
                    itemId));
            return;
        }
        if (filePath.contains("${")) {
            return;
        }
        try {
            if (!Files.isRegularFile(Path.of(filePath))) {
                issues.add(new Issue(Severity.ERROR, Category.MISSING_FILE, "MISSING_FILE",
                        "File not found in " + where,
                        "File does not exist or is not a regular file: " + filePath,
                        "",
                        "Update the file path for " + where,
                        itemId));
            }
        } catch (InvalidPathException error) {
            issues.add(new Issue(Severity.ERROR, Category.MISSING_FILE, "MISSING_FILE",
                    "Invalid file path in " + where,
                    "Invalid file path: " + filePath,
                    "",
                    "Update the file path for " + where,
                    itemId));
        }
    }

    private static void checkScenarioOverrides(Project project, ScenarioItem scenario, List<Issue> issues) {
        for (Step step : scenario.steps()) {
            BodyOverride override = step.bodyOverride();
            if (override == null || step.requestId().isBlank()) {
                continue;
            }
            RequestItem target = project.findItem(step.requestId())
                    .filter(RequestItem.class::isInstance)
                    .map(RequestItem.class::cast)
                    .orElse(null);
            if (target == null) {
                continue;
            }
            String stepLabel = step.name().isBlank() ? target.name() : step.name();
            RequestBody baseBody = target.body() == null ? RequestBody.none() : target.body();
            if (override.mode() == BodyOverride.Mode.PATCH) {
                boolean hasEnabled = override.fields().stream().anyMatch(FieldOverride::enabled);
                if (hasEnabled && baseBody.type() != BodyType.JSON && baseBody.type() != BodyType.NONE) {
                    issues.add(new Issue(Severity.ERROR, Category.INVALID_OVERRIDE, "INVALID_BODY_OVERRIDE",
                            "PATCH body override on non-JSON request in '" + scenario.name() + "'",
                            "Step '" + stepLabel + "' patches '" + target.name() + "', whose body type is "
                                    + baseBody.type() + ". Use Replace instead.",
                            "",
                            "Open scenario '" + scenario.name() + "' and switch step '" + stepLabel
                                    + "' to Replace body",
                            scenario.id()));
                }
            } else if (override.mode() == BodyOverride.Mode.REPLACE) {
                BodyType effectiveType = baseBody.type().isText() ? baseBody.type() : BodyType.JSON;
                String language = bodyLanguage(effectiveType);
                if (language != null) {
                    List<BodyValidator.Issue> syntax = BodyValidator.validate(language, override.text());
                    if (!syntax.isEmpty()) {
                        String format = language.toUpperCase(Locale.ROOT);
                        issues.add(new Issue(Severity.ERROR, Category.INVALID_OVERRIDE, "INVALID_BODY_OVERRIDE",
                                "Invalid " + format + " body override in '" + scenario.name() + "'",
                                "Step '" + stepLabel + "': "
                                        + BodyValidator.formatIssue(language, override.text(), syntax.get(0)),
                                "",
                                "Open scenario '" + scenario.name() + "' and fix the Replace body on step '"
                                        + stepLabel + "'",
                                scenario.id()));
                    }
                }
            }
        }
    }

    private static String bodyLanguage(BodyType type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case JSON -> "json";
            case XML -> "xml";
            default -> null;
        };
    }

    private static void scanGlobals(Project project, String envId, Map<String, Set<String>> refsByVar) {
        VariableResolver resolver = VariableResolver.forItem(project, envId, "");
        List<String> texts = new ArrayList<>();
        collectAuthTexts(project.auth(), texts);
        project.headers().stream().filter(KeyValue::enabled).forEach(h -> {
            texts.add(h.key());
            texts.add(h.value());
        });
        recordUnresolved(texts, resolver, "project defaults", "", Set.of(), refsByVar, new HashMap<>());
    }

    private static void recordUnresolved(List<String> texts, VariableResolver resolver, String locationLabel,
                                         String itemId, Set<String> scenarioVars,
                                         Map<String, Set<String>> refsByVar, Map<String, String> firstItemIdByVar) {
        for (String text : texts) {
            if (text == null || text.isEmpty()) {
                continue;
            }
            Matcher matcher = VariableResolver.REFERENCE.matcher(text);
            while (matcher.find()) {
                String name = matcher.group(1);
                if (DynamicVariables.isKnown(name) || scenarioVars.contains(name)) {
                    continue;
                }
                boolean defined = resolver.isDefined(name);
                if (!defined || isEmptyDefinedValue(resolver, name)) {
                    refsByVar.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(locationLabel);
                    if (!itemId.isEmpty()) {
                        firstItemIdByVar.putIfAbsent(name, itemId);
                    }
                }
            }
        }
    }

    private static boolean isEmptyDefinedValue(VariableResolver resolver, String name) {
        return resolver.hasStaticValue(name) && resolver.value(name).map(String::isBlank).orElse(true);
    }

    private static boolean hasNonBlankValue(Project project, Environment env, String key) {
        if (env != null && env.find(key).map(v -> !v.value().isBlank()).orElse(false)) {
            return true;
        }
        if (project.variables().stream().anyMatch(v -> v.enabled() && key.equals(v.key()) && !v.value().isBlank())) {
            return true;
        }
        return false;
    }

    private static List<String> collectRequestTexts(RequestItem request) {
        List<String> texts = new ArrayList<>();
        texts.add(request.url());
        request.query().stream().filter(KeyValue::enabled).forEach(kv -> {
            texts.add(kv.key());
            texts.add(kv.value());
        });
        request.headers().stream().filter(KeyValue::enabled).forEach(kv -> {
            texts.add(kv.key());
            texts.add(kv.value());
        });
        collectAuthTexts(request.auth(), texts);
        RequestBody body = request.body();
        if (body != null && body.type() != BodyType.NONE) {
            texts.add(body.text());
            texts.add(body.filePath());
            body.form().stream().filter(KeyValue::enabled).forEach(kv -> {
                texts.add(kv.key());
                texts.add(kv.value());
            });
            for (FormPart part : body.parts()) {
                if (part.enabled()) {
                    texts.add(part.name());
                    texts.add(part.kind() == PartKind.FILE ? part.filePath() : part.value());
                }
            }
        }
        return texts;
    }

    private static void collectAuthTexts(AuthConfig auth, List<String> texts) {
        if (auth == null || auth.isInherit() || auth.type() == null) {
            return;
        }
        switch (auth.type()) {
            case BASIC -> {
                texts.add(auth.username());
                texts.add(auth.password());
            }
            case BEARER -> texts.add(auth.token());
            case API_KEY -> {
                texts.add(auth.keyName());
                texts.add(auth.keyValue());
            }
            case NONE, INHERIT -> {
            }
        }
    }

    private static Map<String, Set<String>> collectScenarioProvidedVars(Project project) {
        Map<String, Set<String>> byRequest = new HashMap<>();
        collectScenarios(project.items(), byRequest);
        return byRequest;
    }

    private static void collectScenarios(List<ProjectItem> items, Map<String, Set<String>> byRequest) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                collectScenarios(folder.items(), byRequest);
            } else if (item instanceof ScenarioItem scenario) {
                Set<String> provided = new HashSet<>();
                for (Variable v : scenario.variables()) {
                    if (v.enabled() && !v.key().isBlank()) {
                        provided.add(v.key());
                    }
                }
                if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
                    provided.add("_row");
                    provided.add("_index");
                    provided.add("_total");
                    try {
                        Path p = Path.of(scenario.dataset().filePath());
                        if (Files.isRegularFile(p)) {
                            CsvData.Table table = CsvData.read(p, scenario.dataset());
                            provided.addAll(table.columns());
                        }
                    } catch (Exception ignored) {
                    }
                }
                for (Step step : scenario.steps()) {
                    if (step.extractors() != null) {
                        for (Extractor ext : step.extractors()) {
                            if (!ext.variable().isBlank()) {
                                provided.add(ext.variable());
                            }
                        }
                    }
                    if (!step.requestId().isBlank()) {
                        byRequest.computeIfAbsent(step.requestId(), k -> new HashSet<>()).addAll(provided);
                    }
                }
            }
        }
    }

    private static boolean looksLikeSecret(String name) {
        String compact = name.replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
        return SECRET_NAMES.contains(name.toLowerCase(Locale.ROOT))
                || compact.contains("secret") || compact.contains("password")
                || compact.contains("apikey") || compact.contains("token");
    }

    private static String summarizeRefs(Set<String> refs) {
        List<String> list = new ArrayList<>(refs);
        if (list.size() <= 2) {
            return String.join(", ", list);
        }
        return list.get(0) + ", " + list.get(1) + " and " + (list.size() - 2) + " more";
    }

    private static String ruleLabel(MockRule rule) {
        return rule.name().isBlank() ? rule.match().path() : rule.name();
    }

    private static String projectSlug(String name) {
        if (name == null || name.isBlank()) {
            return "<project>";
        }
        String trimmed = name.trim();
        return trimmed.contains(" ") ? shellQuote(trimmed) : trimmed;
    }

    private static String shellQuote(String text) {
        return "\"" + text.replace("\"", "\\\"") + "\"";
    }
}
