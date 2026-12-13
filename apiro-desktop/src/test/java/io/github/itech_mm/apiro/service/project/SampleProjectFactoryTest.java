package io.github.itech_mm.apiro.service.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Project;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SampleProjectFactoryTest {

    @Test
    void buildsValidSampleProjectWithFreshIds() {
        Project p1 = SampleProjectFactory.createSampleProject();
        Project p2 = SampleProjectFactory.createSampleProject();
        assertEquals(SampleProjectFactory.SAMPLE_NAME, p1.name());
        assertNotEquals(p1.id(), p2.id());
        assertFalse(p1.items().isEmpty());
        assertEquals(2, p1.environments().size());
        assertFalse(p1.mocks().isEmpty());
    }

    @Test
    void suggestsNonCollidingTargetFile(@TempDir Path temp) throws IOException {
        Path first = SampleProjectFactory.suggestTargetFile(temp);
        assertTrue(first.getFileName().toString().equals("apiro-demo-store.apiro.json"));
        Files.writeString(first, "{}");
        Path second = SampleProjectFactory.suggestTargetFile(temp);
        assertTrue(second.getFileName().toString().equals("apiro-demo-store-2.apiro.json"));
    }
}
