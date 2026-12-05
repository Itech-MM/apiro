package io.github.itech_mm.apiro.service.prerequisite;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Condition;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Prerequisite;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.capture.CapturedValues;
import io.github.itech_mm.apiro.service.capture.Captures;
import io.github.itech_mm.apiro.service.capture.Expiry;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Prerequisites {

    public interface Host {

        List<CapturedValues.Entry> captured();

        SendOutcome send(RequestItem request);

        List<Captures.Result> capture(RequestItem request, ResponseData response);
    }

    public record Outcome(boolean success, List<String> sent, String error, SendOutcome failure) {
    }

    private static final class Stop extends RuntimeException {

        private final transient SendOutcome failure;

        private Stop(String message, SendOutcome failure) {
            super(message);
            this.failure = failure;
        }
    }

    private final Project project;
    private final String environmentId;
    private final Host host;
    private final Set<String> running = new LinkedHashSet<>();
    private final Set<String> done = new LinkedHashSet<>();
    private final List<String> sent = new ArrayList<>();
    private String origin;

    private Prerequisites(Project project, String environmentId, Host host) {
        this.project = project;
        this.environmentId = environmentId;
        this.host = host;
    }

    public static Outcome run(Project project, String environmentId, String requestId, Host host) {
        Prerequisites runner = new Prerequisites(project, environmentId, host);
        runner.origin = requestId;
        try {
            runner.before(requestId);
            return new Outcome(true, List.copyOf(runner.sent), "", null);
        } catch (Stop stop) {
            return new Outcome(false, List.copyOf(runner.sent), stop.getMessage(), stop.failure);
        }
    }

    public static List<Prerequisite> effective(Project project, String itemId) {
        Map<String, Prerequisite> merged = new LinkedHashMap<>();
        merge(merged, project.prerequisites());
        for (ProjectItem item : path(project.items(), itemId)) {
            if (item instanceof Folder folder) {
                merge(merged, folder.prerequisites());
            } else if (item instanceof RequestItem request) {
                merge(merged, request.prerequisites());
            }
        }
        return merged.values().stream().filter(Prerequisite::enabled).toList();
    }

    public static Map<String, String> choices(Project project) {
        Map<String, String> found = new LinkedHashMap<>();
        collect(found, project.items(), "");
        return found;
    }

    private static void collect(Map<String, String> found, List<ProjectItem> items, String prefix) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                collect(found, folder.items(), prefix + folder.name() + " / ");
            } else if (item instanceof RequestItem request) {
                found.put(request.id(), prefix + request.name());
            }
        }
    }

    private static void merge(Map<String, Prerequisite> target, List<Prerequisite> layer) {
        for (Prerequisite row : layer) {
            if (!row.requestId().isEmpty()) {
                target.put(row.requestId(), row);
            }
        }
    }

    private void before(String requestId) {
        running.add(requestId);
        for (Prerequisite row : effective(project, requestId)) {
            String target = row.requestId();
            if (target.equals(requestId) || target.equals(origin) || done.contains(target)
                    || !isDue(row.when(), requestId)) {
                continue;
            }
            RequestItem request = project.findItem(target)
                    .filter(RequestItem.class::isInstance)
                    .map(RequestItem.class::cast)
                    .orElseThrow(() -> new Stop("A request set to run first no longer exists", null));
            if (running.contains(target)) {
                if (inherited(requestId, target)) {
                    continue;
                }
                throw new Stop("'" + request.name() + "' is set to run before itself", null);
            }
            before(target);
            send(request);
            done.add(target);
        }
        running.remove(requestId);
    }

    private boolean inherited(String requestId, String target) {
        return project.findItem(requestId)
                .filter(RequestItem.class::isInstance)
                .map(RequestItem.class::cast)
                .map(item -> item.prerequisites().stream().noneMatch(row -> row.requestId().equals(target)))
                .orElse(true);
    }

    private void send(RequestItem request) {
        SendOutcome outcome = host.send(request);
        sent.add(request.id());
        String label = "'" + request.name() + "' ran first and ";
        if (outcome instanceof SendOutcome.Failed failed) {
            throw new Stop(label + "failed: " + failed.message(), outcome);
        }
        if (!(outcome instanceof SendOutcome.Done done)) {
            throw new Stop(label + "was cancelled", outcome);
        }
        ResponseData response = done.result().response();
        if (response.status() >= 400) {
            throw new Stop(label + "returned status " + response.status(), outcome);
        }
        for (Captures.Result result : host.capture(request, response)) {
            if (!result.success()) {
                Capture capture = result.capture();
                throw new Stop(label + "could not capture '" + capture.name() + "': " + result.error(), outcome);
            }
        }
    }

    private boolean isDue(Condition condition, String requestId) {
        if (condition.kind() == Condition.Kind.ALWAYS) {
            return true;
        }
        List<CapturedValues.Entry> entries = host.captured();
        List<Variable> layer = entries.stream().map(entry -> Variable.of(entry.name(), entry.value())).toList();
        VariableResolver resolver = VariableResolver.forItem(project, environmentId, requestId, List.of(),
                List.of(), layer);
        String value = resolver.value(condition.variable()).map(resolver::resolve).orElse("");
        return switch (condition.kind()) {
            case ALWAYS -> true;
            case IF_EMPTY -> value.isBlank();
            case IF_EXPIRED -> value.isBlank() || Expiry.isExpired(value, expiry(entries, condition.variable(), value),
                    Instant.now());
            case IF_MATCHES -> value.equals(resolver.resolve(condition.value()));
        };
    }

    private static Long expiry(List<CapturedValues.Entry> entries, String name, String value) {
        return entries.stream()
                .filter(entry -> entry.name().equals(name) && entry.value().equals(value))
                .findFirst()
                .map(CapturedValues.Entry::expiresAt)
                .orElse(null);
    }

    private static List<ProjectItem> path(List<ProjectItem> items, String id) {
        for (ProjectItem item : items) {
            if (item.id().equals(id)) {
                return List.of(item);
            }
            if (item instanceof Folder folder) {
                List<ProjectItem> inner = path(folder.items(), id);
                if (!inner.isEmpty()) {
                    List<ProjectItem> found = new ArrayList<>();
                    found.add(folder);
                    found.addAll(inner);
                    return found;
                }
            }
        }
        return List.of();
    }
}
