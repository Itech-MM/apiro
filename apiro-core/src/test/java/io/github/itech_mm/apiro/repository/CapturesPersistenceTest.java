package io.github.itech_mm.apiro.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.service.project.ProjectTree;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CapturesPersistenceTest {

    private static final Capture TOKEN = new Capture("token", Extractor.Source.JSON_PATH, "$.access_token",
            Capture.Store.ENVIRONMENT, true);

    private static final Capture STATUS = Capture.of("code", Extractor.Source.STATUS, "");

    private static RequestItem request(List<Capture> captures) {
        return RequestItem.of("login", HttpMethod.POST, "http://api.test/login").withCaptures(captures);
    }

    private static Project project(RequestItem request) {
        Folder folder = new Folder("f", "f", null, null, null, null, List.of(request), null);
        return new Project(null, 0, null, "p", null, null, null, null, null, null, List.of(folder), null);
    }

    private static RequestItem requestOf(Project project) {
        return (RequestItem) ((Folder) project.items().get(0)).items().get(0);
    }

    @Test
    void keepsCapturesAcrossSaveAndLoad() {
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(request(List.of(TOKEN, STATUS)))));
        assertEquals(List.of(TOKEN, STATUS), requestOf(loaded).captures());
        assertEquals(Project.CAPTURES_VERSION, loaded.version());
    }

    @Test
    void keepsDisabledAndSessionRows() {
        Capture off = new Capture("x", Extractor.Source.HEADER, "X-Id", Capture.Store.SESSION, false);
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(request(List.of(off)))));
        assertEquals(List.of(off), requestOf(loaded).captures());
    }

    @Test
    void usesTheNewVersionOnlyWhenCapturesExist() {
        Project plain = ProjectJson.fromJson(ProjectJson.toJson(project(request(List.of()))));
        assertTrue(plain.version() < Project.CAPTURES_VERSION);
        Project rows = ProjectJson.fromJson(ProjectJson.toJson(project(request(List.of(TOKEN)))));
        assertEquals(Project.CAPTURES_VERSION, rows.version());
    }

    @Test
    void computedRowsAloneKeepTheirVersion() {
        RequestItem item = request(List.of()).withComputed(List.of(ComputedVariable.of("a", "uuid", Map.of())));
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project(item)));
        assertEquals(Project.COMPUTED_VERSION, loaded.version());
    }

    @Test
    void readsFilesWrittenBeforeCapturesExisted() {
        String json = "{\"format\":\"apiro-project\",\"version\":9,\"name\":\"p\",\"items\":["
                + "{\"type\":\"request\",\"name\":\"r\",\"method\":\"GET\",\"url\":\"http://a\"}]}";
        Project loaded = ProjectJson.fromJson(json);
        assertTrue(((RequestItem) loaded.items().get(0)).captures().isEmpty());
    }

    @Test
    void fillsDefaultsForIncompleteRows() {
        Capture sparse = new Capture(" token ", null, null, null, true);
        assertEquals("token", sparse.name());
        assertEquals(Extractor.Source.JSON_PATH, sparse.source());
        assertEquals("", sparse.expression());
        assertEquals(Capture.Store.SESSION, sparse.store());
    }

    @Test
    void buildsAnExtractorFromTheRow() {
        assertEquals(new Extractor("token", Extractor.Source.JSON_PATH, "$.access_token"), TOKEN.extractor());
    }

    @Test
    void everyWithMethodKeepsTheCaptures() {
        RequestItem item = request(List.of(TOKEN));
        assertEquals(List.of(TOKEN), item.withId(null).captures());
        assertEquals(List.of(TOKEN), item.withName("n").captures());
        assertEquals(List.of(TOKEN), item.withAuth(null).captures());
        assertEquals(List.of(TOKEN), item.withBody(RequestBody.none()).captures());
        assertEquals(List.of(TOKEN), item.withManifest(null, null).captures());
        assertEquals(List.of(TOKEN), item.withComputed(List.of()).captures());
        assertEquals(List.of(), item.withCaptures(List.of()).captures());
    }

    @Test
    void theOlderConstructorsStartWithoutCaptures() {
        RequestItem item = new RequestItem(null, "r", HttpMethod.GET, "http://a", null, null, null, null, null);
        assertTrue(item.captures().isEmpty());
    }

    @Test
    void renamingAndDuplicatingKeepTheCaptures() {
        Project source = project(request(List.of(TOKEN)));
        String id = requestOf(source).id();
        Project renamed = ProjectTree.withRenamed(source, id, "signin");
        assertEquals(List.of(TOKEN), requestOf(renamed).captures());
        RequestItem copy = (RequestItem) ProjectTree.copyOf(requestOf(source));
        assertEquals(List.of(TOKEN), copy.captures());
        assertEquals("login copy", copy.name());
    }
}
