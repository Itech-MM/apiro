package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public record Folder(String id, String name, AuthConfig auth, List<KeyValue> headers, List<Variable> variables,
                     RequestSettings settings, List<ProjectItem> items, List<ComputedVariable> computed)
        implements ProjectItem {

    public Folder {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        headers = headers == null ? List.of() : List.copyOf(headers);
        variables = variables == null ? List.of() : List.copyOf(variables);
        items = items == null ? List.of() : List.copyOf(items);
        computed = computed == null ? List.of() : List.copyOf(computed);
    }

    public Folder(String id, String name, AuthConfig auth, List<KeyValue> headers, List<Variable> variables,
                  RequestSettings settings, List<ProjectItem> items) {
        this(id, name, auth, headers, variables, settings, items, null);
    }

    public static Folder of(String name, List<ProjectItem> items) {
        return new Folder(null, name, null, null, null, null, items);
    }

    public Folder withId(String next) {
        return new Folder(next, name, auth, headers, variables, settings, items, computed);
    }

    public Folder withName(String next) {
        return new Folder(id, next, auth, headers, variables, settings, items, computed);
    }

    public Folder withItems(List<ProjectItem> next) {
        return new Folder(id, name, auth, headers, variables, settings, next, computed);
    }

    public Folder withVariables(List<Variable> next) {
        return new Folder(id, name, auth, headers, next, settings, items, computed);
    }

    public Folder withAuth(AuthConfig next) {
        return new Folder(id, name, next, headers, variables, settings, items, computed);
    }

    public Folder withComputed(List<ComputedVariable> next) {
        return new Folder(id, name, auth, headers, variables, settings, items, next);
    }

    public Optional<ProjectItem> find(String targetId) {
        for (ProjectItem item : items) {
            if (item.id().equals(targetId)) {
                return Optional.of(item);
            }
            if (item instanceof Folder folder) {
                Optional<ProjectItem> found = folder.find(targetId);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }
}