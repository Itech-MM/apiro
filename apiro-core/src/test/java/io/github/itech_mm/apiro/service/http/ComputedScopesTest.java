package io.github.itech_mm.apiro.service.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.compute.ComputationException;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ComputedScopesTest {

    private static ComputedVariable row(String name, String value) {
        return ComputedVariable.of(name, "template", Map.of("value", value));
    }

    private static ComputedVariable disabled(String name, String value) {
        return new ComputedVariable(name, "template", Map.of("value", value), false);
    }

    private static RequestItem request(String id, String body, ComputedVariable... rows) {
        return new RequestItem(id, id, HttpMethod.POST, "http://api.test/${path}", null,
                List.of(KeyValue.of("X-Value", "${value}")), null, RequestBody.of(BodyType.JSON, body), null, null,
                null, List.of(rows));
    }

    private static Folder folder(String id, List<ComputedVariable> rows, ProjectItem... items) {
        return new Folder(id, id, null, null, null, null, List.of(items), rows);
    }

    private static Project project(List<ComputedVariable> rows, List<Variable> variables, ProjectItem... items) {
        return new Project(null, 0, null, "p", null, null, null, null, variables, null, List.of(items), rows);
    }

    private static String header(RequestPreparer.PreparedRequest prepared) {
        return prepared.headers().stream().filter(h -> h.key().equals("X-Value")).findFirst().orElseThrow().value();
    }

    @Test
    void projectRowsApplyToEveryRequest() {
        Project project = project(List.of(row("value", "from-project")), List.of(Variable.of("path", "x")),
                request("a", "{}"), folder("f", List.of(), request("b", "{}")));
        assertEquals("from-project", header(RequestPreparer.prepare(project, "", "a")));
        assertEquals("from-project", header(RequestPreparer.prepare(project, "", "b")));
    }

    @Test
    void folderRowsApplyOnlyInsideTheFolder() {
        Project project = project(List.of(), List.of(Variable.of("path", "x")),
                folder("f", List.of(row("value", "from-folder")), request("in", "{}")),
                folder("g", List.of(), request("out", "{}")));
        assertEquals("from-folder", header(RequestPreparer.prepare(project, "", "in")));
        RequestPreparer.PreparedRequest outside = RequestPreparer.prepare(project, "", "out");
        assertEquals("${value}", header(outside));
        assertTrue(outside.unresolved().contains("value"));
    }

    @Test
    void nestedFoldersApplyOuterBeforeInner() {
        Project project = project(List.of(row("value", "project")), List.of(Variable.of("path", "x")),
                folder("outer", List.of(row("value", "outer")),
                        folder("inner", List.of(row("value", "inner")), request("r", "{}"))));
        assertEquals("inner", header(RequestPreparer.prepare(project, "", "r")));
    }

    @Test
    void innerRowWinsOnTheSameName() {
        Project project = project(List.of(row("value", "project")), List.of(Variable.of("path", "x")),
                folder("f", List.of(row("value", "folder")), request("r", "{}", row("value", "request"))));
        assertEquals("request", header(RequestPreparer.prepare(project, "", "r")));
        assertEquals("request", RequestPreparer.computedValues(project, "", "r").get("value"));
    }

    @Test
    void innerRowReadsTheOuterValueOfTheSameName() {
        Project project = project(List.of(row("value", "project")), List.of(Variable.of("path", "x")),
                folder("f", List.of(row("value", "${value}+folder")),
                        request("r", "{}", row("value", "${value}+request"))));
        assertEquals("project+folder+request", header(RequestPreparer.prepare(project, "", "r")));
    }

    @Test
    void innerRowReadsAnOuterVariableOfTheSameName() {
        Project project = project(List.of(row("value", "${value}-signed")),
                List.of(Variable.of("path", "x"), Variable.of("value", "plain")), request("r", "{}"));
        assertEquals("plain-signed", header(RequestPreparer.prepare(project, "", "r")));
    }

    @Test
    void rowReferencingItselfWithNothingOuterIsCircular() {
        Project project = project(List.of(), List.of(Variable.of("path", "x")),
                request("r", "{}", row("value", "${value}")));
        ComputationException error = assertThrows(ComputationException.class,
                () -> RequestPreparer.prepare(project, "", "r"));
        assertTrue(error.getMessage().contains("circular"));
    }

    @Test
    void referencesAcrossLevelsCanBeCircular() {
        Project project = project(List.of(row("a", "${b}")), List.of(Variable.of("path", "x")),
                request("r", "{}", row("b", "${a}"), row("value", "${a}")));
        ComputationException error = assertThrows(ComputationException.class,
                () -> RequestPreparer.prepare(project, "", "r"));
        assertTrue(error.getMessage().contains("circular"));
    }

    @Test
    void outerRowsCanUseRequestValues() {
        ComputedVariable digest = ComputedVariable.of("value", "hash", Map.of("value", "${request.body}"));
        Project project = project(List.of(digest), List.of(Variable.of("path", "x")),
                request("a", "{\"n\":1}"), request("b", "{\"n\":2}"));
        String first = header(RequestPreparer.prepare(project, "", "a"));
        String second = header(RequestPreparer.prepare(project, "", "b"));
        assertEquals(64, first.length());
        assertFalse(first.equals(second));
    }

    @Test
    void disabledInnerRowKeepsTheOuterRow() {
        Project project = project(List.of(row("value", "project")), List.of(Variable.of("path", "x")),
                request("r", "{}", disabled("value", "request")));
        assertEquals("project", header(RequestPreparer.prepare(project, "", "r")));
    }

    @Test
    void sameNameTwiceInOneLevelIsRejected() {
        Project project = project(List.of(row("value", "one"), row("value", "two")),
                List.of(Variable.of("path", "x")), request("r", "{}"));
        ComputationException error = assertThrows(ComputationException.class,
                () -> RequestPreparer.prepare(project, "", "r"));
        assertTrue(error.getMessage().contains("defined twice"));
    }

    @Test
    void suppliedLiteralValuesWinOverInheritedRows() {
        Project project = project(List.of(row("value", "project")), List.of(Variable.of("path", "x")),
                request("r", "{}"));
        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, "", "r", List.of(),
                List.of(Variable.of("value", "fixed")));
        assertEquals("fixed", header(prepared));
    }

    @Test
    void inheritedRowNamesAreDeclaredForTheRequestsThatSeeThem() {
        Project project = project(List.of(row("fromProject", "1")), List.of(),
                folder("f", List.of(row("fromFolder", "2")), request("in", "{}", row("own", "3"))),
                folder("g", List.of(), request("out", "{}")));
        List<String> inside = VariableResolver.forItem(project, "", "in", List.of(), List.of()).names();
        List<String> outside = VariableResolver.forItem(project, "", "out", List.of(), List.of()).names();
        assertTrue(inside.containsAll(List.of("fromProject", "fromFolder", "own", "request.body")));
        assertTrue(outside.contains("fromProject"));
        assertFalse(outside.contains("fromFolder"));
        assertFalse(outside.contains("own"));
    }
}
