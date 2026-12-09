package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.OnFailure;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;
import io.github.itech_mm.apiro.service.http.SendOutcome;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ScenarioOverridesReportTest {
    @Test
    void appliesVariableOverridesDatasetOverridesAndGeneratesDatasetReports() {
        RequestItem req = new RequestItem("r1", "Check User", HttpMethod.GET,
                "http://api.test/${tenant}/${user}", null, null, null, null, null);
        Environment env = Environment.of("staging", List.of(Variable.of("tenant", "default-org")));
        Step step = new Step("s1", "r1", "Verify", List.of(),
                List.of(new Assertion(Assertion.Source.STATUS, "", Assertion.Operator.EQUALS, "200")),
                0, OnFailure.STOP, 0, 0);
        ScenarioItem scenario = new ScenarioItem("sc1", "User Smoke",
                List.of(Variable.of("tenant", "scenario-org"), Variable.of("user", "fallback")),
                List.of(step), List.of(), OnFailure.STOP, null);
        Project project = new Project(null, 0, "p1", "Demo", null, null, null, null, null,
                List.of(env), List.of(req, scenario));

        List<String> urls = new ArrayList<>();
        StepSender sender = new StepSender() {
            @Override
            public SendOutcome send(PreparedRequest request, CancelToken token) {
                urls.add(request.url());
                int status = request.url().endsWith("/bob") ? 500 : 200;
                return new SendOutcome.Done(new ExchangeResult(
                        new ResponseData(status, "", 5, 5, 2, 1, List.of(), List.of(), "{}"), null, List.of()));
            }
        };

        CsvData.Table table = CsvData.parse("user\nalice\nbob\ncharlie\n", ",", true);
        DatasetConfig overrideConfig = new DatasetConfig("cli.csv", ",", true, 2, 3, true);
        DatasetResult datasetResult = new ScenarioRunner(sender, ms -> {})
                .runDataset(project, env.id(), scenario, List.of(Variable.of("tenant", "cli-org")),
                        table, overrideConfig, new CancelToken(), DatasetListener.NONE);

        assertEquals(ScenarioResult.State.FAILED, datasetResult.state());
        assertEquals(1, datasetResult.iterations().size());
        assertEquals(2, datasetResult.iterations().get(0).rowNumber());
        assertEquals(List.of("http://api.test/cli-org/bob"), urls);

        Map<String, String> labels = RunRecords.stepLabels(project, scenario);
        assertEquals("Verify", labels.get("s1"));
        RunRecord record = RunRecords.ofDataset(scenario, env.name(), 1_700_000_000_000L, datasetResult, labels, false);
        assertEquals("FAILED", record.state());
        assertEquals(1, record.steps().size());
        assertEquals("[Row 2] Verify", record.steps().get(0).name());

        String junit = RunReport.junitXml(record);
        assertTrue(junit.contains("name=\"[Row 2] Verify\""));
        assertTrue(junit.contains("failures=\"1\""));

        String html = RunReport.html(record, ZoneOffset.UTC);
        assertTrue(html.contains("[Row 2] Verify"));
    }
}
