package io.github.itech_mm.apiro.service.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.project.Inheritance.InheritedRow;
import io.github.itech_mm.apiro.service.project.Inheritance.Origin;
import io.github.itech_mm.apiro.service.project.Inheritance.Scope;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InheritedRowsTest {

    private static ComputedVariable row(String name) {
        return ComputedVariable.of(name, "uuid", Map.of());
    }

    private static ComputedVariable off(String name) {
        return new ComputedVariable(name, "uuid", Map.of(), false);
    }

    private static Project project(List<ComputedVariable> top, List<ComputedVariable> outer,
                                   List<ComputedVariable> inner, List<ComputedVariable> own) {
        RequestItem request = new RequestItem("r", "Pay", HttpMethod.GET, "http://api.test", null, null, null, null,
                null, null, null, own);
        Folder innerFolder = new Folder("inner", "Inner", null, null, null, null, List.of(request), inner);
        Folder outerFolder = new Folder("outer", "Outer", null, null, null, null, List.of(innerFolder), outer);
        Folder other = new Folder("other", "Other", null, null, null, null, List.of(), List.of(row("unrelated")));
        return new Project(null, 0, null, "Proj", null, null, null, null, null, null, List.of(outerFolder, other), top);
    }

    private static List<String> names(List<InheritedRow> rows) {
        return rows.stream().map(found -> found.row().name()).toList();
    }

    @Test
    void listsProjectRowsThenFolderRowsFromOuterToInnerWithoutRequestRows() {
        Project project = project(List.of(row("top")), List.of(row("mid")), List.of(row("deep")), List.of(row("own")));
        List<InheritedRow> rows = Inheritance.inheritedRows(project, "r", List.of(row("own")));
        assertEquals(List.of("top", "mid", "deep"), names(rows));
        assertEquals(List.of(new Origin(Scope.PROJECT, "Proj"), new Origin(Scope.FOLDER, "Outer"),
                new Origin(Scope.FOLDER, "Inner")), rows.stream().map(InheritedRow::origin).toList());
        assertTrue(rows.stream().noneMatch(InheritedRow::overridden));
    }

    @Test
    void ignoresFoldersThatAreNotOnThePathOfTheRequest() {
        Project project = project(List.of(), List.of(), List.of(), List.of());
        assertEquals(List.of(), Inheritance.inheritedRows(project, "r", List.of()));
    }

    @Test
    void marksAProjectRowOverriddenByAFolderRow() {
        Project project = project(List.of(row("token")), List.of(row("token")), List.of(), List.of());
        List<InheritedRow> rows = Inheritance.inheritedRows(project, "r", List.of());
        assertEquals(2, rows.size());
        assertTrue(rows.get(0).overridden());
        assertEquals(new Origin(Scope.FOLDER, "Outer"), rows.get(0).overriddenBy());
        assertFalse(rows.get(1).overridden());
    }

    @Test
    void marksInheritedRowsOverriddenByTheLiveRequestRows() {
        Project project = project(List.of(row("token")), List.of(row("mid")), List.of(), List.of());
        List<InheritedRow> rows = Inheritance.inheritedRows(project, "r", List.of(row("token")));
        assertEquals(new Origin(Scope.REQUEST, "Pay"), rows.get(0).overriddenBy());
        assertNull(rows.get(1).overriddenBy());
    }

    @Test
    void usesTheRequestRowsGivenInsteadOfTheSavedOnes() {
        Project project = project(List.of(row("token")), List.of(), List.of(), List.of(row("token")));
        assertFalse(Inheritance.inheritedRows(project, "r", List.of()).get(0).overridden());
        assertTrue(Inheritance.inheritedRows(project, "r", List.of(row("token"))).get(0).overridden());
        assertFalse(Inheritance.inheritedRows(project, "r", null).get(0).overridden());
    }

    @Test
    void namesTheInnermostRowThatWins() {
        Project project = project(List.of(row("token")), List.of(row("token")), List.of(row("token")), List.of());
        List<InheritedRow> withoutRequest = Inheritance.inheritedRows(project, "r", List.of());
        assertEquals(new Origin(Scope.FOLDER, "Inner"), withoutRequest.get(0).overriddenBy());
        assertEquals(new Origin(Scope.FOLDER, "Inner"), withoutRequest.get(1).overriddenBy());
        assertFalse(withoutRequest.get(2).overridden());
        List<InheritedRow> withRequest = Inheritance.inheritedRows(project, "r", List.of(row("token")));
        assertTrue(withRequest.stream().allMatch(found -> found.overriddenBy().scope() == Scope.REQUEST));
    }

    @Test
    void aDisabledInnerRowDoesNotOverride() {
        Project project = project(List.of(row("token")), List.of(off("token")), List.of(), List.of());
        assertFalse(Inheritance.inheritedRows(project, "r", List.of(off("token"))).get(0).overridden());
    }

    @Test
    void aDisabledInheritedRowIsNeverMarkedOverridden() {
        Project project = project(List.of(off("token")), List.of(row("token")), List.of(), List.of());
        List<InheritedRow> rows = Inheritance.inheritedRows(project, "r", List.of(row("token")));
        assertFalse(rows.get(0).overridden());
        assertTrue(rows.get(1).overridden());
    }

    @Test
    void unnamedRequestRowsOverrideNothing() {
        Project project = project(List.of(row("token")), List.of(), List.of(), List.of());
        assertFalse(Inheritance.inheritedRows(project, "r", List.of(row(""))).get(0).overridden());
    }

    @Test
    void namesAreMatchedExactly() {
        Project project = project(List.of(row("token")), List.of(), List.of(), List.of());
        assertFalse(Inheritance.inheritedRows(project, "r", List.of(row("Token"))).get(0).overridden());
    }

    @Test
    void fallsBackToTheProjectRowsForUnknownOrMissingItems() {
        Project project = project(List.of(row("top")), List.of(row("mid")), List.of(), List.of());
        assertEquals(List.of("top"), names(Inheritance.inheritedRows(project, "missing", List.of())));
        assertEquals(List.of("top"), names(Inheritance.inheritedRows(project, null, List.of())));
        assertEquals(new Origin(Scope.REQUEST, ""), Inheritance.inheritedRows(
                project(List.of(row("a")), List.of(), List.of(), List.of()), null, List.of(row("a")))
                .get(0).overriddenBy());
    }
}
