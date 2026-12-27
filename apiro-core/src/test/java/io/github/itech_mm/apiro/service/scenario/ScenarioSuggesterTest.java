package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.service.manifest.ManifestImporter;
import io.github.itech_mm.apiro.service.manifest.ManifestReader;
import io.github.itech_mm.apiro.service.scenario.SuggestedScenario.Confidence;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScenarioSuggesterTest {

    @Test
    void detectsAuthFlowAndRpcResourceLifecycleAcrossTokenNormalizedNames() {
        String json = """
                {
                  "manifestVersion": 1,
                  "generator": { "name": "test" },
                  "application": { "name": "LegacyShop" },
                  "schemas": {
                    "LoginResp": {
                      "type": "object",
                      "properties": {
                        "access_token": { "type": "string" }
                      }
                    },
                    "OrderCreated": {
                      "type": "object",
                      "properties": {
                        "order_no": { "type": "string" }
                      }
                    },
                    "FetchOrderReq": {
                      "type": "object",
                      "properties": {
                        "orderNo": { "type": "string" }
                      }
                    }
                  },
                  "endpoints": [
                    {
                      "id": "auth-login",
                      "name": "Login",
                      "group": "Auth",
                      "method": "POST",
                      "path": "/api/auth/login",
                      "security": { "authorization": { "status": "declared", "access": "open" } },
                      "responses": [ { "status": 200, "schema": { "ref": "LoginResp" } } ]
                    },
                    {
                      "id": "order-create",
                      "name": "Create Order",
                      "group": "Orders",
                      "method": "POST",
                      "path": "/api/doOrder",
                      "security": {
                        "authentication": { "status": "declared", "schemes": ["bearer"] },
                        "authorization": { "status": "declared", "access": "restricted" }
                      },
                      "responses": [ { "status": 201, "schema": { "ref": "OrderCreated" } } ]
                    },
                    {
                      "id": "order-fetch",
                      "name": "Fetch Order Details",
                      "group": "Orders",
                      "method": "POST",
                      "path": "/api/fetchOrderDetails",
                      "security": {
                        "authentication": { "status": "declared", "schemes": ["bearer"] },
                        "authorization": { "status": "declared", "access": "restricted" }
                      },
                      "body": { "contentType": "application/json", "schema": { "ref": "FetchOrderReq" } },
                      "responses": [ { "status": 200 } ]
                    }
                  ]
                }
                """;

        ManifestDocument doc = ManifestReader.readDocument(json);
        Project project = ManifestImporter.addTo(Project.create("Shop"), ManifestImporter.importManifest(doc));

        List<SuggestedScenario> all = ScenarioSuggester.suggest(project, doc, SuggestionScope.all());
        assertEquals(2, all.size());

        SuggestedScenario authFlow = all.stream()
                .filter(s -> s.id().startsWith("auth-"))
                .findFirst().orElseThrow();
        assertEquals(Confidence.HIGH, authFlow.confidence());
        assertEquals(2, authFlow.scenario().steps().size());
        assertEquals("$.access_token", authFlow.scenario().steps().get(0).extractors().get(0).expression());
        assertFalse(authFlow.scenario().steps().get(0).urlOverride().isBlank());
        assertFalse(authFlow.scenario().steps().get(1).urlOverride().isBlank());

        SuggestedScenario lifecycle = all.stream()
                .filter(s -> s.id().startsWith("lifecycle-"))
                .findFirst().orElseThrow();
        assertEquals(Confidence.HIGH, lifecycle.confidence());
        assertEquals(2, lifecycle.scenario().steps().size());
        assertEquals(Extractor.Source.JSON_PATH, lifecycle.scenario().steps().get(0).extractors().get(0).source());
        assertEquals("$.order_no", lifecycle.scenario().steps().get(0).extractors().get(0).expression());
        BodyOverride consumerPatch = lifecycle.scenario().steps().get(1).bodyOverride();
        assertEquals(BodyOverride.Mode.PATCH, consumerPatch.mode());
        assertEquals("$.orderNo", consumerPatch.fields().get(0).path());
        assertTrue(consumerPatch.fields().get(0).value().startsWith("${"));

        List<SuggestedScenario> ordersOnly = ScenarioSuggester.suggest(project, doc,
                SuggestionScope.ofFolders(Set.of("Orders")));
        assertEquals(1, ordersOnly.size());
        assertEquals(lifecycle.id(), ordersOnly.get(0).id());
        assertFalse(ScenarioSuggester.availableFolders(doc).isEmpty());
    }

    @Test
    void suggestsMediumConfidenceWhenCrudEndpointsLackDeclaredResponseSchema() {
        String json = """
                {
                  "manifestVersion": 1,
                  "generator": { "name": "test" },
                  "application": { "name": "Pets" },
                  "endpoints": [
                    {
                      "id": "pet-create",
                      "name": "Create Pet",
                      "group": "Pets",
                      "method": "POST",
                      "path": "/api/pets",
                      "responses": [ { "status": 201 } ]
                    },
                    {
                      "id": "pet-delete",
                      "name": "Delete Pet",
                      "group": "Pets",
                      "method": "DELETE",
                      "path": "/api/pets/{id}",
                      "parameters": [ { "name": "id", "in": "path", "required": true, "schema": { "type": "string" } } ],
                      "responses": [ { "status": 204 } ]
                    }
                  ]
                }
                """;

        ManifestDocument doc = ManifestReader.readDocument(json);
        Project project = ManifestImporter.addTo(Project.create("Pets"), ManifestImporter.importManifest(doc));

        List<SuggestedScenario> suggested = ScenarioSuggester.suggest(project, doc, SuggestionScope.all());
        assertEquals(1, suggested.size());
        assertEquals(Confidence.MEDIUM, suggested.get(0).confidence());
        assertEquals(2, suggested.get(0).scenario().steps().size());
    }
}
