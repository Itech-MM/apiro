package io.github.itech_mm.apiro.mcp.license;

import java.util.Optional;

public interface LicenseTokenSource {

    Optional<String> read();

    default String sourceName() {
        return "custom";
    }
}
