package io.github.itech_mm.apiro.ui.page.mocks;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.service.mock.MockServerLog;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MockFilter {

    public enum RuleFilter {
        ALL("All"),
        ENABLED("Enabled"),
        DISABLED("Disabled"),
        ISSUES("Issues");

        private final String label;

        RuleFilter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum LogFilter {
        ALL("All"),
        MATCHED("Matched"),
        UNMATCHED("Miss");

        private final String label;

        LogFilter(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record RuleSummary(int totalRules, int enabledRules, int disabledRules, int issueRules) {
    }

    public record LogSummary(int totalLogs, int matchedLogs, int unmatchedLogs) {
    }

    private MockFilter() {
    }

    public static boolean matchesRuleFilter(MockRule rule, boolean shadowed, RuleFilter filter) {
        if (rule == null) {
            return false;
        }
        RuleFilter effective = filter == null ? RuleFilter.ALL : filter;
        return switch (effective) {
            case ALL -> true;
            case ENABLED -> rule.enabled();
            case DISABLED -> !rule.enabled();
            case ISSUES -> shadowed || rule.drift() != MockRule.Drift.NONE;
        };
    }

    public static RuleSummary summarizeRules(List<MockRule> rules, Set<String> shadowedIds) {
        if (rules == null || rules.isEmpty()) {
            return new RuleSummary(0, 0, 0, 0);
        }
        Set<String> shadowed = shadowedIds == null ? Set.of() : shadowedIds;
        int enabled = 0;
        int disabled = 0;
        int issues = 0;
        for (MockRule rule : rules) {
            if (rule.enabled()) {
                enabled++;
            } else {
                disabled++;
            }
            if (shadowed.contains(rule.id()) || rule.drift() != MockRule.Drift.NONE) {
                issues++;
            }
        }
        return new RuleSummary(rules.size(), enabled, disabled, issues);
    }

    public static List<MockServerLog> filterLogs(List<MockServerLog> logs, LogFilter filter, String query) {
        if (logs == null || logs.isEmpty()) {
            return List.of();
        }
        LogFilter effective = filter == null ? LogFilter.ALL : filter;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return logs.stream()
                .filter(log -> matchesLogFilter(log, effective))
                .filter(log -> needle.isEmpty() || matchesLogQuery(log, needle))
                .toList();
    }

    public static LogSummary summarizeLogs(List<MockServerLog> logs) {
        if (logs == null || logs.isEmpty()) {
            return new LogSummary(0, 0, 0);
        }
        int matched = 0;
        int unmatched = 0;
        for (MockServerLog log : logs) {
            if (log.matched()) {
                matched++;
            } else {
                unmatched++;
            }
        }
        return new LogSummary(logs.size(), matched, unmatched);
    }

    public static HttpMethod parseMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.isBlank()) {
            return HttpMethod.GET;
        }
        try {
            return HttpMethod.valueOf(rawMethod.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return HttpMethod.GET;
        }
    }

    public static String normalizeHitPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "/";
        }
        String trimmed = rawPath.trim();
        int queryIdx = trimmed.indexOf('?');
        String clean = queryIdx >= 0 ? trimmed.substring(0, queryIdx) : trimmed;
        if (clean.isEmpty()) {
            return "/";
        }
        return clean.startsWith("/") ? clean : "/" + clean;
    }

    public static String defaultRuleNameForHit(String rawMethod, String rawPath) {
        HttpMethod method = parseMethod(rawMethod);
        return method.name() + " " + normalizeHitPath(rawPath);
    }

    private static boolean matchesLogFilter(MockServerLog log, LogFilter filter) {
        return switch (filter) {
            case ALL -> true;
            case MATCHED -> log.matched();
            case UNMATCHED -> !log.matched();
        };
    }

    private static boolean matchesLogQuery(MockServerLog log, String needle) {
        String haystack = (log.method() + " " + log.path() + " " + log.ruleName() + " "
                + log.status() + " " + log.failure()).toLowerCase(Locale.ROOT);
        return haystack.contains(needle);
    }
}
