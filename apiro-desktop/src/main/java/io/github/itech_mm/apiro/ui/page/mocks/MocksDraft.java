package io.github.itech_mm.apiro.ui.page.mocks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_mm.apiro.model.MockRule;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;

@Service
public class MocksDraft {

    public record Target(String projectId, String ruleId) {
    }

    private final Map<String, List<MockRule>> drafts = new HashMap<>();
    private final ReadOnlyIntegerWrapper targetVersion = new ReadOnlyIntegerWrapper(0);
    private Target requestedTarget;

    public void keep(String projectId, List<MockRule> next) {
        drafts.put(projectId, List.copyOf(next));
    }

    public Optional<List<MockRule>> take(String projectId) {
        return Optional.ofNullable(drafts.remove(projectId));
    }

    public void clear(String projectId) {
        drafts.remove(projectId);
    }

    public ReadOnlyIntegerProperty targetVersionProperty() {
        return targetVersion.getReadOnlyProperty();
    }

    public void requestTarget(String projectId, String ruleId) {
        if (projectId == null || projectId.isBlank()) {
            return;
        }
        requestedTarget = new Target(projectId, ruleId == null ? "" : ruleId);
        targetVersion.set(targetVersion.get() + 1);
    }

    public Optional<Target> takeTarget() {
        Target current = requestedTarget;
        requestedTarget = null;
        return Optional.ofNullable(current);
    }
}
