package io.github.itech_mm.apiro.service.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.AuthType;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.spec.SchemaType;
import org.junit.jupiter.api.Test;

class OpenApiAndPostmanConverterTest {

    private static final String OPENAPI_3 = """
            {
              "openapi": "3.0.3",
              "info": { "title": "Orders API", "version": "1.0.0" },
              "servers": [ { "url": "https://api.orders.test/v1" } ],
              "components": {
                "securitySchemes": {
                  "bearerAuth": { "type": "http", "scheme": "bearer" }
                },
                "schemas": {
                  "Order": {
                    "type": "object",
                    "required": ["id", "total"],
                    "properties": {
                      "id": { "type": "integer", "example": 42 },
                      "total": { "type": "number" }
                    }
                  }
                }
              },
              "security": [ { "bearerAuth": [] } ],
              "paths": {
                "/orders/{id}": {
                  "get": {
                    "operationId": "getOrder",
                    "tags": ["Orders"],
                    "summary": "Get order",
                    "responses": {
                      "200": {
                        "description": "OK",
                        "content": {
                          "application/json": {
                            "schema": { "$ref": "#/components/schemas/Order" }
                          }
                        }
                      },
                      "404": { "description": "Missing" }
                    }
                  }
                }
              }
            }
            """;

    private static final String SWAGGER_2 = """
            {
              "swagger": "2.0",
              "info": { "title": "Legacy Users", "version": "2.0" },
              "basePath": "/v2",
              "consumes": ["application/json"],
              "produces": ["application/json"],
              "paths": {
                "/users": {
                  "post": {
                    "operationId": "createUser",
                    "tags": ["Users"],
                    "parameters": [
                      {
                        "name": "body",
                        "in": "body",
                        "required": true,
                        "schema": { "$ref": "#/definitions/NewUser" }
                      }
                    ],
                    "responses": {
                      "201": {
                        "description": "Created",
                        "schema": { "$ref": "#/definitions/NewUser" }
                      }
                    }
                  }
                }
              },
              "definitions": {
                "NewUser": {
                  "type": "object",
                  "required": ["email"],
                  "properties": {
                    "email": { "type": "string", "example": "ada@example.test" }
                  }
                }
              }
            }
            """;

    private static final String POSTMAN_V21 = """
            {
              "info": {
                "_postman_id": "pm-1",
                "name": "Demo Workspace",
                "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"
              },
              "item": [
                {
                  "name": "Admin",
                  "item": [
                    {
                      "name": "Get User",
                      "request": {
                        "method": "GET",
                        "auth": { "type": "bearer" },
                        "header": [
                          { "key": "X-Tenant", "value": "{{tenantId}}" }
                        ],
                        "url": {
                          "raw": "{{baseUrl}}/users/:userId?include={{fields}}",
                          "path": ["users", ":userId"],
                          "query": [
                            { "key": "include", "value": "{{fields}}" }
                          ]
                        }
                      },
                      "response": [
                        {
                          "code": 200,
                          "header": [
                            { "key": "Content-Type", "value": "application/json" }
                          ],
                          "body": "{\\"id\\": 7, \\"name\\": \\"Ada\\"}"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
            """;

    @Test
    void autoDetectsAndImportsOpenApi3WithResponseContractsAndMocks() {
        ManifestDocument doc = ManifestReader.readDocument(OPENAPI_3);
        ManifestImporter.Result result = ManifestImporter.importManifest(doc);

        assertEquals(1, result.folders().size());
        Folder folder = result.folders().get(0);
        assertEquals("Orders", folder.name());
        assertEquals(AuthType.BEARER, folder.auth().type());

        RequestItem req = (RequestItem) folder.items().get(0);
        assertEquals("${baseUrl}/v1/orders/${id}", req.url());
        assertNotNull(req.imported());
        ImportedSnapshot.ResponseSchema okSchema = req.imported().responseSchemas().get("200");
        assertNotNull(okSchema);
        assertEquals(SchemaType.OBJECT, okSchema.type());
        assertTrue(okSchema.required().contains("id"));
        assertEquals(SchemaType.INTEGER, okSchema.properties().get("id").type());
        assertTrue(req.imported().responseSchemas().containsKey("404"));
        assertFalse(result.mocks().isEmpty());
    }

    @Test
    void autoDetectsAndImportsSwagger2Json() {
        ManifestDocument doc = ManifestReader.readDocument(SWAGGER_2);
        ManifestImporter.Result result = ManifestImporter.importManifest(doc);

        Folder folder = result.folders().get(0);
        RequestItem req = (RequestItem) folder.items().get(0);
        assertEquals(HttpMethod.POST, req.method());
        assertEquals("${baseUrl}/v2/users", req.url());
        assertEquals(BodyType.JSON, req.body().type());
        assertTrue(req.body().text().contains("ada@example.test"));
        assertTrue(req.imported().responseSchemas().containsKey("201"));
    }

    @Test
    void autoDetectsAndImportsPostmanV21WithFolderPathParamsAndSavedResponseSchema() {
        ManifestDocument doc = ManifestReader.readDocument(POSTMAN_V21);
        ManifestImporter.Result result = ManifestImporter.importManifest(doc);

        Folder folder = result.folders().get(0);
        assertEquals("Admin", folder.name());
        RequestItem req = (RequestItem) folder.items().get(0);
        assertEquals("${baseUrl}/users/${userId}", req.url());
        assertEquals(AuthType.BEARER, folder.auth().type());
        assertNull(req.auth());
        assertEquals("${fields}", req.query().get(0).value());
        assertEquals("${tenantId}", req.headers().get(0).value());

        ImportedSnapshot.ResponseSchema okSchema = req.imported().responseSchemas().get("200");
        assertNotNull(okSchema);
        assertEquals(SchemaType.OBJECT, okSchema.type());
        assertEquals(SchemaType.INTEGER, okSchema.properties().get("id").type());
        assertEquals(SchemaType.STRING, okSchema.properties().get("name").type());
    }

    @Test
    void rejectsYamlOpenApiWithHelpfulMessage() {
        ManifestException ex = assertThrows(ManifestException.class,
                () -> ManifestReader.readDocument("openapi: 3.0.3\ninfo:\n  title: Demo\n"));
        assertTrue(ex.getMessage().contains("YAML"));
    }
}
