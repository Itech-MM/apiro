package io.github.itech_mm.apiro.service.compute;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class FunctionRegistry {

    private static final FunctionRegistry BUILT_IN = new FunctionRegistry(builtInFunctions());

    private final Map<String, ValueFunction> functions = new LinkedHashMap<>();

    public FunctionRegistry(List<ValueFunction> available) {
        for (ValueFunction function : available) {
            String id = function.descriptor().id();
            if (functions.put(id, function) != null) {
                throw new IllegalStateException("Duplicate function id: " + id);
            }
        }
    }

    public static FunctionRegistry builtIn() {
        return BUILT_IN;
    }

    private static List<ValueFunction> builtInFunctions() {
        List<ValueFunction> all = new ArrayList<>();
        all.addAll(ValueFunctions.all());
        all.addAll(EncodingFunctions.all());
        all.addAll(DataFunctions.all());
        all.addAll(DigestFunctions.all());
        return all;
    }

    public Optional<ValueFunction> find(String id) {
        return Optional.ofNullable(functions.get(id));
    }

    public List<FunctionDescriptor> descriptors() {
        return functions.values().stream().map(ValueFunction::descriptor).toList();
    }
}
