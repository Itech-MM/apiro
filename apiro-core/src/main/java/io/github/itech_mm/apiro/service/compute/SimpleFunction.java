package io.github.itech_mm.apiro.service.compute;

import java.util.List;
import java.util.function.BiFunction;

record SimpleFunction(FunctionDescriptor descriptor, BiFunction<Inputs, FunctionContext, String> body)
        implements ValueFunction {

    static ValueFunction of(String group, String id, String label, BiFunction<Inputs, FunctionContext, String> body,
                            Parameter... parameters) {
        return new SimpleFunction(new FunctionDescriptor(id, label, group, List.of(parameters)), body);
    }

    @Override
    public String apply(Inputs inputs, FunctionContext context) {
        return body.apply(inputs, context);
    }
}
