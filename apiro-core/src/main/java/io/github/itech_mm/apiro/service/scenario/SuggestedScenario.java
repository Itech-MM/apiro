package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.ScenarioItem;

public record SuggestedScenario(String id, String name, String rationale, Confidence confidence, ScenarioItem scenario) {

    public enum Confidence {
        HIGH, MEDIUM
    }

    public SuggestedScenario {
        id = id == null ? "" : id;
        name = name == null ? "" : name;
        rationale = rationale == null ? "" : rationale;
        confidence = confidence == null ? Confidence.MEDIUM : confidence;
    }
}
