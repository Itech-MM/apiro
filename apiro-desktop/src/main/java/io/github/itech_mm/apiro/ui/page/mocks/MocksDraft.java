package io.github.itech_mm.apiro.ui.page.mocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.itech_framework.core.annotations.components.levels.Service;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.service.mock.MockRules;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;

@Service
public class MocksDraft {

    public record Target(String projectId, String ruleId) {
    }

    public record Entry(List<MockRule> baseline, List<MockRule> draft) {

        public Entry {
            baseline = baseline == null ? List.of() : List.copyOf(baseline);
            draft = draft == null ? List.of() : List.copyOf(draft);
        }
    }

    private final Map<String, Entry> drafts = new HashMap<>();
    private final ReadOnlyIntegerWrapper targetVersion = new ReadOnlyIntegerWrapper(0);
    private Target requestedTarget;

    public void keep(String projectId, List<MockRule> baseline, List<MockRule> next) {
        drafts.put(projectId, new Entry(baseline, next));
    }

    public Optional<List<MockRule>> take(String projectId, List<MockRule> current) {
        Entry entry = drafts.remove(projectId);
        if (entry == null) {
            return Optional.empty();
        }
        return Optional.of(merge(entry.baseline(), entry.draft(), current));
    }

    public void clear(String projectId) {
        drafts.remove(projectId);
    }

    public static List<MockRule> merge(List<MockRule> baseline, List<MockRule> draft, List<MockRule> current) {
        List<MockRule> baseList = baseline == null ? List.of() : baseline;
        List<MockRule> draftList = draft == null ? List.of() : draft;
        List<MockRule> liveList = current == null ? List.of() : current;
        if (MockRules.sameRules(liveList, baseList)) {
            return List.copyOf(draftList);
        }

        Map<String, MockRule> baseById = new HashMap<>();
        for (MockRule rule : baseList) {
            baseById.put(rule.id(), rule);
        }
        Map<String, MockRule> liveById = new HashMap<>();
        for (MockRule rule : liveList) {
            liveById.put(rule.id(), rule);
        }

        List<MockRule> merged = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (MockRule draftRule : draftList) {
            String id = draftRule.id();
            seenIds.add(id);
            MockRule baseRule = baseById.get(id);
            MockRule liveRule = liveById.get(id);
            if (baseRule != null && liveRule == null) {
                if (!MockRules.sameRule(draftRule, baseRule)) {
                    merged.add(draftRule);
                }
            } else if (baseRule != null && liveRule != null
                    && MockRules.sameRule(draftRule, baseRule)
                    && !MockRules.sameRule(liveRule, baseRule)) {
                merged.add(liveRule);
            } else {
                merged.add(draftRule);
            }
        }

        for (MockRule liveRule : liveList) {
            if (!baseById.containsKey(liveRule.id()) && !seenIds.contains(liveRule.id())) {
                merged.add(liveRule);
            }
        }
        return List.copyOf(merged);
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
