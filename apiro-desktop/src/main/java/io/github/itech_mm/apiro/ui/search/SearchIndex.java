package io.github.itech_mm.apiro.ui.search;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SearchIndex {

    public enum Category {
        ALL("All"),
        COMMAND("Commands"),
        REQUEST("Requests"),
        SCENARIO("Scenarios"),
        FOLDER("Folders"),
        ENVIRONMENT("Environments"),
        VARIABLE("Variables"),
        PROJECT("Projects");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum ScopeKind {
        PROJECT,
        FOLDER,
        ENVIRONMENT,
        SCENARIO,
        COMMAND
    }

    public record ProjectSource(Project project, String activeEnvironmentId) {
    }

    public record CommandSpec(String id, String badge, String badgeStyle, String title, String detail,
                              String shortcut, String keywords) {
    }

    public record ParsedQuery(Category category, String query, String prefix, boolean prefixed) {
    }

    public record Range(int start, int end) {
    }

    public record Entry(Category category, String projectId, String projectName, String itemId, String environmentId,
                        ScopeKind scopeKind, String badge, String badgeStyle, String title, String detail,
                        String location, String searchText, int order) {
    }

    public record Match(Entry entry, int score, List<Range> titleRanges) {
    }

    private static final String MASKED_SECRET = "••••••";

    private SearchIndex() {
    }

    public static ParsedQuery parseQuery(String rawQuery, Category fallbackCategory) {
        Category base = fallbackCategory == null ? Category.ALL : fallbackCategory;
        String trimmed = rawQuery == null ? "" : rawQuery.trim();
        if (trimmed.startsWith(">")) {
            return new ParsedQuery(Category.COMMAND, trimmed.substring(1).trim(), ">", true);
        }
        if (trimmed.startsWith("@")) {
            return new ParsedQuery(Category.ENVIRONMENT, trimmed.substring(1).trim(), "@", true);
        }
        if (trimmed.startsWith("$")) {
            return new ParsedQuery(Category.VARIABLE, trimmed.substring(1).trim(), "$", true);
        }
        if (trimmed.startsWith("#")) {
            return new ParsedQuery(Category.REQUEST, trimmed.substring(1).trim(), "#", true);
        }
        return new ParsedQuery(base, trimmed, "", false);
    }

    public static String entryKey(Entry entry) {
        if (entry == null) {
            return "";
        }
        return entry.category().name() + "|" + entry.projectId() + "|" + entry.itemId() + "|"
                + entry.environmentId() + "|" + entry.title();
    }

    public static List<Entry> index(List<ProjectSource> sources) {
        return index(sources, List.of());
    }

    public static List<Entry> index(List<ProjectSource> sources, List<CommandSpec> commands) {
        boolean hasSources = sources != null && !sources.isEmpty();
        boolean hasCommands = commands != null && !commands.isEmpty();
        if (!hasSources && !hasCommands) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        int[] order = {0};
        if (hasSources) {
            for (ProjectSource source : sources) {
                if (source == null || source.project() == null) {
                    continue;
                }
                Project project = source.project();
                String projectName = displayName(project);
                entries.add(new Entry(
                        Category.PROJECT,
                        project.id(),
                        projectName,
                        project.id(),
                        "",
                        ScopeKind.PROJECT,
                        "PRJ",
                        "search-badge-project",
                        projectName,
                        projectSummary(project),
                        "Project",
                        (projectName + " " + project.description()).toLowerCase(Locale.ROOT),
                        order[0]++));

                indexVariables(entries, project.id(), projectName, project.id(), "", ScopeKind.PROJECT,
                        projectName + " › Project", project.variables(), order);
                indexItems(entries, project.id(), projectName, "", project.items(), order);
                indexEnvironments(entries, project, projectName,
                        source.activeEnvironmentId() == null ? "" : source.activeEnvironmentId(), order);
            }
        }
        if (hasCommands) {
            indexCommands(entries, commands, order);
        }
        return List.copyOf(entries);
    }

    private static void indexCommands(List<Entry> entries, List<CommandSpec> commands, int[] order) {
        for (CommandSpec spec : commands) {
            if (spec == null || spec.id() == null || spec.id().isBlank() || spec.title() == null || spec.title().isBlank()) {
                continue;
            }
            String badge = spec.badge() == null || spec.badge().isBlank() ? "CMD" : spec.badge();
            String badgeStyle = spec.badgeStyle() == null || spec.badgeStyle().isBlank()
                    ? "search-badge-cmd" : spec.badgeStyle();
            String detail = spec.detail() == null ? "" : spec.detail();
            String shortcut = spec.shortcut() == null ? "" : spec.shortcut();
            String keywords = spec.keywords() == null ? "" : spec.keywords();
            entries.add(new Entry(
                    Category.COMMAND,
                    "",
                    "",
                    spec.id(),
                    "",
                    ScopeKind.COMMAND,
                    badge,
                    badgeStyle,
                    spec.title(),
                    detail,
                    shortcut,
                    ("command " + spec.title() + " " + detail + " " + keywords + " " + shortcut)
                            .toLowerCase(Locale.ROOT),
                    order[0]++));
        }
    }

    public static List<Match> search(List<Entry> entries, Category filter, String query, String activeProjectId,
                                     int limit) {
        return search(entries, filter, query, activeProjectId, List.of(), limit);
    }

    public static List<Match> search(List<Entry> entries, Category filter, String query, String activeProjectId,
                                     List<String> recentKeys, int limit) {
        if (entries == null || entries.isEmpty() || limit <= 0) {
            return List.of();
        }
        ParsedQuery parsed = parseQuery(query, filter);
        Category category = parsed.category();
        String trimmed = parsed.query();
        String activeId = activeProjectId == null ? "" : activeProjectId;
        Map<String, Integer> recentRanks = indexRecentKeys(recentKeys);
        if (trimmed.isEmpty()) {
            return entries.stream()
                    .filter(entry -> category == Category.ALL || entry.category() == category)
                    .sorted(Comparator
                            .<Entry>comparingInt(entry -> recentRank(entry, recentRanks))
                            .thenComparingInt(entry -> isActiveProject(entry, activeId) ? 0 : 1)
                            .thenComparingInt(entry -> categoryRank(entry.category()))
                            .thenComparingInt(Entry::order))
                    .limit(limit)
                    .map(entry -> new Match(entry, 0, List.of()))
                    .toList();
        }

        String[] tokens = trimmed.toLowerCase(Locale.ROOT).split("\\s+");
        List<Match> matches = new ArrayList<>();
        for (Entry entry : entries) {
            if (category != Category.ALL && entry.category() != category) {
                continue;
            }
            Match match = matchEntry(entry, trimmed, tokens, activeId);
            if (match != null) {
                int rank = recentRank(entry, recentRanks);
                if (rank < Integer.MAX_VALUE) {
                    int bonus = Math.max(20, 140 - rank * 15);
                    match = new Match(match.entry(), match.score() + bonus, match.titleRanges());
                }
                matches.add(match);
            }
        }
        matches.sort(Comparator
                .comparingInt(Match::score).reversed()
                .thenComparingInt(match -> isActiveProject(match.entry(), activeId) ? 0 : 1)
                .thenComparingInt(match -> categoryRank(match.entry().category()))
                .thenComparingInt(match -> match.entry().order()));
        return matches.size() > limit ? List.copyOf(matches.subList(0, limit)) : List.copyOf(matches);
    }

    private static Map<String, Integer> indexRecentKeys(List<String> recentKeys) {
        if (recentKeys == null || recentKeys.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> ranks = new HashMap<>();
        int idx = 0;
        for (String key : recentKeys) {
            if (key != null && !key.isBlank()) {
                ranks.putIfAbsent(key, idx++);
            }
        }
        return ranks;
    }

    private static int recentRank(Entry entry, Map<String, Integer> recentRanks) {
        if (recentRanks.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        return recentRanks.getOrDefault(entryKey(entry), Integer.MAX_VALUE);
    }

    private static boolean isActiveProject(Entry entry, String activeId) {
        return !activeId.isEmpty() && entry.projectId().equals(activeId);
    }

    private static void indexItems(List<Entry> entries, String projectId, String projectName, String folderPath,
                                   List<ProjectItem> items, int[] order) {
        for (ProjectItem item : items) {
            if (item instanceof Folder folder) {
                String name = folder.name().isBlank() ? "Untitled folder" : folder.name();
                String nextPath = folderPath.isEmpty() ? name : folderPath + " › " + name;
                String location = folderPath.isEmpty() ? projectName : projectName + " › " + folderPath;
                entries.add(new Entry(
                        Category.FOLDER,
                        projectId,
                        projectName,
                        folder.id(),
                        "",
                        ScopeKind.FOLDER,
                        "FLD",
                        "search-badge-folder",
                        name,
                        folderSummary(folder),
                        location,
                        (name + " " + nextPath + " " + projectName).toLowerCase(Locale.ROOT),
                        order[0]++));
                indexVariables(entries, projectId, projectName, folder.id(), "", ScopeKind.FOLDER,
                        projectName + " › " + nextPath, folder.variables(), order);
                indexItems(entries, projectId, projectName, nextPath, folder.items(), order);
            } else if (item instanceof RequestItem request) {
                String name = request.name().isBlank() ? "Untitled request" : request.name();
                String method = request.method().shortLabel();
                String methodName = request.method().name();
                String url = request.url();
                String location = folderPath.isEmpty() ? projectName : projectName + " › " + folderPath;
                entries.add(new Entry(
                        Category.REQUEST,
                        projectId,
                        projectName,
                        request.id(),
                        "",
                        null,
                        method,
                        "method-" + methodName.toLowerCase(Locale.ROOT),
                        name,
                        url,
                        location,
                        (methodName + " " + method + " " + name + " " + url + " " + location)
                                .toLowerCase(Locale.ROOT),
                        order[0]++));
            } else if (item instanceof ScenarioItem scenario) {
                String name = scenario.name().isBlank() ? "Untitled scenario" : scenario.name();
                String location = folderPath.isEmpty() ? projectName : projectName + " › " + folderPath;
                String stepNames = scenarioStepNames(scenario);
                entries.add(new Entry(
                        Category.SCENARIO,
                        projectId,
                        projectName,
                        scenario.id(),
                        "",
                        ScopeKind.SCENARIO,
                        "SCN",
                        "scenario-text",
                        name,
                        scenarioSummary(scenario),
                        location,
                        ("scenario " + name + " " + stepNames + " " + location).toLowerCase(Locale.ROOT),
                        order[0]++));
                String varScope = folderPath.isEmpty()
                        ? projectName + " › " + name
                        : projectName + " › " + folderPath + " › " + name;
                indexVariables(entries, projectId, projectName, scenario.id(), "", ScopeKind.SCENARIO,
                        varScope, scenario.variables(), order);
            }
        }
    }

    private static void indexEnvironments(List<Entry> entries, Project project, String projectName,
                                          String activeEnvironmentId, int[] order) {
        for (Environment environment : project.environments()) {
            String name = environment.name().isBlank() ? "Untitled environment" : environment.name();
            boolean active = environment.id().equals(activeEnvironmentId);
            String varKeys = environment.variables().stream()
                    .map(Variable::key)
                    .filter(key -> !key.isBlank())
                    .reduce((a, b) -> a + " " + b)
                    .orElse("");
            String count = countLabel(environment.variables().size(), "variable", "variables");
            String detail = active ? "Active · " + count : count;
            entries.add(new Entry(
                    Category.ENVIRONMENT,
                    project.id(),
                    projectName,
                    environment.id(),
                    environment.id(),
                    ScopeKind.ENVIRONMENT,
                    "ENV",
                    "search-badge-env",
                    name,
                    detail,
                    projectName,
                    ("environment " + name + " " + varKeys + " " + projectName).toLowerCase(Locale.ROOT),
                    order[0]++));
            indexVariables(entries, project.id(), projectName, "", environment.id(), ScopeKind.ENVIRONMENT,
                    projectName + " › " + name, environment.variables(), order);
        }
    }

    private static void indexVariables(List<Entry> entries, String projectId, String projectName, String itemId,
                                       String environmentId, ScopeKind scopeKind, String location,
                                       List<Variable> variables, int[] order) {
        if (variables == null || variables.isEmpty()) {
            return;
        }
        for (Variable variable : variables) {
            if (variable.key().isBlank()) {
                continue;
            }
            String preview = variablePreview(variable);
            String searchableValue = variable.secret() ? "" : variable.value();
            entries.add(new Entry(
                    Category.VARIABLE,
                    projectId,
                    projectName,
                    itemId,
                    environmentId,
                    scopeKind,
                    "VAR",
                    "search-badge-var",
                    variable.key(),
                    preview,
                    location,
                    ("variable " + variable.key() + " " + searchableValue + " " + location).toLowerCase(Locale.ROOT),
                    order[0]++));
        }
    }

    private static Match matchEntry(Entry entry, String rawQuery, String[] tokens, String activeProjectId) {
        String title = entry.title();
        String titleLower = title.toLowerCase(Locale.ROOT);
        String detailLower = entry.detail().toLowerCase(Locale.ROOT);
        String locationLower = entry.location().toLowerCase(Locale.ROOT);
        String badgeLower = entry.badge().toLowerCase(Locale.ROOT);
        String haystack = (titleLower + " " + badgeLower + " " + detailLower + " " + locationLower + " "
                + entry.searchText()).toLowerCase(Locale.ROOT);

        List<Range> ranges = new ArrayList<>();
        int bestTitleScore = 0;

        if (tokens.length == 1) {
            String token = tokens[0];
            if (titleLower.equals(token)) {
                bestTitleScore = 10000;
                ranges.add(new Range(0, title.length()));
            } else if (titleLower.startsWith(token)) {
                bestTitleScore = 8200 - (title.length() - token.length());
                ranges.add(new Range(0, token.length()));
            } else {
                List<Range> wordRanges = matchWordOrCamel(title, rawQuery.trim());
                if (!wordRanges.isEmpty()) {
                    bestTitleScore = 6800 - title.length();
                    ranges.addAll(wordRanges);
                } else {
                    int idx = titleLower.indexOf(token);
                    if (idx >= 0) {
                        bestTitleScore = 5600 - idx * 8 - title.length();
                        ranges.add(new Range(idx, idx + token.length()));
                    } else {
                        List<Range> fuzzy = matchSubsequence(titleLower, token);
                        if (!fuzzy.isEmpty()) {
                            bestTitleScore = 4000 - spanPenalty(fuzzy) - title.length();
                            ranges.addAll(fuzzy);
                        }
                    }
                }
            }
            if (bestTitleScore == 0) {
                int detailScore = secondaryScore(badgeLower, detailLower, locationLower, entry.searchText(), token);
                if (detailScore == 0) {
                    return null;
                }
                bestTitleScore = detailScore;
            }
        } else {
            int sum = 0;
            for (String token : tokens) {
                if (token.isEmpty()) {
                    continue;
                }
                int idx = titleLower.indexOf(token);
                if (idx >= 0) {
                    sum += idx == 0 ? 3200 : 2400 - idx * 4;
                    ranges.add(new Range(idx, idx + token.length()));
                } else if (haystack.contains(token)) {
                    sum += 900;
                } else {
                    List<Range> fuzzy = matchSubsequence(titleLower, token);
                    if (!fuzzy.isEmpty()) {
                        sum += 1200;
                        ranges.addAll(fuzzy);
                    } else {
                        return null;
                    }
                }
            }
            bestTitleScore = sum;
        }

        int score = bestTitleScore + (isActiveProject(entry, activeProjectId) ? 200 : 0);
        return new Match(entry, score, mergeRanges(ranges));
    }

    private static int secondaryScore(String badgeLower, String detailLower, String locationLower,
                                      String searchText, String token) {
        if (badgeLower.equals(token)) {
            return 2800;
        }
        int detailIdx = detailLower.indexOf(token);
        if (detailIdx >= 0) {
            return 2500 - Math.min(400, detailIdx * 4);
        }
        int locIdx = locationLower.indexOf(token);
        if (locIdx >= 0) {
            return 1900 - Math.min(300, locIdx * 3);
        }
        return searchText.contains(token) ? 1400 : 0;
    }

    private static List<Range> matchWordOrCamel(String title, String query) {
        if (query.isEmpty() || title.isEmpty()) {
            return List.of();
        }
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                continue;
            }
            if (i == 0 || !Character.isLetterOrDigit(title.charAt(i - 1))
                    || (Character.isUpperCase(c) && Character.isLowerCase(title.charAt(i - 1)))) {
                starts.add(i);
            }
        }
        String qLower = query.toLowerCase(Locale.ROOT);
        String tLower = title.toLowerCase(Locale.ROOT);
        for (int startIdx = 0; startIdx < starts.size(); startIdx++) {
            List<Range> matched = matchFromAnchor(tLower, starts, startIdx, qLower);
            if (!matched.isEmpty()) {
                return matched;
            }
        }
        return List.of();
    }

    private static List<Range> matchFromAnchor(String titleLower, List<Integer> starts, int anchorIndex,
                                               String queryLower) {
        int ti = starts.get(anchorIndex);
        int qi = 0;
        int nextAnchor = anchorIndex + 1;
        List<Range> ranges = new ArrayList<>();
        while (qi < queryLower.length() && ti < titleLower.length()) {
            char qc = queryLower.charAt(qi);
            if (titleLower.charAt(ti) == qc) {
                ranges.add(new Range(ti, ti + 1));
                ti++;
                qi++;
            } else {
                boolean jumped = false;
                while (nextAnchor < starts.size()) {
                    int candidate = starts.get(nextAnchor++);
                    if (candidate >= ti && titleLower.charAt(candidate) == qc) {
                        ranges.add(new Range(candidate, candidate + 1));
                        ti = candidate + 1;
                        qi++;
                        jumped = true;
                        break;
                    }
                }
                if (!jumped) {
                    return List.of();
                }
            }
        }
        return qi == queryLower.length() ? ranges : List.of();
    }

    private static List<Range> matchSubsequence(String textLower, String token) {
        if (token.isEmpty()) {
            return List.of();
        }
        List<Range> ranges = new ArrayList<>();
        int ti = 0;
        for (int qi = 0; qi < token.length(); qi++) {
            int found = textLower.indexOf(token.charAt(qi), ti);
            if (found < 0) {
                return List.of();
            }
            ranges.add(new Range(found, found + 1));
            ti = found + 1;
        }
        return ranges;
    }

    private static int spanPenalty(List<Range> ranges) {
        if (ranges.size() <= 1) {
            return 0;
        }
        int span = ranges.get(ranges.size() - 1).end() - ranges.get(0).start();
        return Math.min(1200, span * 25);
    }

    private static List<Range> mergeRanges(List<Range> raw) {
        if (raw.isEmpty()) {
            return List.of();
        }
        List<Range> sorted = new ArrayList<>(raw);
        sorted.sort(Comparator.comparingInt(Range::start).thenComparingInt(Range::end));
        List<Range> merged = new ArrayList<>();
        Range current = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            Range next = sorted.get(i);
            if (next.start() <= current.end()) {
                current = new Range(current.start(), Math.max(current.end(), next.end()));
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);
        return List.copyOf(merged);
    }

    private static int categoryRank(Category category) {
        return switch (category) {
            case REQUEST -> 0;
            case SCENARIO -> 1;
            case FOLDER -> 2;
            case ENVIRONMENT -> 3;
            case VARIABLE -> 4;
            case PROJECT -> 5;
            case COMMAND -> 6;
            case ALL -> 7;
        };
    }

    private static String displayName(Project project) {
        return project.name().isBlank() ? "Untitled project" : project.name();
    }

    private static String projectSummary(Project project) {
        int requests = countRequests(project.items());
        int scenarios = countScenarios(project.items());
        return countLabel(requests, "request", "requests") + " · "
                + countLabel(scenarios, "scenario", "scenarios") + " · "
                + countLabel(project.environments().size(), "env", "envs");
    }

    private static int countRequests(List<ProjectItem> items) {
        int count = 0;
        for (ProjectItem item : items) {
            if (item instanceof RequestItem) {
                count++;
            } else if (item instanceof Folder folder) {
                count += countRequests(folder.items());
            }
        }
        return count;
    }

    private static int countScenarios(List<ProjectItem> items) {
        int count = 0;
        for (ProjectItem item : items) {
            if (item instanceof ScenarioItem) {
                count++;
            } else if (item instanceof Folder folder) {
                count += countScenarios(folder.items());
            }
        }
        return count;
    }

    private static String folderSummary(Folder folder) {
        return countLabel(folder.items().size(), "item", "items");
    }

    private static String scenarioSummary(ScenarioItem scenario) {
        String base = countLabel(scenario.steps().size(), "step", "steps");
        if (scenario.dataset() != null && scenario.dataset().isConfigured()) {
            return base + " · CSV dataset";
        }
        return base;
    }

    private static String scenarioStepNames(ScenarioItem scenario) {
        StringBuilder sb = new StringBuilder();
        for (Step step : scenario.steps()) {
            if (!step.name().isBlank()) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(step.name());
            }
        }
        return sb.toString();
    }

    private static String variablePreview(Variable variable) {
        String raw = variable.secret() ? MASKED_SECRET : variable.value();
        String compact = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (compact.length() > 48) {
            compact = compact.substring(0, 45) + "...";
        }
        return variable.enabled() ? compact : (compact.isEmpty() ? "(disabled)" : compact + " (disabled)");
    }

    private static String countLabel(int count, String singular, String plural) {
        return count + " " + (count == 1 ? singular : plural);
    }
}
