package io.github.itech_mm.apiro.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import java.util.List;
import org.junit.jupiter.api.Test;

class RunComparisonTest {

    @Test
    void detectsNewlyFailingNewlyPassingSlowerAndFlakySteps() {
        RunRecord run1 = new RunRecord("r1", 1000L, "Checkout", "dev", "PASSED", "", 200L, List.of(
                new RunStep("s1", "Login", "PASSED", 200, 50L, "", ""),
                new RunStep("s2", "Pay", "FAILED", 500, 40L, "boom", ""),
                new RunStep("s3", "Receipt", "PASSED", 200, 100L, "", "")), "", false, "MCP");
        RunRecord run2 = new RunRecord("r2", 2000L, "Checkout", "dev", "FAILED", "Login failed", 340L, List.of(
                new RunStep("s1", "Login", "FAILED", 503, 55L, "down", ""),
                new RunStep("s2", "Pay", "PASSED", 200, 42L, "", ""),
                new RunStep("s3", "Receipt", "PASSED", 200, 220L, "", "")), "", false, "MCP");

        RunComparison.Result diff = RunComparison.compare(run1, run2, List.of(run1, run2));
        assertEquals("r1", diff.baselineRunId());
        assertEquals("r2", diff.currentRunId());
        assertEquals(1, diff.newlyFailing().size());
        assertEquals("Login", diff.newlyFailing().get(0).name());
        assertEquals(1, diff.newlyPassing().size());
        assertEquals("Pay", diff.newlyPassing().get(0).name());
        assertEquals(2, diff.changedStatuses().size());
        assertEquals(1, diff.slowerSteps().size());
        assertEquals("Receipt", diff.slowerSteps().get(0).name());
        assertTrue(diff.flakyCandidates().contains("Login"));
        assertTrue(diff.flakyCandidates().contains("Pay"));
    }

    @Test
    void doesNotFlagFlakyStepsAcrossDifferentEnvironments() {
        RunRecord mockRun = new RunRecord("r-mock", 1000L, "Login Flow", "Mock", "PASSED", "", 60L, List.of(
                new RunStep("s1", "Login", "PASSED", 200, 30L, "", "")), "", true, "MCP");
        RunRecord uatRun = new RunRecord("r-uat", 2000L, "Login Flow", "uat", "FAILED", "bad creds", 90L, List.of(
                new RunStep("s1", "Login", "FAILED", 401, 45L, "unauthorized", "")), "", false, "MCP");

        assertTrue(RunComparison.detectFlaky(List.of(mockRun, uatRun)).isEmpty());
        assertTrue(RunComparison.detectFlaky(List.of(mockRun, uatRun), "uat").isEmpty());
        assertTrue(RunComparison.compare(mockRun, uatRun, List.of(mockRun, uatRun)).flakyCandidates().isEmpty());

        RunRecord uatRun2 = new RunRecord("r-uat-2", 3000L, "Login Flow", "uat", "PASSED", "", 80L, List.of(
                new RunStep("s1", "Login", "PASSED", 200, 40L, "", "")), "", false, "MCP");
        assertEquals(List.of("Login"), RunComparison.detectFlaky(List.of(mockRun, uatRun, uatRun2), "uat"));
    }
}
