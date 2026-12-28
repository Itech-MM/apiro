package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BranchRule;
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
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScenarioEndStepTest {

    private static final class FakeSender implements StepSender {
        final Deque<SendOutcome> outcomes = new ArrayDeque<>();
        final List<PreparedRequest> sent = new ArrayList<>();

        FakeSender(SendOutcome... scripted) {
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
        return new RequestItem(id, id, HttpMethod.GET, "http://api.test" + path, null, null, null, null, null);
    }

    @Test
    void endFailStopsFlowWithMessageAndSkipsUnreachedSteps() {
        RequestItem r1 = get("r1", "/login");
        RequestItem r2 = get("r2", "/profile");
        Step s1 = new Step("s1", "r1", "Login", null, null, 0, null, 0, 0);
        Step end = Step.end("e1", "Stop on auth error", Step.EndOutcome.FAIL, "Unauthorized login", 0, 0);
        Step s2 = new Step("s2", "r2", "Profile", null, null, 0, null, 0, 0);
        ScenarioItem scenario = new ScenarioItem(
                "sc-1",
                "Auth flow",
                null,
                List.of(s1, end, s2),
                List.of(
                        Edge.of("s1", "e1", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "401")), "401"),
                        Edge.of("s1", "s2", EdgeCondition.ELSE, "else")),
                OnFailure.STOP);
        Project project = new Project(null, 0, "p1", "Test", null, null, null, null, null, null, List.of(r1, r2, scenario));
        FakeSender sender = new FakeSender(reply(401, "{}"));
        ScenarioResult result = new ScenarioRunner(sender).run(project, null, scenario, new CancelToken());
        assertEquals(ScenarioResult.State.FAILED, result.state());
        assertEquals(1, sender.sent.size());
        StepResult endResult = result.steps().stream()
                .filter(item -> item.step().id().equals("e1"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.FAILED, endResult.state());
        assertEquals("Unauthorized login", endResult.message());
        StepResult skipped = result.steps().stream()
                .filter(item -> item.step().id().equals("s2"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.SKIPPED, skipped.state());
    }

    @Test
    void endPassStopsFlowCleanlyAndSkipsUnreachedSteps() {
        RequestItem r1 = get("r1", "/check");
        RequestItem r2 = get("r2", "/next");
        Step s1 = new Step("s1", "r1", "Check", null, null, 0, null, 0, 0);
        Step end = Step.end("e-ok", "Done early", Step.EndOutcome.PASS, "Already synced", 0, 0);
        Step s2 = new Step("s2", "r2", "Next", null, null, 0, null, 0, 0);
        ScenarioItem scenario = new ScenarioItem(
                "sc-2",
                "Check flow",
                null,
                List.of(s1, end, s2),
                List.of(
                        Edge.of("s1", "e-ok", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "204")), "204"),
                        Edge.of("s1", "s2", EdgeCondition.ELSE, "else")),
                OnFailure.STOP);
        Project project = new Project(null, 0, "p2", "Test", null, null, null, null, null, null, List.of(r1, r2, scenario));
        FakeSender sender = new FakeSender(reply(204, ""));
        ScenarioResult result = new ScenarioRunner(sender).run(project, null, scenario, new CancelToken());
        assertEquals(ScenarioResult.State.PASSED, result.state());
        assertEquals(1, sender.sent.size());
        StepResult endResult = result.steps().stream()
                .filter(item -> item.step().id().equals("e-ok"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.PASSED, endResult.state());
        assertEquals("Already synced", endResult.message());
        StepResult skipped = result.steps().stream()
                .filter(item -> item.step().id().equals("s2"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.SKIPPED, skipped.state());
    }

    @Test
    void graphRejectsOutgoingEdgeFromEndStep() {
        Step s1 = new Step("s1", "r1", "Start", null, null, 0, null, 0, 0);
        Step end = Step.end("e1", "End", Step.EndOutcome.FAIL, "", 0, 0);
        Step s2 = new Step("s2", "r2", "After", null, null, 0, null, 0, 0);
        ScenarioItem scenario = new ScenarioItem(
                "sc-3",
                "Invalid",
                null,
                List.of(s1, end, s2),
                List.of(Edge.of("s1", "e1"), Edge.of("e1", "s2")),
                OnFailure.STOP);
        ScenarioGraph.Plan plan = ScenarioGraph.plan(scenario);
        assertFalse(plan.valid());
        assertTrue(plan.problem().contains("outgoing"));
    }

    @Test
    void quickFixEndOnFailureBranchClearsWarningAndHandlesFailure() {
        RequestItem r1 = get("r1", "/login");
        RequestItem r2 = get("r2", "/next");
        Step login = new Step("s1", "r1", "Operator login", null,
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                0, OnFailure.STOP, 0, 0);
        Step next = new Step("s2", "r2", "Dashboard", null, null, 0, null, 0, 0);
        ScenarioItem original = new ScenarioItem(
                "sc-4",
                "Operator flow",
                null,
                List.of(login, next),
                List.of(Edge.of("s1", "s2", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok")),
                OnFailure.STOP);
        assertTrue(ScenarioGraph.warnings(original).stream()
                .anyMatch(warning -> warning.contains("stops the scenario when an assertion fails")));
        assertEquals(List.of("s1"), ScenarioGraph.assertionFailureWarningStepIds(original));

        ScenarioItem fixed = ScenarioEdit.withEndOnFailureBranch(original, "s1");
        assertTrue(ScenarioGraph.warnings(fixed).stream()
                .noneMatch(warning -> warning.contains("stops the scenario when an assertion fails")));
        assertTrue(ScenarioGraph.warnings(fixed).stream()
                .anyMatch(warning -> warning.contains("no Else")));
        assertTrue(ScenarioGraph.assertionFailureWarningStepIds(fixed).isEmpty());
        assertTrue(fixed.steps().stream().anyMatch(Step::isEnd));

        Project project = new Project(null, 0, "p4", "Test", null, null, null, null, null, null, List.of(r1, r2, fixed));
        FakeSender sender = new FakeSender(reply(401, "{}"));
        ScenarioResult result = new ScenarioRunner(sender).run(project, null, fixed, new CancelToken());
        assertEquals(ScenarioResult.State.FAILED, result.state());
        assertEquals(1, sender.sent.size());
        StepResult endResult = result.steps().stream()
                .filter(item -> item.step().isEnd())
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.FAILED, endResult.state());
        StepResult skipped = result.steps().stream()
                .filter(item -> item.step().id().equals("s2"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.SKIPPED, skipped.state());
    }

    @Test
    void projectJsonRoundTripsEndStepAndStampsVersion() {
        RequestItem r1 = get("r1", "/ping");
        Step s1 = new Step("s1", "r1", "Ping", null, null, 0, null, 0, 0);
        Step end = Step.end("e1", "Stop here", Step.EndOutcome.PASS, "All done", 120, 80);
        ScenarioItem scenario = new ScenarioItem(
                "sc-5",
                "Roundtrip",
                null,
                List.of(s1, end),
                List.of(Edge.of("s1", "e1")),
                OnFailure.STOP);
        Project project = new Project(null, 0, "p5", "Test", null, null, null, null, null, null, List.of(r1, scenario));
        String json = ProjectJson.toJson(project);
        Project restored = ProjectJson.fromJson(json);
        assertEquals(Project.END_STEP_VERSION, restored.version());
        ScenarioItem restoredScenario = (ScenarioItem) restored.findItem("sc-5").orElseThrow();
        Step restoredEnd = restoredScenario.steps().get(1);
        assertTrue(restoredEnd.isEnd());
        assertEquals(Step.EndOutcome.PASS, restoredEnd.endOutcome());
        assertEquals("All done", restoredEnd.endMessage());
        assertEquals("", restoredEnd.requestId());
    }

    @Test
    void skipsExtractionWhenRoutingToGround() {
        RequestItem r1 = get("r1", "/login");
        RequestItem r2 = get("r2", "/profile");
        Step login = new Step("s1", "r1", "Login",
                List.of(new Extractor("token", Extractor.Source.JSON_PATH, "$.data.token")),
                null, 0, OnFailure.STOP, 0, 0);
        Step ground = Step.end("g1", "Ground", Step.EndOutcome.FAIL, "Unauthorized", 0, 0);
        Step profile = new Step("s2", "r2", "Profile", null, null, 0, null, 0, 0);
        ScenarioItem scenario = new ScenarioItem(
                "sc-6",
                "Ground skips extraction",
                null,
                List.of(login, ground, profile),
                List.of(
                        Edge.of("s1", "s2", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok"),
                        Edge.of("s1", "g1", EdgeCondition.ELSE, "else")),
                OnFailure.STOP);
        Project project = new Project(null, 0, "p6", "Test", null, null, null, null, null, null, List.of(r1, r2, scenario));
        FakeSender sender = new FakeSender(reply(401, "{}"));
        ScenarioResult result = new ScenarioRunner(sender).run(project, null, scenario, new CancelToken());
        assertEquals(ScenarioResult.State.FAILED, result.state());
        StepResult loginResult = result.steps().stream()
                .filter(item -> item.step().id().equals("s1"))
                .findFirst()
                .orElseThrow();
        assertTrue(loginResult.extractions().isEmpty());
        StepResult skipped = result.steps().stream()
                .filter(item -> item.step().id().equals("s2"))
                .findFirst()
                .orElseThrow();
        assertEquals(StepResult.State.SKIPPED, skipped.state());
    }
}
