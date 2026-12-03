package io.github.itech_mm.apiro.service.compute;

import java.util.List;

public record FunctionDescriptor(String id, String label, String group, List<Parameter> parameters) {

    public FunctionDescriptor {
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
    }
}
