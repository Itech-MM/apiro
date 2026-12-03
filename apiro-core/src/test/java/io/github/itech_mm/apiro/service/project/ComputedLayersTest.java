package io.github.itech_mm.apiro.service.project;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.project.Inheritance.ComputedLayer;
import io.github.itech_mm.apiro.service.project.Inheritance.Scope;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ComputedLayersTest {

    private static ComputedVariable row(String name) {
        return ComputedVariable.of(name, "uuid", Map.of());
    }

    private static Project project() {
        RequestItem request = new RequestItem("r", "Pay", HttpMethod.GET, "http://api.test", null, null, null, null,
                null, null, null, List.of(row("own")));
        Folder inner = new Folder("inner", "Inner", null, null, null, null, List.of(request), List.of(row("deep")));
        Folder outer = new Folder("outer", "Outer", null, null, null, null, List.of(inner), List.of(row("mid")));
        Folder other = new Folder("other", "Other", null, null, null, null, List.of(), List.of(row("unrelated")));
        return new Project(null, 0, null, "Proj", null, null, null, null, null, null, List.of(outer, other),
                List.of(row("top")));
    }

    @Test
    void listsLayersFromTheProjectDownToTheRequest() {
        List<ComputedLayer> layers = Inheritance.computedLayers(project(), "r");
        assertEquals(List.of(Scope.PROJECT, Scope.FOLDER, Scope.FOLDER, Scope.REQUEST),
                layers.stream().map(ComputedLayer::scope).toList());
        assertEquals(List.of("Proj", "Outer", "Inner", "Pay"), layers.stream().map(ComputedLayer::ownerName).toList());
        assertEquals(List.of(List.of(row("top")), List.of(row("mid")), List.of(row("deep")), List.of(row("own"))),
                layers.stream().map(ComputedLayer::rows).toList());
    }

    @Test
    void leavesOutLayersWithoutRows() {
        Project bare = new Project(null, 0, null, "Proj", null, null, null, null, null, null,
                List.of(new Folder("f", "F", null, null, null, null, List.of(), null)), null);
        assertEquals(List.of(), Inheritance.computedLayers(bare, "f"));
    }

    @Test
    void fallsBackToTheProjectLayerForUnknownOrMissingItems() {
        assertEquals(List.of(Scope.PROJECT),
                Inheritance.computedLayers(project(), "missing").stream().map(ComputedLayer::scope).toList());
        assertEquals(List.of(Scope.PROJECT),
                Inheritance.computedLayers(project(), null).stream().map(ComputedLayer::scope).toList());
    }
}
