package io.github.itech_mm.apiro.service.manifest;

import java.util.List;

public record ManifestExtras(List<List<DeclaredResponse>> endpointResponses, List<DeclaredError> errors) {

    public static final ManifestExtras EMPTY = new ManifestExtras(List.of(), List.of());

    public ManifestExtras {
        endpointResponses = endpointResponses == null
                ? List.of()
                : endpointResponses.stream().map(list -> list == null ? List.<DeclaredResponse>of() : List.copyOf(list))
                        .toList();
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<DeclaredResponse> responsesAt(int endpointIndex) {
        if (endpointIndex < 0 || endpointIndex >= endpointResponses.size()) {
            return List.of();
        }
        return endpointResponses.get(endpointIndex);
    }
}
