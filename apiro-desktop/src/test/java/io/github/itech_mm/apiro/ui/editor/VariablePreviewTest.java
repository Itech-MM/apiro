package io.github.itech_mm.apiro.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.service.variables.VariableScope;
import io.github.itech_mm.apiro.ui.editor.VariablePreview.Inspection;
import io.github.itech_mm.apiro.ui.editor.VariablePreview.Status;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VariablePreviewTest {

    @Test
    void resolvesNestedVariablesAndMasksSecrets() {
        Map<String, String> scope = Map.of(
                "host", "https://api.example.com",
                "baseUrl", "${host}/v1",
                "apiKey", "sk-live-secret-999");

        Inspection result = VariablePreview.inspect(
                "${baseUrl}/users?key=${apiKey}",
                scope,
                Set.of("$uuid"),
                Set.of("apiKey"));

        assertTrue(result.hasVariables());
        assertFalse(result.hasMissing());
        assertEquals("https://api.example.com/v1/users?key=••••••", result.resolvedText());
        assertEquals(2, result.references().size());
        assertEquals(Status.RESOLVED, result.references().get(0).status());
        assertTrue(result.references().get(1).secret());
    }

    @Test
    void detectsUndefinedAndDynamicVariablesWithoutCrashingOnCycles() {
        Map<String, String> scope = Map.of(
                "a", "${b}",
                "b", "${a}");

        Inspection result = VariablePreview.inspect(
                "${a}/${missingId}/${$uuid}/${missingId}",
                scope,
                Set.of("$uuid"),
                Set.of());

        assertTrue(result.hasMissing());
        assertEquals(List.of("missingId"), result.missingNames());
        assertEquals(Status.DYNAMIC, result.references().get(2).status());
        assertEquals(Status.MISSING, result.references().get(1).status());
        assertTrue(VariablePreview.formatUrlSummary(result).startsWith("Undefined: missingId"));
    }

    @Test
    void formatsReadableTooltipUsingCurrentScopeAndSecretMask() {
        VariableScope.update(null);
        VariablePreview.setSecretVariables(Set.of());
        String empty = VariablePreview.formatTooltip("https://example.com/plain");
        assertEquals("", empty);

        Inspection dynamicOnly = VariablePreview.inspect(
                "https://example.com/${$uuid}/${missingVar}",
                Map.of(),
                Set.of("$uuid"),
                Set.of());
        assertEquals(2, dynamicOnly.references().size());
        assertEquals(List.of("missingVar"), dynamicOnly.missingNames());
    }
}
