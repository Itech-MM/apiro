package io.github.itech_mm.apiro.service.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CapturedLayerTest {

    private static final List<Variable> CAPTURED = List.of(Variable.of("token", "captured"));

    private static Project project(List<Variable> projectVars, List<Variable> envVars, List<Variable> folderVars,
                                   ComputedVariable... rows) {
        RequestItem request = new RequestItem("r", "r", HttpMethod.POST, "http://api.test/x", null,
                List.of(KeyValue.of("X-Token", "${token}")), null, RequestBody.of(BodyType.JSON, "{}"), null, null,
                null, List.of(rows));
        ProjectItem folder = new Folder("f", "f", null, null, folderVars, null, List.of(request), null);
        Environment env = new Environment("e1", "Dev", envVars);
        return new Project(null, 0, "p", "p", null, null, null, null, projectVars, List.of(env), List.of(folder), null);
    }

    private static String token(Project project, List<Variable> runtime, List<Variable> literal) {
        return RequestPreparer.prepareWithCaptured(project, "e1", "r", runtime, literal, CAPTURED, List.of(), null,
                List.of(), "", null).headers().stream().filter(h -> h.key().equals("X-Token")).findFirst()
                .orElseThrow().value();
    }

    @Test
    void capturedBeatsEnvironmentAndProjectVariables() {
        Project project = project(List.of(Variable.of("token", "project")), List.of(Variable.of("token", "env")),
                List.of());
        assertEquals("captured", token(project, List.of(), List.of()));
    }

    @Test
    void capturedIsUsedWhenNothingElseDefinesTheName() {
        assertEquals("captured", token(project(List.of(), List.of(), List.of()), List.of(), List.of()));
    }

    @Test
    void aFolderVariableBeatsCaptured() {
        Project project = project(List.of(), List.of(), List.of(Variable.of("token", "folder")));
        assertEquals("folder", token(project, List.of(), List.of()));
    }

    @Test
    void runtimeAndLiteralValuesBeatCaptured() {
        Project project = project(List.of(), List.of(), List.of());
        assertEquals("runtime", token(project, List.of(Variable.of("token", "runtime")), List.of()));
        assertEquals("literal", token(project, List.of(Variable.of("token", "runtime")),
                List.of(Variable.of("token", "literal"))));
    }

    @Test
    void withoutACapturedValueTheEnvironmentValueApplies() {
        Project project = project(List.of(), List.of(Variable.of("token", "env")), List.of());
        String value = RequestPreparer.prepare(project, "e1", "r").headers().stream()
                .filter(h -> h.key().equals("X-Token")).findFirst().orElseThrow().value();
        assertEquals("env", value);
    }

    @Test
    void theOlderResolverOverloadsIgnoreCaptured() {
        Project project = project(List.of(Variable.of("token", "project")), List.of(), List.of());
        assertEquals("project", VariableResolver.forItem(project, "e1", "r").value("token").orElseThrow());
        assertEquals("captured", VariableResolver.forItem(project, "e1", "r", List.of(), List.of(), CAPTURED)
                .value("token").orElseThrow());
    }

    @Test
    void rowsCanReadCapturedValues() {
        ComputedVariable row = ComputedVariable.of("signed", "template", Map.of("value", "${token}-signed"));
        Project project = project(List.of(), List.of(), List.of(), row);
        assertEquals("captured-signed", RequestPreparer.computedValues(project, "e1", "r", CAPTURED).get("signed"));
    }

    @Test
    void aRowReadingItsOwnNameFallsBackToTheCapturedValue() {
        ComputedVariable row = ComputedVariable.of("token", "template", Map.of("value", "${token}+x"));
        Project project = project(List.of(), List.of(), List.of(), row);
        assertEquals("captured+x", RequestPreparer.computedValues(project, "e1", "r", CAPTURED).get("token"));
    }

    @Test
    void capturedNamesAreDefinedSoTheyAreNotReportedAsMissing() {
        Project project = project(List.of(), List.of(), List.of());
        assertTrue(RequestPreparer.prepareWithCaptured(project, "e1", "r", List.of(), List.of(), CAPTURED, List.of(),
                null, List.of(), "", null).unresolved().isEmpty());
        assertTrue(!RequestPreparer.prepare(project, "e1", "r").unresolved().isEmpty());
    }
}
