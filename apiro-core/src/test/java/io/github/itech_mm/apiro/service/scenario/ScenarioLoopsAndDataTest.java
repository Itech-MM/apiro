package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.Extractor;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import io.github.itech_mm.apiro.service.variables.VariableResolver;
import io.github.itech_mm.apiro.service.variables.VariableScope;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScenarioLoopsAndDataTest {

    private static final String BASE = "http://api.test";

    private static final class Fake implements StepSender {
        final Deque<SendOutcome> outcomes = new ArrayDeque<>();
        final List<PreparedRequest> sent = new ArrayList<>();

        Fake(SendOutcome... scripted) {
            outcomes.addAll(List.of(scripted));
        }

        @Override
        public SendOutcome send(PreparedRequest request, CancelToken token) {
            sent.add(request);
            return outcomes.isEmpty() ? reply(200, "{}") : outcomes.poll();
        }
    }

    private static SendOutcome reply(int status, String body) {
        ResponseData response = new ResponseData(status, "", 5, 2, body.length(), 1, List.of(), null, body);
        return new SendOutcome.Done(new ExchangeResult(response, null, null));
    }

    private static RequestItem get(String id, String path) {
        return new RequestItem(id, id, HttpMethod.GET, BASE + path, null, null, null, null, null);
    }

    private static Project project(RequestItem... requests) {
        return new Project(null, 0, "p", "Shop", null, null, null, null, null, null, List.of(requests));
    }

    private static Step step(String id, String requestId, List<Extractor> extractors, List<Assertion> assertions) {
        return new Step(id, requestId, id, extractors, assertions, 0, null, 0, 0);
    }

    @Test
    void executesBoundedSelfLoopUntilConditionClearsAndExits() {
        Project project = project(
                get("start", "/jobs"),
                get("poll", "/jobs/${jobId}"),
                get("done", "/jobs/${jobId}/result"));

        Step s1 = step("s1", "start",
                List.of(new Extractor("jobId", Extractor.Source.JSON_PATH, "$.id")), List.of());
        Step s2 = step("s2", "poll", List.of(), List.of());
        Step s3 = step("s3", "done", List.of(), List.of());

        Edge e1 = Edge.of("s1", "s2");
        Edge loop = Edge.loop("s2", "s2",
                EdgeCondition.all(BranchRule.jsonPath("$.status", BranchRule.Operator.NOT_EQUALS, "READY")),
                "wait", 5, 25);
        Edge exit = Edge.of("s2", "s3", EdgeCondition.ELSE, "ready");

        ScenarioItem flow = new ScenarioItem("sc", "PollFlow", null, List.of(s1, s2, s3),
                List.of(e1, loop, exit), OnFailure.STOP, null);

        ScenarioGraph.Plan plan = ScenarioGraph.plan(flow);
        assertTrue(plan.valid(), plan.problem());
        assertTrue(plan.isLoopEdge(loop));
        assertFalse(plan.isLoopEdge(e1));

        Fake fake = new Fake(
                reply(200, "{\"id\":\"j1\"}"),
                reply(200, "{\"status\":\"PENDING\"}"),
                reply(200, "{\"status\":\"RUNNING\"}"),
                reply(200, "{\"status\":\"READY\"}"),
                reply(200, "{\"ok\":true}"));
        List<Long> sleeps = new ArrayList<>();
        ScenarioResult result = new ScenarioRunner(fake, sleeps::add)
                .run(project, "", flow, new CancelToken(), ScenarioListener.NONE);

        assertEquals(ScenarioResult.State.PASSED, result.state());
        assertEquals(5, fake.sent.size());
        assertEquals(List.of(25L, 25L), sleeps);
        assertEquals(1, result.steps().get(1).pass());
        assertEquals(2, result.steps().get(2).pass());
        assertEquals(3, result.steps().get(3).pass());
    }

    @Test
    void stopsLoopingWhenMaxIterationsReached() {
        Project project = project(get("poll", "/status"));
        Step s1 = step("s1", "poll", List.of(), List.of());
        Edge self = Edge.loop("s1", "s1", EdgeCondition.ALWAYS, "retry", 3, 0);
        ScenarioItem flow = new ScenarioItem("sc", "Repeat", null, List.of(s1), List.of(self), OnFailure.STOP, null);

        Fake fake = new Fake();
        ScenarioResult result = new ScenarioRunner(fake, ms -> {})
                .run(project, "", flow, new CancelToken(), ScenarioListener.NONE);

        assertEquals(ScenarioResult.State.PASSED, result.state());
        assertEquals(4, fake.sent.size());
        assertTrue(result.message().contains("loop limit reached"));
    }

    @Test
    void runsScenarioOverCsvRowsWithVariablePrecedence() {
        Project project = project(
                get("login", "/login/${username}"),
                get("profile", "/me/${username}?row=${_row}&tok=${token}"));

        Step s1 = step("s1", "login",
                List.of(new Extractor("token", Extractor.Source.JSON_PATH, "$.token")), List.of());
        Step s2 = step("s2", "profile", List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "${expected}")));

        DatasetConfig config = new DatasetConfig("users.csv", ",", true, 0, 0, false);
        ScenarioItem flow = new ScenarioItem("sc", "DataFlow",
                List.of(Variable.of("username", "default_user")),
                List.of(s1, s2), List.of(), OnFailure.STOP, config);

        CsvData.Table table = CsvData.parse("username,expected\nalice,200\nbob,404\n", ",", true);
        Fake fake = new Fake(
                reply(200, "{\"token\":\"t1\"}"), reply(200, "{}"),
                reply(200, "{\"token\":\"t2\"}"), reply(200, "{}"));

        DatasetResult result = new ScenarioRunner(fake, ms -> {})
                .runDataset(project, "", flow, table, new CancelToken(), DatasetListener.NONE);

        assertEquals(ScenarioResult.State.FAILED, result.state());
        assertEquals(2, result.iterations().size());
        assertEquals(ScenarioResult.State.PASSED, result.iterations().get(0).result().state());
        assertEquals(ScenarioResult.State.FAILED, result.iterations().get(1).result().state());
        assertEquals(BASE + "/login/alice", fake.sent.get(0).url());
        assertEquals(BASE + "/me/alice?row=1&tok=t1", fake.sent.get(1).url());
        assertEquals(BASE + "/me/bob?row=2&tok=t2", fake.sent.get(3).url());
    }

    @Test
    void stopsDatasetEarlyWhenStopOnFailureIsEnabled() {
        Project project = project(get("check", "/check/${user}"));
        Step s1 = step("s1", "check", List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")));
        DatasetConfig config = new DatasetConfig("users.csv", ",", true, 0, 0, true);
        ScenarioItem flow = new ScenarioItem("sc", "StopEarly", null, List.of(s1), List.of(), OnFailure.STOP, config);

        CsvData.Table table = CsvData.parse("user\nalice\nbob\ncharlie\n", ",", true);
        Fake fake = new Fake(reply(500, "{}"), reply(200, "{}"), reply(200, "{}"));

        DatasetResult result = new ScenarioRunner(fake, ms -> {})
                .runDataset(project, "", flow, table, new CancelToken(), DatasetListener.NONE);

        assertEquals(ScenarioResult.State.FAILED, result.state());
        assertEquals(1, result.iterations().size());
        assertEquals(1, fake.sent.size());
    }

    @Test
    void persistsDatasetAndLoopEdgeMetadataAndBumpsVersion() {
        Edge loop = Edge.loop("a", "a", EdgeCondition.ALWAYS, "retry", 7, 150);
        DatasetConfig dataset = new DatasetConfig("data/users.csv", ";", false, 2, 10, true);
        ScenarioItem scenario = new ScenarioItem("sc", "Persisted", null,
                List.of(step("a", "r1", List.of(), List.of())), List.of(loop), OnFailure.STOP, dataset);
        Project project = new Project(null, 0, "p", "Demo", null, null, null, null, null, null, List.of(scenario));

        String json = ProjectJson.toJson(project);
        Project restored = ProjectJson.fromJson(json);
        ScenarioItem loaded = (ScenarioItem) restored.items().get(0);

        assertEquals(Project.LOOPS_DATA_VERSION, restored.version());
        assertNotNull(loaded.dataset());
        assertEquals("data/users.csv", loaded.dataset().filePath());
        assertEquals(";", loaded.dataset().delimiter());
        assertFalse(loaded.dataset().hasHeader());
        assertEquals(2, loaded.dataset().startRow());
        assertEquals(10, loaded.dataset().endRow());
        assertTrue(loaded.dataset().stopOnFailure());
        assertEquals(7, loaded.edges().get(0).maxIterations());
        assertEquals(150, loaded.edges().get(0).delayMillis());
    }

    @Test
    void tracksDatasetVariablesInVariableScopeAndClearsOnReset() {
        Project project = project(get("login", "/login"));
        Step s1 = step("s1", "login", List.of(), List.of());
        ScenarioItem scenario = new ScenarioItem("sc", "DataScope", List.of(), List.of(s1), List.of(),
                OnFailure.STOP, new DatasetConfig("users.csv", ",", true, 0, 0, false));
        List<String> cols = List.of("login_name", "password");
        VariableResolver resolver = ScenarioScope.forStep(project, "", scenario, s1, cols);
        VariableScope.update(resolver, CsvData.variableNames(cols));

        assertEquals(Set.of("login_name", "password", "_row", "_index", "_total"), VariableScope.dataset());
        assertTrue(VariableScope.isDatasetVariable("login_name"));
        assertTrue(VariableScope.isDatasetVariable("_row"));
        assertFalse(VariableScope.isDatasetVariable("missing"));
        assertTrue(VariableScope.current().containsKey("login_name"));

        VariableScope.update(null);
        assertTrue(VariableScope.dataset().isEmpty());
        assertTrue(VariableScope.current().isEmpty());
    }
}
