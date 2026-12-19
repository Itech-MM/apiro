package io.github.itech_mm.apiro.mcp.license;

import java.util.List;
import java.util.Optional;

public final class ChainedTokenSource implements LicenseTokenSource {

    public record Found(String token, String sourceName) {
    }

    private final List<LicenseTokenSource> sources;

    public ChainedTokenSource(List<LicenseTokenSource> sources) {
        this.sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public Optional<Found> find() {
        for (LicenseTokenSource source : sources) {
            Optional<String> token = source.read();
            if (token.isPresent()) {
                return Optional.of(new Found(token.get(), source.sourceName()));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> read() {
        return find().map(Found::token);
    }

    @Override
    public String sourceName() {
        return find().map(Found::sourceName).orElse("none");
    }
}
