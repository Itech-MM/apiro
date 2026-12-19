package io.github.itech_mm.apiro.mcp.license;

import java.util.Optional;
import java.util.function.Function;

public final class EnvTokenSource implements LicenseTokenSource {

    public static final String ENV_VAR = "APIRO_LICENSE_TOKEN";

    private final String variableName;
    private final Function<String, String> reader;

    public EnvTokenSource() {
        this(ENV_VAR, System::getenv);
    }

    public EnvTokenSource(String variableName, Function<String, String> reader) {
        this.variableName = variableName == null || variableName.isBlank() ? ENV_VAR : variableName;
        this.reader = reader;
    }

    @Override
    public Optional<String> read() {
        String value = reader.apply(variableName);
        if (value == null) {
            return Optional.empty();
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    @Override
    public String sourceName() {
        return "env";
    }
}
