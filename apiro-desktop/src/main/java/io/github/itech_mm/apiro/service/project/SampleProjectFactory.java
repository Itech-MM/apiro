package io.github.itech_mm.apiro.service.project;

import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.scenario.ScenarioEdit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Builds a ready-to-run starter project showcasing variables, environments, requests,
 * a 2-step scenario diagram, and a local mock rule for first-time users.
 */
public final class SampleProjectFactory {

    public static final String SAMPLE_NAME = "Apiro Demo Store";
    private static final String BASE_FILENAME = "apiro-demo-store";
    private static final String EXTENSION = ".apiro.json";

    private SampleProjectFactory() {
    }

    public static Project createSampleProject() {
        RequestItem listPosts = RequestItem.of("List Posts", HttpMethod.GET, "${baseUrl}/posts?_limit=5");
        RequestItem getPost = RequestItem.of("Get Post by ID", HttpMethod.GET, "${baseUrl}/posts/1");
        RequestItem createPost = RequestItem.of("Create Post", HttpMethod.POST, "${baseUrl}/posts")
                .withBody(RequestBody.of(BodyType.JSON,
                        "{\n  \"title\": \"Hello from Apiro\",\n  \"body\": \"Created during the quick-start tour\",\n  \"userId\": 1\n}"));

        Folder postsFolder = Folder.of("Demo API", List.of(listPosts, getPost, createPost));

        Project seed = new Project(Project.FORMAT, Project.CURRENT_VERSION, null, SAMPLE_NAME, null, null, null,
                null, null, null, List.of(postsFolder));
        Step base1 = ScenarioEdit.snapshotStep(seed, listPosts.id(), "1. Fetch Posts");
        Step step1 = new Step(UUID.randomUUID().toString(), listPosts.id(), "1. Fetch Posts",
                List.of(), List.of(), base1.headers(), base1.query(), base1.urlOverride(), 0, OnFailure.STOP, 80, 80,
                base1.bodyOverride(), base1.auth());
        Step base2 = ScenarioEdit.snapshotStep(seed, createPost.id(), "2. Create Post");
        Step step2 = new Step(UUID.randomUUID().toString(), createPost.id(), "2. Create Post",
                List.of(), List.of(), base2.headers(), base2.query(), base2.urlOverride(), 0, OnFailure.STOP, 360, 80,
                base2.bodyOverride(), base2.auth());
        ScenarioItem smokeScenario = new ScenarioItem(
                UUID.randomUUID().toString(),
                "Quick Smoke Flow",
                List.of(),
                List.of(step1, step2),
                List.of(Edge.of(step1.id(), step2.id())),
                OnFailure.STOP,
                null);

        Environment publicEnv = Environment.of("Public Demo", List.of(
                Variable.of("baseUrl", "https://jsonplaceholder.typicode.com")));
        Environment mockEnv = Environment.mock("Local Mock", List.of(
                Variable.of("baseUrl", "http://127.0.0.1:8787")));

        MockRule mockPosts = MockRule.of(
                "Mock List Posts",
                MockMatch.of(HttpMethod.GET, "/posts"),
                MockResponse.of(200, "[\n  {\"id\": 1, \"title\": \"Served by Apiro Mock Engine\"}\n]"));

        return Project.create(SAMPLE_NAME)
                .withVariables(List.of(Variable.of("baseUrl", "https://jsonplaceholder.typicode.com")))
                .withEnvironments(List.of(publicEnv, mockEnv))
                .withItems(List.of(postsFolder, smokeScenario))
                .withMocks(List.of(mockPosts));
    }

    public static Path suggestTargetFile(Path directory) {
        Path baseDir = (directory != null && Files.isDirectory(directory))
                ? directory
                : Path.of(System.getProperty("user.home"), "ApiroProjects");
        Path candidate = baseDir.resolve(BASE_FILENAME + EXTENSION);
        int index = 2;
        while (Files.exists(candidate)) {
            candidate = baseDir.resolve(BASE_FILENAME + "-" + index + EXTENSION);
            index++;
        }
        return candidate;
    }
}
