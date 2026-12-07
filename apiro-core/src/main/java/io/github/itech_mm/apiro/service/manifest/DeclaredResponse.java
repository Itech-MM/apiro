package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.spec.Schema;

public record DeclaredResponse(Integer status, String contentType, Schema schema) {

    public DeclaredResponse {
        contentType = contentType == null ? "" : contentType.trim();
    }
}
