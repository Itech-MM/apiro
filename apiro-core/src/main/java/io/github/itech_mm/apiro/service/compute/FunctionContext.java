package io.github.itech_mm.apiro.service.compute;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Random;

public record FunctionContext(Clock clock, Random random) {

    public static FunctionContext system() {
        return new FunctionContext(Clock.systemUTC(), new SecureRandom());
    }
}
