package io.github.itech_mm.apiro.service.workspace;

import io.github.itech_mm.apiro.model.AuthConfig;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.FormPart;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.PartKind;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.project.Inheritance;
import io.github.itech_mm.apiro.service.variables.DynamicVariables;
import io.github.itech_mm.apiro.service.variables.VariableResolver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record RequestDetails(String id, String request, String method, String url, List<Entry> query, List<Entry> headers,
                      Auth auth, Body body, List<Used> variables) {

    private static final Pattern ONLY_REFERENCES = Pattern.compile("(\\$\\{[^}]+})+");
    private static final String HIDDEN = "(hidden)";

    public record Entry(String name, String value, boolean enabled) {
    }

    public record Auth(String type, String username, String password, String token, String keyName, String keyValue,
                String from) {
    }

    public record Part(String name, String value, String file, boolean enabled) {
    }

    public record Body(String type, String contentType, String text, List<Entry> form, List<Part> parts, String file) {
    }

    public record Used(String name, String value, String from, boolean secret) {
    }

    public static RequestDetails of(Project project, ProjectLookup.Found found, Environment environment) {
        RequestItem request = found.request();
        Inheritance.Effective effective = Inheritance.forItem(project, request.id()).orElseThrow();
        List<Folder> folders = foldersAround(project.items(), request.id()).orElse(List.of());

        List<Entry> query = request.query().stream()
                .map(RequestDetails::entry)
                .toList();
        List<Entry> headers = new ArrayList<>(effective.headers().stream().map(RequestDetails::entry).toList());
        request.headers().stream()
                .filter(header -> !header.enabled())
                .forEach(header -> headers.add(entry(header)));

        return new RequestDetails(request.id(), found.path(), request.method().name(), request.url(), query,
                List.copyOf(headers), auth(effective.auth(), authSource(request, folders)), body(request.body()),
                used(project, folders, environment, texts(request, effective)));
    }

    private static Entry entry(KeyValue pair) {
        return new Entry(pair.key(), pair.value(), pair.enabled());
    }

    private static String authSource(RequestItem request, List<Folder> folders) {
        if (request.auth() != null && !request.auth().isInherit()) {
            return "this request";
        }
        for (int i = folders.size() - 1; i >= 0; i--) {
            AuthConfig auth = folders.get(i).auth();
            if (auth != null && !auth.isInherit()) {
                return "folder '" + folders.get(i).name() + "'";
            }
        }
        return "project";
    }

    private static Auth auth(AuthConfig auth, String from) {
        return switch (auth.type()) {
            case BASIC -> new Auth("Basic", auth.username(), hidden(auth.password()), null, null, null, from);
            case BEARER -> new Auth("Bearer", null, null, hidden(auth.token()), null, null, from);
            case API_KEY -> new Auth("API key", null, null, null, auth.keyName(), hidden(auth.keyValue()), from);
            case NONE, INHERIT -> new Auth("None", null, null, null, null, null, from);
        };
    }

    private static String hidden(String value) {
        return value.isEmpty() || ONLY_REFERENCES.matcher(value).matches() ? value : HIDDEN;
    }

    public static Body body(RequestBody body) {
        List<Entry> form = body.form().stream().map(RequestDetails::entry).toList();
        List<Part> parts = body.parts().stream()
                .map(part -> part.kind() == PartKind.FILE
                        ? new Part(part.name(), null, part.filePath(), part.enabled())
                        : new Part(part.name(), part.value(), null, part.enabled()))
                .toList();
        return switch (body.type()) {
            case NONE -> new Body("NONE", null, null, null, null, null);
            case FORM -> new Body("FORM", body.effectiveContentType(), null, form, null, null);
            case MULTIPART -> new Body("MULTIPART", body.effectiveContentType(), null, null, parts, null);
            case BINARY -> new Body("BINARY", body.effectiveContentType(), null, null, null, body.filePath());
            case JSON, XML, TEXT, HTML -> new Body(body.type().name(), body.effectiveContentType(), body.text(),
                    null, null, null);
        };
    }

    private static List<String> texts(RequestItem request, Inheritance.Effective effective) {
        List<String> texts = new ArrayList<>();
        texts.add(request.url());
        request.query().stream().filter(KeyValue::enabled).forEach(pair -> add(texts, pair));
        effective.headers().forEach(pair -> add(texts, pair));
        AuthConfig auth = effective.auth();
        switch (auth.type()) {
            case BASIC -> texts.addAll(List.of(auth.username(), auth.password()));
            case BEARER -> texts.add(auth.token());
            case API_KEY -> texts.addAll(List.of(auth.keyName(), auth.keyValue()));
            case NONE, INHERIT -> {
            }
        }
        RequestBody body = request.body();
        switch (body.type()) {
            case JSON, XML, TEXT, HTML -> texts.add(body.text());
            case FORM -> body.form().stream().filter(KeyValue::enabled).forEach(pair -> add(texts, pair));
            case MULTIPART -> {
                for (FormPart part : body.parts()) {
                    if (part.enabled()) {
                        texts.add(part.name());
                        texts.add(part.kind() == PartKind.FILE ? part.filePath() : part.value());
                    }
                }
            }
            case BINARY -> texts.add(body.filePath());
            case NONE -> {
            }
        }
        return texts;
    }

    private static void add(List<String> texts, KeyValue pair) {
        texts.add(pair.key());
        texts.add(pair.value());
    }

    private static List<Used> used(Project project, List<Folder> folders, Environment environment,
                                   List<String> texts) {
        Deque<String> pending = new ArrayDeque<>();
        texts.forEach(text -> references(text, pending));
        Set<String> seen = new LinkedHashSet<>();
        List<Used> result = new ArrayList<>();
        while (!pending.isEmpty()) {
            String name = pending.removeFirst();
            if (!seen.add(name)) {
                continue;
            }
            String from = null;
            Optional<Variable> variable = Optional.empty();
            for (int i = folders.size() - 1; i >= 0 && variable.isEmpty(); i--) {
                variable = find(folders.get(i).variables(), name);
                from = "folder '" + folders.get(i).name() + "'";
            }
            if (variable.isEmpty() && environment != null) {
                variable = find(environment.variables(), name);
                from = "environment '" + environment.name() + "'";
            }
            if (variable.isEmpty()) {
                variable = find(project.variables(), name);
                from = "project";
            }
            if (variable.isEmpty()) {
                result.add(new Used(name, null, DynamicVariables.isKnown(name) ? "generated" : "missing", false));
                continue;
            }
            Variable value = variable.get();
            references(value.value(), pending);
            String shown = !value.secret() ? value.value() : value.value().isEmpty() ? "" : HIDDEN;
            result.add(new Used(name, shown, from, value.secret()));
        }
        return result;
    }

    private static void references(String text, Deque<String> into) {
        Matcher matcher = VariableResolver.REFERENCE.matcher(text);
        while (matcher.find()) {
            into.addLast(matcher.group(1));
        }
    }

    private static Optional<Variable> find(List<Variable> variables, String name) {
        return variables.stream()
                .filter(variable -> variable.enabled() && variable.key().equals(name))
                .findFirst();
    }

    private static Optional<List<Folder>> foldersAround(List<ProjectItem> items, String requestId) {
        for (ProjectItem item : items) {
            if (item.id().equals(requestId)) {
                return Optional.of(new ArrayList<>());
            }
            if (item instanceof Folder folder) {
                Optional<List<Folder>> inner = foldersAround(folder.items(), requestId);
                if (inner.isPresent()) {
                    inner.get().add(0, folder);
                    return inner;
                }
            }
        }
        return Optional.empty();
    }
}
