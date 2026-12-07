package io.github.itech_mm.apiro.service.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockProfile;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.mock.MockEngine;
import io.github.itech_mm.apiro.service.mock.MockRules;
import io.github.itech_mm.apiro.spec.Schema;
import io.github.itech_mm.apiro.spec.SchemaType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ManifestMockGeneratorTest {

    @Test
    void generatesMainExtraAndAuthCasesAndRunsThroughMockEngine() {
        String json = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "application": {"name": "Pets", "servletPath": "/api"},
                  "schemas": {
                    "Pet": {
                      "type": "object",
                      "properties": {
                        "id": {"type": "integer", "minimum": 1},
                        "name": {"type": "string", "example": "Rex"},
                        "meta": {"type": "any"}
                      }
                    },
                    "ErrorBody": {
                      "type": "object",
                      "properties": {
                        "code": {"type": "string", "example": "ERR"}
                      }
                    }
                  },
                  "errors": [
                    {
                      "status": 401,
                      "contentType": "application/json",
                      "exception": "com.example.AuthException",
                      "schema": {"$ref": "ErrorBody"}
                    },
                    {
                      "status": 403,
                      "contentType": "application/json",
                      "exception": "org.springframework.security.AccessDeniedException",
                      "schema": {"$ref": "ErrorBody"}
                    },
                    {
                      "contentType": "application/json",
                      "exception": "com.example.UnknownException",
                      "handler": "Advice.handle",
                      "schema": {"type": "any"}
                    }
                  ],
                  "endpoints": [
                    {
                      "id": "get-pet",
                      "name": "Get Pet",
                      "method": "GET",
                      "path": "/pets/{id}",
                      "security": {
                        "authentication": {"status": "declared", "schemes": ["bearer"]},
                        "authorization": {"status": "declared", "access": "restricted"}
                      },
                      "responses": [
                        {"status": 404, "contentType": "application/json", "schema": {"$ref": "ErrorBody"}},
                        {"status": 200, "contentType": "application/json", "schema": {"$ref": "Pet"}}
                      ]
                    },
                    {
                      "id": "health",
                      "name": "Health",
                      "method": "GET",
                      "path": "/health",
                      "security": {
                        "authorization": {"status": "declared", "access": "open"}
                      },
                      "responses": [
                        {"status": 204}
                      ]
                    }
                  ]
                }
                """;

        ManifestDocument doc = ManifestReader.readDocument(json);
        ManifestImporter.Result result = ManifestImporter.importManifest(doc);
        Project project = ManifestImporter.addTo(Project.create("Pets"), result);

        assertEquals(6, project.mocks().size());
        assertEquals(Project.MOCKS_VERSION, ProjectJson.fromJson(ProjectJson.toJson(project)).version());

        List<MockRule> petRules = project.mocks().stream()
                .filter(rule -> "get-pet".equals(rule.endpointId()))
                .toList();
        assertEquals(5, petRules.size());

        MockRule mainRule = petRules.get(0);
        assertTrue(mainRule.enabled());
        assertEquals(MockRule.Source.MANIFEST, mainRule.source());
        assertEquals("/api/pets/{id}", mainRule.match().path());
        assertEquals(List.of(KeyValue.of("Authorization", "")), mainRule.match().headers());
        assertEquals(200, mainRule.responses().get(0).status());
        assertTrue(mainRule.responses().get(0).body().contains("\"meta\": {}"));
        assertFalse(mainRule.generatedHash().isEmpty());
        assertFalse(mainRule.edited());

        MockRule unauthRule = petRules.get(1);
        assertTrue(unauthRule.enabled());
        assertEquals(List.of("Authorization"), unauthRule.match().absentHeaders());
        assertEquals(401, unauthRule.responses().get(0).status());
        assertTrue(unauthRule.responses().get(0).body().contains("\"code\": \"ERR\""));

        MockRule notFoundRule = petRules.get(2);
        assertFalse(notFoundRule.enabled());
        assertEquals(List.of(KeyValue.of("Authorization", ""), KeyValue.of("X-Mock-Case", "404")),
                notFoundRule.match().headers());

        MockRule forbiddenRule = petRules.get(3);
        assertFalse(forbiddenRule.enabled());
        assertEquals(List.of(KeyValue.of("Authorization", ""), KeyValue.of("X-Mock-Case", "AccessDeniedException")),
                forbiddenRule.match().headers());
        assertEquals(403, forbiddenRule.responses().get(0).status());

        MockRule unknownErrorRule = petRules.get(4);
        assertFalse(unknownErrorRule.enabled());
        assertTrue(unknownErrorRule.name().contains("status unknown, set it"));
        assertEquals(500, unknownErrorRule.responses().get(0).status());
        assertEquals("{}", unknownErrorRule.responses().get(0).body().trim());

        MockRule healthRule = project.mocks().stream()
                .filter(rule -> "health".equals(rule.endpointId()))
                .findFirst().orElseThrow();
        assertTrue(healthRule.enabled());
        assertEquals(204, healthRule.responses().get(0).status());
        assertEquals("", healthRule.responses().get(0).body());

        MockEngine engine = new MockEngine(project.mocks(), "", null, null);
        PreparedRequest authed = new PreparedRequest(HttpMethod.GET, "http://localhost:8080/api/pets/7",
                List.of(KeyValue.of("Authorization", "Bearer abc")), RequestBody.none(), null, List.of());
        PreparedRequest noAuth = new PreparedRequest(HttpMethod.GET, "http://localhost:8080/api/pets/7",
                List.of(), RequestBody.none(), null, List.of());
        assertEquals(200, ((SendOutcome.Done) engine.respond(authed, new CancelToken())).result().response().status());
        assertEquals(401, ((SendOutcome.Done) engine.respond(noAuth, new CancelToken())).result().response().status());

        List<MockRule> withForbiddenEnabled = MockRules.replaceRule(project.mocks(), forbiddenRule.withEnabled(true));
        MockEngine forcedEngine = new MockEngine(withForbiddenEnabled, "", null, null);
        PreparedRequest forced = new PreparedRequest(HttpMethod.GET, "http://localhost:8080/api/pets/7",
                List.of(KeyValue.of("Authorization", "Bearer abc"),
                        KeyValue.of("X-Mock-Case", "AccessDeniedException")),
                RequestBody.none(), null, List.of());
        assertEquals(403,
                ((SendOutcome.Done) forcedEngine.respond(forced, new CancelToken())).result().response().status());
    }

    @Test
    void sanitizesSecretLikeGeneratedBodiesAndGeneratesEmptyObjectForAny() {
        Schema any = new Schema().setType(SchemaType.ANY);
        assertEquals("{}", SchemaSample.json(any, Map.of()).trim());

        String json = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "endpoints": [
                    {
                      "id": "login",
                      "method": "POST",
                      "path": "/login",
                      "responses": [
                        {
                          "status": 200,
                          "contentType": "application/json",
                          "schema": {
                            "type": "object",
                            "properties": {
                              "accessToken": {"type": "string", "minLength": 24},
                              "jwtExample": {"type": "string", "example": "eyJhbGciOiJIUzI1NiJ9.abcdefghijkl.mnopqrst"}
                            }
                          }
                        }
                      ]
                    }
                  ]
                }
                """;
        ManifestDocument doc = ManifestReader.readDocument(json);
        ManifestImporter.Result result = ManifestImporter.importManifest(doc);
        assertEquals(1, result.mocks().size());
        String body = result.mocks().get(0).responses().get(0).body();
        assertTrue(MockRules.looksLikeSecret(body).isEmpty());
        assertFalse(result.warnings().isEmpty());
    }

    @Test
    void validatesResponseAndErrorStatusesAndSchemaRefs() {
        String badStatus = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "endpoints": [
                    {
                      "id": "e1",
                      "method": "GET",
                      "path": "/x",
                      "responses": [{"status": 700}]
                    }
                  ]
                }
                """;
        ManifestException statusErr = assertThrows(ManifestException.class,
                () -> ManifestReader.readDocument(badStatus));
        assertTrue(statusErr.getMessage().contains("between 100 and 599"));

        String badRef = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "errors": [
                    {
                      "status": 500,
                      "schema": {"$ref": "MissingSchema"}
                    }
                  ],
                  "endpoints": []
                }
                """;
        ManifestException refErr = assertThrows(ManifestException.class,
                () -> ManifestReader.readDocument(badRef));
        assertTrue(refErr.getMessage().contains("MissingSchema"));
    }

    @Test
    void appliesMockProfileJsonPathPatches() {
        MockProfile.Template template = new MockProfile.Template(401, "{\"error\":\"Unauthorized\"}",
                Map.of("$.code", "UNAUTHORIZED", "$.success", "false", "$.meta.retry", "0"));
        String rendered = template.renderedBody();
        assertTrue(rendered.contains("\"code\": \"UNAUTHORIZED\""));
        assertTrue(rendered.contains("\"success\": false"));
        assertTrue(rendered.contains("\"retry\": 0"));
    }

    @Test
    void appliesGeneratedMocksThroughManifestReimport() {
        String json = """
                {
                  "manifestVersion": 1,
                  "generator": {"name": "test"},
                  "endpoints": [
                    {
                      "id": "list-items",
                      "method": "GET",
                      "path": "/items",
                      "security": {
                        "authentication": {"status": "declared", "schemes": ["apiKey"]}
                      },
                      "responses": [
                        {"status": 200, "contentType": "application/json", "schema": {"type": "array", "items": {"type": "string"}}}
                      ]
                    }
                  ]
                }
                """;
        ManifestDocument doc = ManifestReader.readDocument(json);
        Project empty = Project.create("Shop");
        ManifestDiff diff = ManifestReimport.diff(empty, doc);
        Project applied = ManifestReimport.applyAll(empty, diff);
        assertEquals(2, applied.mocks().size());
        assertEquals(List.of(KeyValue.of("X-Api-Key", "")), applied.mocks().get(0).match().headers());
        assertEquals(List.of("X-Api-Key"), applied.mocks().get(1).match().absentHeaders());
    }
}
