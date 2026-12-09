package io.github.itech_mm.apiro.service.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.ImportedSnapshot;
import io.github.itech_mm.apiro.model.ImportedSnapshot.ResponseSchema;
import io.github.itech_mm.apiro.service.manifest.ContractChecker.Result;
import io.github.itech_mm.apiro.service.manifest.ContractChecker.Status;
import io.github.itech_mm.apiro.spec.SchemaType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContractCheckerTest {

    private static ImportedSnapshot sampleSnapshot() {
        ResponseSchema itemSchema = new ResponseSchema(
                SchemaType.OBJECT, false, List.of("id", "active"),
                Map.of(
                        "id", new ResponseSchema(SchemaType.INTEGER, false, List.of(), Map.of(), null),
                        "active", new ResponseSchema(SchemaType.BOOLEAN, false, List.of(), Map.of(), null),
                        "note", new ResponseSchema(SchemaType.STRING, true, List.of(), Map.of(), null)),
                null);
        ResponseSchema okSchema = new ResponseSchema(
                SchemaType.OBJECT, false, List.of("items"),
                Map.of("items", new ResponseSchema(SchemaType.ARRAY, false, List.of(), Map.of(), itemSchema)),
                null);
        return new ImportedSnapshot("GET", "/items", "/items", null, List.of(), null, null, null,
                Map.of("200", okSchema));
    }

    @Test
    void returnsUncheckedWhenSnapshotHasNoContracts() {
        assertEquals(Status.UNCHECKED, ContractChecker.verify(200, "{}", null).status());
        ImportedSnapshot empty = new ImportedSnapshot("GET", "/x", "/x", null, List.of(), null, null, null, Map.of());
        assertEquals(Status.UNCHECKED, ContractChecker.verify(200, "{}", empty).status());
    }

    @Test
    void returnsOkWhenStatusAndSchemaMatch() {
        String body = "{\"items\":[{\"id\":1,\"active\":true,\"note\":null}]}";
        Result result = ContractChecker.verify(200, body, sampleSnapshot());
        assertEquals(Status.OK, result.status());
        assertTrue(result.mismatches().isEmpty());
    }

    @Test
    void reportsDriftForUndeclaredStatusMissingRequiredAndWrongTypes() {
        Result wrongStatus = ContractChecker.verify(500, "{\"error\":\"boom\"}", sampleSnapshot());
        assertEquals(Status.DRIFT, wrongStatus.status());
        assertTrue(wrongStatus.mismatches().get(0).contains("500"));

        String badBody = "{\"items\":[{\"id\":\"not-int\"}]}";
        Result drift = ContractChecker.verify(200, badBody, sampleSnapshot());
        assertEquals(Status.DRIFT, drift.status());
        assertTrue(drift.mismatches().stream().anyMatch(m -> m.contains("$.items[0].active")));
        assertTrue(drift.mismatches().stream().anyMatch(m -> m.contains("$.items[0].id")));
    }
}
