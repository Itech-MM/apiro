package io.github.itech_mm.apiro.service.prerequisite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Capture;
import io.github.itech_mm.apiro.model.Condition;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Prerequisite;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.capture.CapturedValues;
import io.github.itech_mm.apiro.service.capture.Captures;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.FailureKind;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrerequisitesTest {

    private static final class Fake implements Prerequisites.Host {

        private final List<String> calls = new ArrayList<>();
        private final List<CapturedValues.Entry> captured = new ArrayList<>();
        private SendOutcome outcome = done(200);
        private List<Captures.Result> results = List.of();

        @Override
        public List<CapturedValues.Entry> captured() {
            return captured;
        }

        @Override
        public SendOutcome send(RequestItem request) {
            calls.add(request.name());
            return outcome;
        }

        @Override
        public List<Captures.Result> capture(RequestItem request, ResponseData response) {
            return results;
        }
    }

    private static SendOutcome done(int status) {
        ResponseData response = new ResponseData(status, "", 1, 1, 0, 1, List.of(), List.of(), "");
        return new SendOutcome.Done(new ExchangeResult(response, null, List.of()));
    }

    private static RequestItem request(String name) {
        return RequestItem.of(name, HttpMethod.GET, "http://x").withId(name);
    }

    private static Prerequisite first(String id) {
        return new Prerequisite(id, Condition.always(), true);
    }

    private static Prerequisite when(Condition.Kind kind, String value) {
        return new Prerequisite("login", new Condition(kind, "token", value), true);
    }

    private static Project project(RequestItem... items) {
        return Project.create("p").withItems(List.of(items));
    }

    private static Prerequisites.Outcome run(Project project, String id, Fake host) {
        return Prerequisites.run(project, "dev", id, host);
    }

    @Test
    void innerLevelsReplaceOrSwitchOffOuterOnes() {
        RequestItem get = request("get").withPrerequisites(List.of(new Prerequisite("login", null, false)));
        Folder folder = Folder.of("f", List.of(get, request("other"))).withPrerequisites(List.of(first("login")));
        Project project = Project.create("p").withItems(List.of(request("login"), folder));
        assertTrue(Prerequisites.effective(project, "get").isEmpty());
        assertEquals(1, Prerequisites.effective(project, "other").size());
    }

    @Test
    void aProjectLevelLoginDoesNotRunBeforeItself() {
        Project project = project(request("login"), request("get")).withPrerequisites(List.of(first("login")));
        Fake host = new Fake();
        assertTrue(run(project, "login", host).success());
        assertTrue(host.calls.isEmpty());
        assertTrue(run(project, "get", host).success());
        assertEquals(List.of("login"), host.calls);
    }

    @Test
    void chainsRunInOrderAndEachRequestOnce() {
        Project project = project(request("a"),
                request("b").withPrerequisites(List.of(first("a"))),
                request("c").withPrerequisites(List.of(first("b"), first("a"))));
        Fake host = new Fake();
        assertTrue(run(project, "c", host).success());
        assertEquals(List.of("a", "b"), host.calls);
    }

    @Test
    void aLoopBetweenTwoOtherRequestsIsReported() {
        Project project = project(request("a").withPrerequisites(List.of(first("b"))),
                request("b").withPrerequisites(List.of(first("a"))),
                request("c").withPrerequisites(List.of(first("a"))));
        Prerequisites.Outcome outcome = run(project, "c", new Fake());
        assertFalse(outcome.success());
        assertTrue(outcome.error().contains("before itself"));
    }

    @Test
    void conditionsDecideWhetherItRuns() {
        record Case(Condition.Kind kind, String wanted, String value, Long expiresAt, boolean runs) {
        }
        long later = System.currentTimeMillis() + 600_000;
        for (Case item : List.of(
                new Case(Condition.Kind.IF_EMPTY, "", null, null, true),
                new Case(Condition.Kind.IF_EMPTY, "", "t", null, false),
                new Case(Condition.Kind.IF_EXPIRED, "", null, null, true),
                new Case(Condition.Kind.IF_EXPIRED, "", "t", later, false),
                new Case(Condition.Kind.IF_EXPIRED, "", "t", 1L, true),
                new Case(Condition.Kind.IF_MATCHES, "t", "t", null, true),
                new Case(Condition.Kind.IF_MATCHES, "x", "t", null, false))) {
            Project project = project(request("login"),
                    request("get").withPrerequisites(List.of(when(item.kind(), item.wanted()))));
            Fake host = new Fake();
            if (item.value() != null) {
                host.captured.add(new CapturedValues.Entry("token", item.value(), Capture.Store.SESSION,
                        item.expiresAt()));
            }
            run(project, "get", host);
            assertEquals(item.runs(), !host.calls.isEmpty(), item.toString());
        }
    }

    @Test
    void anyFailureStopsTheSend() {
        Project project = project(request("login"), request("get").withPrerequisites(List.of(first("login"))));
        Fake host = new Fake();
        host.outcome = done(401);
        assertTrue(run(project, "get", host).error().contains("401"));
        host.outcome = new SendOutcome.Failed(FailureKind.OTHER, "no route");
        assertTrue(run(project, "get", host).error().contains("no route"));
        host.outcome = done(200);
        host.results = Captures.evaluate(List.of(Capture.of("", null, "")),
                ((SendOutcome.Done) done(200)).result().response());
        assertTrue(run(project, "get", host).error().contains("could not capture"));
    }

    @Test
    void choicesNameEveryRequestWithItsFolders() {
        Project project = Project.create("p").withItems(List.of(request("a"),
                Folder.of("auth", List.of(request("login")))));
        assertEquals(List.of("a", "auth / login"), List.copyOf(Prerequisites.choices(project).values()));
    }

    @Test
    void aMissingRequestIsReported() {
        Project project = project(request("get").withPrerequisites(List.of(first("gone"))));
        assertTrue(run(project, "get", new Fake()).error().contains("no longer exists"));
    }

    @Test
    void savedAndLoadedAtEveryLevel() {
        List<Prerequisite> rows = List.of(when(Condition.Kind.IF_EXPIRED, ""));
        Folder folder = Folder.of("f", List.of(request("get").withPrerequisites(rows))).withPrerequisites(rows);
        Project project = Project.create("p").withPrerequisites(rows).withItems(List.of(folder));
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project));
        assertEquals(Project.PREREQUISITES_VERSION, loaded.version());
        assertEquals(rows, loaded.prerequisites());
        Folder found = (Folder) loaded.items().get(0);
        assertEquals(rows, found.prerequisites());
        assertEquals(rows, ((RequestItem) found.items().get(0)).prerequisites());
    }
}
