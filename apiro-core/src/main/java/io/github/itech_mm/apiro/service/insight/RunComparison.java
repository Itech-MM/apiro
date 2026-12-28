package io.github.itech_mm.apiro.service.insight;

import io.github.itech_mm.apiro.model.RunRecord;
import io.github.itech_mm.apiro.model.RunStep;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class RunComparison {

    public static final double DEFAULT_SLOWER_RATIO = 1.20;
    public static final long DEFAULT_SLOWER_MIN_DELTA_MS = 10;

    public record StepDelta(
            String key,
            String name,
            String baselineState,
            String currentState,
            int baselineStatus,
            int currentStatus,
            long baselineMillis,
            long currentMillis,
            String currentMessage) {
    }

    public record Result(
            String baselineRunId,
            String currentRunId,
            String baselineState,
            String currentState,
            long baselineMillis,
            long currentMillis,
            List<StepDelta> newlyFailing,
            List<StepDelta> newlyPassing,
            List<StepDelta> changedStatuses,
            List<StepDelta> slowerSteps,
            List<String> flakyCandidates) {
    }

    private RunComparison() {
    }

    public static Result compare(RunRecord baseline, RunRecord current) {
        return compare(baseline, current, List.of());
    }

    public static Result compare(RunRecord baseline, RunRecord current, List<RunRecord> history) {
        Map<String, RunStep> baseSteps = indexSteps(baseline);
        Map<String, RunStep> currSteps = indexSteps(current);
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(baseSteps.keySet());
        keys.addAll(currSteps.keySet());

        List<StepDelta> newlyFailing = new ArrayList<>();
        List<StepDelta> newlyPassing = new ArrayList<>();
        List<StepDelta> changedStatuses = new ArrayList<>();
        List<StepDelta> slowerSteps = new ArrayList<>();

        for (String key : keys) {
            RunStep before = baseSteps.get(key);
            RunStep after = currSteps.get(key);
            if (before == null || after == null) {
                continue;
            }
            String name = after.name().isBlank() ? before.name() : after.name();
            StepDelta delta = new StepDelta(
                    key,
                    name,
                    before.state(),
                    after.state(),
                    before.status(),
                    after.status(),
                    before.millis(),
                    after.millis(),
                    after.message());
            if (!isFailed(before.state()) && isFailed(after.state())) {
                newlyFailing.add(delta);
            } else if (isFailed(before.state()) && "PASSED".equals(after.state())) {
                newlyPassing.add(delta);
            }
            if (before.status() != after.status() || !before.state().equals(after.state())) {
                changedStatuses.add(delta);
            }
            long diff = after.millis() - before.millis();
            if (diff >= DEFAULT_SLOWER_MIN_DELTA_MS
                    && (before.millis() == 0 || after.millis() >= before.millis() * DEFAULT_SLOWER_RATIO)) {
                slowerSteps.add(delta);
            }
        }

        String targetEnv = current == null ? "" : current.environmentName();
        List<String> flaky = targetEnv == null || targetEnv.isBlank()
                ? detectFlaky(history)
                : detectFlaky(history, targetEnv);
        return new Result(
                baseline == null ? "" : baseline.id(),
                current == null ? "" : current.id(),
                baseline == null ? "" : baseline.state(),
                current == null ? "" : current.state(),
                baseline == null ? 0 : baseline.millis(),
                current == null ? 0 : current.millis(),
                List.copyOf(newlyFailing),
                List.copyOf(newlyPassing),
                List.copyOf(changedStatuses),
                List.copyOf(slowerSteps),
                flaky);
    }

    public static List<String> detectFlaky(List<RunRecord> history) {
        return detectFlaky(history, "");
    }

    public static List<String> detectFlaky(List<RunRecord> history, String environmentName) {
        if (history == null || history.size() < 2) {
            return List.of();
        }
        String envFilter = environmentName == null ? "" : environmentName.trim().toLowerCase(Locale.ROOT);
        Map<String, String> lastState = new LinkedHashMap<>();
        Map<String, Integer> flips = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (RunRecord run : history) {
            if (run == null) {
                continue;
            }
            String runEnv = run.environmentName() == null ? "" : run.environmentName().trim().toLowerCase(Locale.ROOT);
            if (!envFilter.isEmpty() && !runEnv.equals(envFilter)) {
                continue;
            }
            for (RunStep step : run.steps()) {
                String key = stepKey(step);
                if (key.isBlank()) {
                    continue;
                }
                if (!step.name().isBlank()) {
                    names.putIfAbsent(key, step.name());
                }
                String state = step.state();
                if (!"PASSED".equals(state) && !isFailed(state)) {
                    continue;
                }
                String scopedKey = runEnv + "\u0000" + key;
                String prev = lastState.put(scopedKey, state);
                if (prev != null && !prev.equals(state)) {
                    flips.merge(key, 1, Integer::sum);
                }
            }
        }
        List<String> flaky = new ArrayList<>();
        flips.forEach((key, count) -> {
            if (count >= 1) {
                flaky.add(names.getOrDefault(key, key));
            }
        });
        return List.copyOf(flaky);
    }

    private static Map<String, RunStep> indexSteps(RunRecord run) {
        Map<String, RunStep> map = new LinkedHashMap<>();
        if (run == null) {
            return map;
        }
        for (RunStep step : run.steps()) {
            String key = stepKey(step);
            if (!key.isBlank()) {
                map.putIfAbsent(key, step);
            }
        }
        return map;
    }

    private static String stepKey(RunStep step) {
        if (!step.stepId().isBlank() && step.name().startsWith("[Row ")) {
            int close = step.name().indexOf(']');
            String rowPrefix = close > 0 ? step.name().substring(0, close + 1) : "";
            return rowPrefix + step.stepId();
        }
        if (!step.stepId().isBlank()) {
            return step.stepId();
        }
        return step.name();
    }

    private static boolean isFailed(String state) {
        return "FAILED".equals(state) || "INVALID".equals(state);
    }
}
