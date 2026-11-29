package io.github.itech_mm.apiro.service.scenario;

import java.util.Map;

public interface DatasetListener {

    DatasetListener NONE = new DatasetListener() {
    };

    default void onDatasetStarted(int totalRows) {
    }

    default void onIterationStarted(int rowNumber, int totalRows, Map<String, String> rowData) {
    }

    default ScenarioListener iterationListener(int rowNumber, int totalRows, Map<String, String> rowData) {
        return ScenarioListener.NONE;
    }

    default void onIterationFinished(DatasetResult.IterationResult iteration) {
    }

    default void onDatasetFinished(DatasetResult result) {
    }
}
