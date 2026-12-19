package io.github.itech_mm.apiro.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.repository.ProjectJson;
import java.util.List;
import org.junit.jupiter.api.Test;

class EnvironmentAccessTest {

    @Test
    void stampsVersion14OnlyWhenAccessIsExplicitlySet() {
        Environment plainDev = Environment.of("dev", List.of());
        Project plain = Project.create("shop").withEnvironments(List.of(plainDev));
        Project plainLoaded = ProjectJson.fromJson(ProjectJson.toJson(plain));
        assertTrue(plainLoaded.version() < Project.ENVIRONMENT_ACCESS_VERSION);
        assertNull(plainLoaded.environments().get(0).access());
        assertEquals(EnvironmentAccess.EXECUTE, plainLoaded.environments().get(0).effectiveAccess());

        Environment readOnlyProd = Environment.of("custom-live", List.of()).withAccess(EnvironmentAccess.READ);
        Project tagged = Project.create("shop").withEnvironments(List.of(readOnlyProd));
        Project taggedLoaded = ProjectJson.fromJson(ProjectJson.toJson(tagged));
        assertEquals(Project.ENVIRONMENT_ACCESS_VERSION, taggedLoaded.version());
        assertEquals(EnvironmentAccess.READ, taggedLoaded.environments().get(0).access());
        assertEquals(EnvironmentAccess.READ, taggedLoaded.environments().get(0).effectiveAccess());

        assertEquals(EnvironmentAccess.NONE, EnvironmentAccess.strictest(EnvironmentAccess.READ, EnvironmentAccess.NONE));
        assertEquals(EnvironmentAccess.READ, EnvironmentAccess.strictest(EnvironmentAccess.EXECUTE, EnvironmentAccess.READ));
        assertEquals(EnvironmentAccess.EXECUTE, Environment.mock("mock", List.of())
                .withAccess(EnvironmentAccess.NONE).effectiveAccess());
    }
}
