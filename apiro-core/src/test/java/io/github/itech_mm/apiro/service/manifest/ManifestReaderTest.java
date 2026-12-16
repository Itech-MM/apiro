package io.github.itech_mm.apiro.service.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.itech_mm.apiro.spec.Handler;
import org.junit.jupiter.api.Test;

class ManifestReaderTest {

    @Test
    void readsStringAndObjectErrorHandlers() {
        String json = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "errors": [
                    {
                      "status": 400,
                      "contentType": "application/json",
                      "exception": "com.example.BadRequestException",
                      "handler": "Advice.handle",
                      "schema": {"type": "object"}
                    },
                    {
                      "status": 500,
                      "contentType": "application/json",
                      "exception": "com.example.ServerException",
                      "handler": {
                        "className": "com.example.GlobalExceptionHandler",
                        "methodName": "handleServerError",
                        "parameterTypes": ["com.example.ServerException"]
                      },
                      "schema": {"type": "object"}
                    }
                  ],
                  "endpoints": [
                    {
                      "id": "ping",
                      "name": "Ping",
                      "method": "GET",
                      "path": "/ping",
                      "handler": {
                        "className": "com.example.PingController",
                        "methodName": "ping",
                        "parameterTypes": []
                      },
                      "responses": [
                        {"status": 200, "contentType": "application/json", "schema": {"type": "object"}}
                      ]
                    }
                  ]
                }
                """;

        ManifestDocument doc = ManifestReader.readDocument(json);

        assertEquals(2, doc.extras().errors().size());
        assertEquals("Advice.handle", doc.extras().errors().get(0).handler());
        assertEquals("com.example.GlobalExceptionHandler.handleServerError", doc.extras().errors().get(1).handler());

        Handler stringHandler = doc.manifest().getErrors().get(0).getHandler();
        assertNotNull(stringHandler);
        assertEquals("Advice", stringHandler.getClassName());
        assertEquals("handle", stringHandler.getMethodName());

        Handler objectHandler = doc.manifest().getErrors().get(1).getHandler();
        assertNotNull(objectHandler);
        assertEquals("com.example.GlobalExceptionHandler", objectHandler.getClassName());
        assertEquals("handleServerError", objectHandler.getMethodName());
        assertEquals("com.example.PingController", doc.manifest().getEndpoints().get(0).getHandler().getClassName());
    }
}
