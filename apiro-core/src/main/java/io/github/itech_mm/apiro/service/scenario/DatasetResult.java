package io.github.itech_mm.apiro.service.scenario;

import java.util.List;
import java.util.Map;

public record DatasetResult(String scenarioId, ScenarioResult.State state, String message,
                            List<IterationResult> iterations, long millis) {

    public record IterationResult(int rowNumber, Map<String, String> rowData, ScenarioResult result) {

        public IterationResult {
            rowNumber = Math.max(1, rowNumber);
            rowData = rowData == null ? Map.of() : Map.copyOf(rowData);
        }
    }

    public DatasetResult {
        message = message == null ? "" : message;
        iterations = iterations == null ? List.of() : List.copyOf(iterations);
    }

    public long count(ScenarioResult.State wanted) {
        return iterations.stream().filter(it -> it.result() != null && it.result().state() == wanted).count();
    }
}
