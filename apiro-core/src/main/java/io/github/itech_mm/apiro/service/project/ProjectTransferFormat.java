package io.github.itech_mm.apiro.service.project;

/**
 * Supported export formats for an Apiro project.
 */
public enum ProjectTransferFormat {
    APIRO_JSON(
            "Apiro Project (.apiro.json)",
            ".apiro.json",
            "Native lossless format preserving folders, requests, scenarios, environments, prerequisites, computed variables, and mocks."),
    POSTMAN_V21(
            "Postman Collection v2.1 (.postman_collection.json)",
            ".postman_collection.json",
            "Shareable Postman Collection v2.1 JSON with folders, requests, query parameters, headers, auth, and bodies."),
    OPENAPI_30(
            "OpenAPI 3.0 (.openapi.json)",
            ".openapi.json",
            "OpenAPI 3.0.3 JSON specification generated from your project requests and base URL.");

    private final String displayName;
    private final String extension;
    private final String description;

    ProjectTransferFormat(String displayName, String extension, String description) {
        this.displayName = displayName;
        this.extension = extension;
        this.description = description;
    }

    public String displayName() {
        return displayName;
    }

    public String extension() {
        return extension;
    }

    public String description() {
        return description;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
