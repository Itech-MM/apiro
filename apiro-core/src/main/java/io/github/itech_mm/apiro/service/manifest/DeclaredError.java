package io.github.itech_mm.apiro.service.manifest;

import io.github.itech_mm.apiro.spec.Schema;

public record DeclaredError(Integer status, String contentType, Schema schema, String exception, String handler) {

    public DeclaredError {
        contentType = contentType == null ? "" : contentType.trim();
        exception = exception == null ? "" : exception.trim();
        handler = handler == null ? "" : handler.trim();
    }
}
