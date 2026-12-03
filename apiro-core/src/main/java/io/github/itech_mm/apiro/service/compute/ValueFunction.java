package io.github.itech_mm.apiro.service.compute;

public interface ValueFunction {

    FunctionDescriptor descriptor();

    String apply(Inputs inputs, FunctionContext context);
}
