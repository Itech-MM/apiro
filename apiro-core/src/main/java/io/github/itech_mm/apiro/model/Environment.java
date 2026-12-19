package io.github.itech_mm.apiro.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public record Environment(String id, String name, List<Variable> variables, boolean mock, EnvironmentAccess access) {

    public Environment {
        id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
        name = name == null ? "" : name;
        variables = variables == null ? List.of() : List.copyOf(variables);
    }

    public Environment(String id, String name, List<Variable> variables) {
        this(id, name, variables, false, null);
    }

    public Environment(String id, String name, List<Variable> variables, boolean mock) {
        this(id, name, variables, mock, null);
    }

    public Environment withVariables(List<Variable> next) {
        return new Environment(id, name, next, mock, access);
    }

    public Environment withMock(boolean next) {
        return new Environment(id, name, variables, next, access);
    }

    public Environment withAccess(EnvironmentAccess next) {
        return new Environment(id, name, variables, mock, next);
    }

    public EnvironmentAccess effectiveAccess() {
        if (mock) {
            return EnvironmentAccess.EXECUTE;
        }
        if (access != null) {
            return access;
        }
        return EnvironmentAccess.looksProduction(name) ? EnvironmentAccess.READ : EnvironmentAccess.EXECUTE;
    }

    public static Environment of(String name, List<Variable> variables) {
        return new Environment(null, name, variables);
    }

    public static Environment mock(String name, List<Variable> variables) {
        return new Environment(null, name, variables, true, null);
    }

    public Optional<Variable> find(String key) {
        return variables.stream()
                .filter(v -> v.enabled() && v.key().equals(key))
                .findFirst();
    }
}
