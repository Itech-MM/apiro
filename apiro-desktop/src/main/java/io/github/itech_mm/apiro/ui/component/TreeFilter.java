package io.github.itech_mm.apiro.ui.component;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class TreeFilter {

    public enum ItemType {
        ALL,
        REQUESTS,
        SCENARIOS
    }

    public enum SortMode {
        DEFAULT("Default order"),
        NAME_ASC("Name (A -> Z)"),
        NAME_DESC("Name (Z -> A)"),
        METHOD("HTTP Method");

        private final String label;

        SortMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record Criteria(String query, ItemType type, HttpMethod method, SortMode sort) {

        public Criteria {
            query = query == null ? "" : query.trim();
            type = type == null ? ItemType.ALL : type;
            sort = sort == null ? SortMode.DEFAULT : sort;
        }

        public boolean isFilterActive() {
            return !query.isEmpty() || type != ItemType.ALL || method != null;
        }

        public boolean isSorted() {
            return sort != SortMode.DEFAULT;
        }

        public String normalizedQuery() {
            return query.toLowerCase(Locale.ROOT);
        }
    }


    private TreeFilter() {
    }

    public static List<ProjectItem> filterItems(List<ProjectItem> items, Criteria criteria) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<ProjectItem> ordered = sortItems(items, criteria.sort());
        if (!criteria.isFilterActive()) {
            return ordered;
        }
        String q = criteria.normalizedQuery();
        boolean folderDirectAllowed = criteria.type() == ItemType.ALL && criteria.method() == null;
        List<ProjectItem> matched = new ArrayList<>();
        for (ProjectItem item : ordered) {
            if (item instanceof Folder folder) {
                boolean directMatch = folderDirectAllowed && !q.isEmpty() && contains(folder.name(), q);
                List<ProjectItem> filteredChildren = directMatch
                        ? sortItems(folder.items(), criteria.sort())
                        : filterItems(folder.items(), criteria);
                if (directMatch || !filteredChildren.isEmpty()) {
                    matched.add(folder.withItems(filteredChildren));
                }
            } else if (matchesLeaf(item, criteria, q)) {
                matched.add(item);
            }
        }
        return matched;
    }

    public static boolean matchesProject(Project project, Criteria criteria) {
        if (project == null) {
            return false;
        }
        if (!criteria.isFilterActive()) {
            return true;
        }
        String q = criteria.normalizedQuery();
        boolean rootDirectAllowed = criteria.type() == ItemType.ALL && criteria.method() == null;
        if (rootDirectAllowed && !q.isEmpty() && contains(project.name(), q)) {
            return true;
        }
        return !filterItems(project.items(), criteria).isEmpty();
    }

    public static List<ProjectItem> projectItems(Project project, Criteria criteria) {
        if (project == null) {
            return List.of();
        }
        if (!criteria.isFilterActive()) {
            return sortItems(project.items(), criteria.sort());
        }
        String q = criteria.normalizedQuery();
        boolean rootDirectAllowed = criteria.type() == ItemType.ALL && criteria.method() == null;
        if (rootDirectAllowed && !q.isEmpty() && contains(project.name(), q)) {
            return sortItems(project.items(), criteria.sort());
        }
        return filterItems(project.items(), criteria);
    }

    public static List<ProjectItem> sortItems(List<ProjectItem> items, SortMode sort) {
        if (items == null || items.isEmpty() || sort == null || sort == SortMode.DEFAULT) {
            return items == null ? List.of() : items;
        }
        List<ProjectItem> sorted = new ArrayList<>(items);
        Comparator<ProjectItem> comparator = switch (sort) {
            case DEFAULT -> (a, b) -> 0;
            case NAME_ASC -> foldersFirst().thenComparing(byNameAsc());
            case NAME_DESC -> foldersFirst().thenComparing(byNameDesc());
            case METHOD -> foldersFirst().thenComparing(byMethodThenName());
        };
        sorted.sort(comparator);
        return sorted;
    }

    private static boolean matchesLeaf(ProjectItem item, Criteria criteria, String q) {
        if (item instanceof RequestItem request) {
            if (criteria.type() == ItemType.SCENARIOS) {
                return false;
            }
            if (criteria.method() != null && request.method() != criteria.method()) {
                return false;
            }
            if (q.isEmpty()) {
                return true;
            }
            return contains(request.name(), q)
                    || contains(request.url(), q)
                    || contains(request.method().name(), q)
                    || contains(request.method().shortLabel(), q);
        }
        if (item instanceof ScenarioItem scenario) {
            if (criteria.type() == ItemType.REQUESTS || criteria.method() != null) {
                return false;
            }
            if (q.isEmpty()) {
                return true;
            }
            return contains(scenario.name(), q) || "scenario".contains(q) || "scn".contains(q);
        }
        return false;
    }

    private static boolean contains(String value, String normalizedNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedNeedle);
    }

    private static Comparator<ProjectItem> foldersFirst() {
        return Comparator.comparingInt(item -> item instanceof Folder ? 0 : 1);
    }

    private static Comparator<ProjectItem> byNameAsc() {
        return Comparator
                .comparing((ProjectItem item) -> safeName(item).toLowerCase(Locale.ROOT))
                .thenComparing(TreeFilter::safeName);
    }

    private static Comparator<ProjectItem> byNameDesc() {
        return byNameAsc().reversed();
    }

    private static Comparator<ProjectItem> byMethodThenName() {
        return Comparator
                .comparingInt((ProjectItem item) -> {
                    if (item instanceof Folder) {
                        return -1;
                    }
                    if (item instanceof RequestItem req) {
                        return req.method().ordinal();
                    }
                    return HttpMethod.values().length;
                })
                .thenComparing(byNameAsc());
    }

    private static String safeName(ProjectItem item) {
        return item == null || item.name() == null ? "" : item.name();
    }
}
