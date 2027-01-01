package io.github.itech_mm.apiro.mcp.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.mcp.ExecutionGuard;
import io.github.itech_mm.apiro.mcp.Level;
import io.github.itech_mm.apiro.mcp.McpError;
import io.github.itech_mm.apiro.mcp.McpException;
import io.github.itech_mm.apiro.mcp.ToolContext;
import io.github.itech_mm.apiro.mcp.policy.Decision;
import io.github.itech_mm.apiro.mcp.policy.DefaultPolicyEngine;
import io.github.itech_mm.apiro.mcp.policy.ToolCall;
import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HistoryPayload;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestHistoryEntry;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.RequestHistoryPayloadStore;
import io.github.itech_mm.apiro.repository.RequestHistoryStore;
import io.github.itech_mm.apiro.repository.RunHistoryStore;
import io.github.itech_mm.apiro.service.assist.Redactor;
import io.github.itech_mm.apiro.service.history.RequestHistories;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.RequestTransport;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.mock.MockState;
import io.github.itech_mm.apiro.service.mock.MockTransport;
import io.github.itech_mm.apiro.service.scenario.RunRecords;
import io.github.itech_mm.apiro.service.scenario.StepSender;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.workspace.ProjectLookup;
import java.io.IOException;
import java.net.URI;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class ExecuteSupport {

    static final ScheduledExecutorService TIMERS = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "apiro-mcp-timeout");
        thread.setDaemon(true);
        return thread;
    });

    record TimeoutHandle(CancelToken token, AtomicBoolean timedOut, ScheduledFuture<?> future) implements AutoCloseable {
        @Override
        public void close() {
            if (future != null) {
                future.cancel(false);
            }
        }
    }

    private ExecuteSupport() {
    }

    static Environment resolveEnvironment(ToolContext context, Project project, String envRef,
                                          ToolContext.OpenedProject opened) {
        if (envRef != null && !envRef.isBlank()) {
            return context.workspace().findEnvironment(project, envRef);
        }
        String defaultId = OutputSupport.defaultEnvId(project, opened.opened().state());
        if (defaultId.isBlank()) {
            throw new McpException(McpError.validation(
                    "No default environment is selected for project '" + opened.name() + "'.",
                    "Pass 'environment' or call apiro_list_environments to see available environments."));
        }
        return project.findEnvironment(defaultId)
                .orElseThrow(() -> new McpException(McpError.notFound(
                        "Default environment not found in project '" + opened.name() + "'.",
                        "Pass 'environment' using a name or id from apiro_list_environments.")));
    }

    static void rejectSecretOverrides(Project project, Environment env, Map<String, String> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            return;
        }
        Set<String> secretKeys = new LinkedHashSet<>();
        for (Variable v : project.variables()) {
            if (v.secret()) {
                secretKeys.add(v.key().toLowerCase(Locale.ROOT));
            }
        }
        if (env != null) {
            for (Variable v : env.variables()) {
                if (v.secret()) {
                    secretKeys.add(v.key().toLowerCase(Locale.ROOT));
                }
            }
        }
        for (String key : overrides.keySet()) {
            if (secretKeys.contains(key.toLowerCase(Locale.ROOT))) {
                throw new McpException(McpError.secretRequired(
                        "Variable '" + key + "' is a secret and cannot be supplied via MCP.",
                        "Ask the user to set '" + key + "' directly inside Apiro."));
            }
        }
    }

    static RequestTransport selectTransport(ToolContext context, Project project, String envId, MockState state) {
        if (MockTransport.isMock(project, envId)) {
            return new MockTransport(project, envId, state == null ? new MockState() : state);
        }
        RequestTransport real = context.execution().transport();
        if (real == null) {
            throw new McpException(McpError.internal(
                    "No HTTP transport is configured for real network sends.",
                    "Start the server via 'apiro mcp serve' or target a mock environment."));
        }
        return real;
    }

    static StepSender guardedStepSender(ToolContext context, Project project, Environment env,
                                        String toolName, String projectName,
                                        ExecutionGuard guard, String envBaseHost) {
        RequestTransport real = MockTransport.isMock(project, env.id()) ? null : context.execution().transport();
        if (!MockTransport.isMock(project, env.id()) && real == null) {
            throw new McpException(McpError.internal(
                    "No HTTP transport is configured for real network sends.",
                    "Start the server via 'apiro mcp serve' or target a mock environment."));
        }
        StepSender delegate = MockTransport.steps(project, env.id(), real, true, true);
        return new StepSender() {
            @Override
            public SendOutcome send(PreparedRequest request, CancelToken token) {
                checkRequestPolicy(context, toolName, projectName, env, request.method(), request.url(), envBaseHost);
                checkAndConsumeDailySend(context);
                guard.consumeSendBudget(1);
                return delegate.send(request, token);
            }

            @Override
            public void reset() {
                delegate.reset();
            }
        };
    }

    static void checkAndConsumeDailySend(ToolContext context) {
        if (context == null || context.execution() == null || context.execution().usageLedger() == null) {
            return;
        }
        Integer maxSendsPerDay = null;
        if (context.entitlements() != null) {
            io.github.itech_mm.apiro.mcp.license.EntitlementResult ent =
                    context.entitlements().check(io.github.itech_mm.apiro.mcp.license.Feature.MCP_SERVER);
            if (ent.allowed()) {
                maxSendsPerDay = ent.limits().maxSendsPerDay();
            }
        }
        io.github.itech_mm.apiro.mcp.license.UsageLedger ledger = context.execution().usageLedger();
        if (!ledger.tryConsumeSend(1, maxSendsPerDay)) {
            throw new McpException(McpError.quotaExceeded(
                    "Daily send quota exhausted (" + maxSendsPerDay + " sends/day).",
                    "Wait until " + ledger.resetsAt() + " or upgrade your license tier."));
        }
    }

    static String envBaseHost(Project project, String envId) {
        VariableResolver resolver = VariableResolver.forItem(project, envId, "");
        String baseUrl = resolver.value("baseUrl").map(resolver::resolve).orElse("");
        return extractHost(baseUrl);
    }

    static String extractHost(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        String trimmed = rawUrl.trim();
        if (trimmed.contains("${")) {
            int schemeIdx = trimmed.indexOf("://");
            if (schemeIdx < 0) {
                return "";
            }
            String after = trimmed.substring(schemeIdx + 3);
            int slash = after.indexOf('/');
            String authority = slash < 0 ? after : after.substring(0, slash);
            if (authority.contains("${")) {
                return "";
            }
            int colon = authority.indexOf(':');
            return (colon < 0 ? authority : authority.substring(0, colon)).toLowerCase(Locale.ROOT);
        }
        try {
            URI uri = URI.create(trimmed);
            String host = uri.getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException error) {
            return "";
        }
    }

    static void checkRequestPolicy(ToolContext context, String toolName, String projectName,
                                   Environment env, HttpMethod method, String url, String envBaseHost) {
        String host = extractHost(url);
        ToolCall call = new ToolCall(toolName, Level.EXECUTE, projectName, env.name(), method, host, Map.of());
        Decision decision;
        if (context.policy() instanceof DefaultPolicyEngine engine) {
            decision = engine.checkExecute(call, context.policyContext(), env.mock(), envBaseHost, env.access());
        } else {
            decision = context.policy().check(call, context.policyContext());
        }
        if (!decision.allowed()) {
            throw new McpException(new McpError(decision.code(), decision.message(), decision.hint()));
        }
    }

    static void checkScenarioPolicy(ToolContext context, String toolName, String projectName,
                                    Project project, Environment env, ScenarioItem scenario,
                                    List<Variable> runtimeVars, String envBaseHost) {
        ToolCall baseCall = new ToolCall(toolName, Level.EXECUTE, projectName, env.name(), null, null, Map.of());
        Decision baseDecision;
        if (context.policy() instanceof DefaultPolicyEngine engine) {
            baseDecision = engine.checkExecute(baseCall, context.policyContext(), env.mock(), envBaseHost, env.access());
        } else {
            baseDecision = context.policy().check(baseCall, context.policyContext());
        }
        if (!baseDecision.allowed()) {
            throw new McpException(new McpError(baseDecision.code(), baseDecision.message(), baseDecision.hint()));
        }

        List<Variable> mergedVars = new ArrayList<>();
        mergedVars.addAll(scenario.variables());
        mergedVars.addAll(runtimeVars);

        List<String> blocked = new ArrayList<>();
        for (Step step : scenario.steps()) {
            String stepLabel = step.name().isBlank() ? step.id() : step.name();
            if (step.requestId().isBlank()) {
                continue;
            }
            Optional<ProjectItem> found = project.findItem(step.requestId());
            if (!(found.orElse(null) instanceof RequestItem req)) {
                continue;
            }
            HttpMethod method = req.method();
            String url = step.urlOverride().isBlank() ? req.url() : step.urlOverride();
            try {
                PreparedRequest prepared = RequestPreparer.prepare(
                        project, env.id(), step.requestId(), mergedVars, List.of(),
                        step.headers(), step.bodyOverride(), step.query(), step.urlOverride(), null);
                method = prepared.method();
                url = prepared.url();
            } catch (RuntimeException ignored) {
            }
            String host = extractHost(url);
            List<String> reasons = new ArrayList<>();
            if (!DefaultPolicyEngine.isSafeMethod(method) && !context.policyContext().allowUnsafeFor(projectName, env.name())) {
                reasons.add("method " + method.name() + " blocked");
            }
            if (!host.isBlank() && !context.policyContext().isHostAllowed(host, envBaseHost)) {
                reasons.add("host '" + host + "' not allowed");
            }
            if (!reasons.isEmpty()) {
                blocked.add(stepLabel + " (" + String.join(", ", reasons) + ")");
            }
        }

        if (!blocked.isEmpty()) {
            throw new McpException(McpError.policyDenied(
                    "Scenario '" + scenario.name() + "' has blocked step(s): " + String.join("; ", blocked) + ".",
                    "Ask the user to restart with --allow-unsafe and/or --allow-host <host> for the listed steps."));
        }
    }

    static List<KeyValue> parseKeyValues(JsonObject args, String key) {
        Map<String, String> map = OutputSupport.stringMap(args, key);
        if (map.isEmpty()) {
            return List.of();
        }
        List<KeyValue> list = new ArrayList<>(map.size());
        map.forEach((k, v) -> list.add(KeyValue.of(k, v)));
        return list;
    }

    static BodyOverride parseBodyOverride(JsonObject args) {
        List<FieldOverride> fields = new ArrayList<>();
        if (args.has("set") && args.get("set").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : args.getAsJsonObject("set").entrySet()) {
                fields.add(toFieldOverride(entry.getKey(), entry.getValue()));
            }
        }
        if (args.has("remove") && args.get("remove").isJsonArray()) {
            for (JsonElement elem : args.getAsJsonArray("remove")) {
                if (elem != null && elem.isJsonPrimitive()) {
                    String path = elem.getAsString();
                    if (!path.isBlank()) {
                        fields.add(FieldOverride.of(path, FieldOverride.ValueType.REMOVE, ""));
                    }
                }
            }
        }
        return fields.isEmpty() ? null : BodyOverride.patch(fields);
    }

    private static FieldOverride toFieldOverride(String path, JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return FieldOverride.of(path, FieldOverride.ValueType.NULL, "");
        }
        if (value.isJsonPrimitive()) {
            var prim = value.getAsJsonPrimitive();
            if (prim.isBoolean()) {
                return FieldOverride.of(path, FieldOverride.ValueType.BOOLEAN, prim.getAsString());
            }
            if (prim.isNumber()) {
                return FieldOverride.of(path, FieldOverride.ValueType.NUMBER, prim.getAsString());
            }
            return FieldOverride.of(path, FieldOverride.ValueType.STRING, prim.getAsString());
        }
        return FieldOverride.of(path, FieldOverride.ValueType.JSON, value.toString());
    }

    static TimeoutHandle withTimeout(CancelToken parent, long timeoutMillis) {
        AtomicBoolean timedOut = new AtomicBoolean();
        ScheduledFuture<?> future = TIMERS.schedule(() -> {
            timedOut.set(true);
            parent.cancel();
        }, Math.max(50L, timeoutMillis), TimeUnit.MILLISECONDS);
        return new TimeoutHandle(parent, timedOut, future);
    }

    static Path resolveContainedPath(Path projectFile, String rawPath, String label) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        Path root = projectFile.toAbsolutePath().normalize().getParent();
        if (root == null) {
            throw new McpException(McpError.policyDenied(
                    "Cannot resolve " + label + " directory for project.",
                    "Ensure the project file resides in a valid directory."));
        }
        Path candidate;
        try {
            Path given = Path.of(rawPath.trim());
            candidate = given.isAbsolute() ? given.normalize() : root.resolve(given).normalize();
        } catch (InvalidPathException error) {
            throw new McpException(McpError.validation(
                    "Invalid " + label + " path: " + rawPath,
                    "Supply a relative path inside the project directory."));
        }
        if (!candidate.startsWith(root)) {
            throw new McpException(McpError.policyDenied(
                    "Path '" + rawPath + "' escapes the exposed project directory.",
                    "Use a relative path inside the project directory for " + label + "."));
        }
        return candidate;
    }

    static String saveRequestHistory(Path projectFile, String projectId, RequestItem sent, String envName,
                                     long sentAt, long elapsed, SendOutcome outcome, boolean isMock,
                                     PreparedRequest prepared, Redactor redactor) {
        Optional<RequestHistoryEntry> maybeEntry = RequestHistories.of(
                sent, envName, sentAt, elapsed, outcome, isMock, RequestHistoryEntry.ORIGIN_MCP);
        if (maybeEntry.isEmpty()) {
            return "";
        }
        RequestHistoryEntry entry = maybeEntry.get();
        List<RequestHistoryEntry> next = RequestHistories.add(
                RequestHistoryStore.load(projectFile, projectId), entry, RequestHistories.LIMIT);
        try {
            RequestHistoryStore.save(projectFile, projectId, next);
            Optional<HistoryPayload> maybePayload = RequestHistories.payloadOf(entry, sent, prepared, outcome);
            if (maybePayload.isPresent()) {
                HistoryPayload safePayload = redactPayload(maybePayload.get(), redactor);
                Set<String> keep = new LinkedHashSet<>();
                for (RequestHistoryEntry kept : next) {
                    keep.add(kept.id());
                }
                RequestHistoryPayloadStore.upsertAndPrune(projectFile, projectId, safePayload, keep);
            }
        } catch (IOException ignored) {
            return "";
        }
        return entry.id();
    }

    static HistoryPayload redactPayload(HistoryPayload raw, Redactor redactor) {
        if (redactor == null) {
            return raw;
        }
        List<KeyValue> reqHeaders = raw.requestHeaders().stream()
                .map(h -> new KeyValue(h.key(), redactor.redactHeader(h.key(), h.value()), h.enabled()))
                .toList();
        List<KeyValue> resHeaders = raw.responseHeaders().stream()
                .map(h -> new KeyValue(h.key(), redactor.redactHeader(h.key(), h.value()), h.enabled()))
                .toList();
        RequestBody reqBody = raw.requestBody();
        RequestBody safeReqBody = reqBody.text().isEmpty()
                ? reqBody
                : new RequestBody(reqBody.type(), redactor.redactBodyText(reqBody.text()), reqBody.contentType(),
                        reqBody.charset(), reqBody.form(), reqBody.parts(), reqBody.filePath());
        return new HistoryPayload(
                raw.entryId(),
                raw.method(),
                redactor.redactUrl(raw.urlTemplate()),
                redactor.redactUrl(raw.resolvedUrl()),
                reqHeaders,
                safeReqBody,
                raw.status(),
                resHeaders,
                redactor.redactBodyText(raw.responseBodySnippet()));
    }

    static RunRecord withMcpOrigin(RunRecord base) {
        return new RunRecord(
                base.id(), base.startedAt(), base.scenarioName(), base.environmentName(), base.state(),
                base.message(), base.millis(), base.steps(), base.log(), base.mocked(),
                RequestHistoryEntry.ORIGIN_MCP);
    }

    static void saveRunRecord(Path projectFile, String projectId, String scenarioId, RunRecord record) {
        List<RunRecord> next = RunRecords.add(
                RunHistoryStore.load(projectFile, projectId, scenarioId), record, RunRecords.LIMIT);
        try {
            RunHistoryStore.save(projectFile, projectId, scenarioId, next);
        } catch (IOException ignored) {
            return;
        }
    }

    static List<ProjectLookup.FoundScenario> selectScenarios(ToolContext context, Project project, JsonObject args) {
        List<ProjectLookup.FoundScenario> all = context.workspace().scenarios(project);
        List<String> requestedIds = stringList(args, "scenarioIds");
        String folderRef = Schemas.str(args, "folderId");
        List<String> affectedBy = stringList(args, "affectedBy");

        List<ProjectLookup.FoundScenario> selected = new ArrayList<>();
        if (!requestedIds.isEmpty()) {
            for (String id : requestedIds) {
                selected.add(context.workspace().findScenario(project, id));
            }
        } else if (folderRef != null) {
            ProjectLookup.FolderPath folder = context.workspace().findFolder(project, folderRef);
            Set<String> folderScenarios = new LinkedHashSet<>();
            collectScenarioIds(folder.folder().items(), folderScenarios);
            for (ProjectLookup.FoundScenario fs : all) {
                if (folderScenarios.contains(fs.scenario().id())) {
                    selected.add(fs);
                }
            }
        } else {
            selected.addAll(all);
        }

        if (!affectedBy.isEmpty()) {
            Set<String> targets = new LinkedHashSet<>();
            for (String ref : affectedBy) {
                targets.add(ref.trim().toLowerCase(Locale.ROOT));
            }
            selected = selected.stream()
                    .filter(fs -> scenarioMatches(project, fs.scenario(), targets))
                    .toList();
        }
        return selected;
    }

    private static void collectScenarioIds(List<ProjectItem> items, Set<String> out) {
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem scenario) {
                out.add(scenario.id());
            } else if (item instanceof Folder folder) {
                collectScenarioIds(folder.items(), out);
            }
        }
    }

    private static boolean scenarioMatches(Project project, ScenarioItem scenario, Set<String> targets) {
        for (Step step : scenario.steps()) {
            if (targets.contains(step.requestId().toLowerCase(Locale.ROOT))) {
                return true;
            }
            Optional<ProjectItem> item = project.findItem(step.requestId());
            if (item.orElse(null) instanceof RequestItem req) {
                String url = req.url().toLowerCase(Locale.ROOT);
                String name = req.name().toLowerCase(Locale.ROOT);
                for (String target : targets) {
                    if (url.contains(target) || name.contains(target)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static List<String> stringList(JsonObject args, String key) {
        if (args == null || !args.has(key) || !args.get(key).isJsonArray()) {
            return List.of();
        }
        JsonArray arr = args.getAsJsonArray(key);
        List<String> out = new ArrayList<>();
        for (JsonElement elem : arr) {
            if (elem != null && elem.isJsonPrimitive()) {
                String value = elem.getAsString();
                if (!value.isBlank()) {
                    out.add(value.trim());
                }
            }
        }
        return out;
    }

    static boolean boolArg(JsonObject args, String key, boolean fallback) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull() || !args.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return args.get(key).getAsBoolean();
    }
}
