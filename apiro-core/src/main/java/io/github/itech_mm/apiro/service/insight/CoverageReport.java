package io.github.itech_mm.apiro.service.insight;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.manifest.ManifestDocument;
import io.github.itech_mm.apiro.spec.Endpoint;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public record CoverageReport(
        int totalRequests,
        int coveredRequests,
        int requestsWithAssertions,
        int requestsWithCaptures,
        int uncoveredRequests,
        int manifestEndpointsTotal,
        int manifestEndpointsUncovered,
        boolean manifestLoaded,
        int linkedManifestEndpoints,
        int excludedRequests,
        List<ItemCoverage> items,
        List<UncoveredEndpoint> missingManifestEndpoints) {

    private static final List<String> DOC_ROUTE_MARKERS = List.of(
            "/v3/api-docs",
            "/v2/api-docs",
            "/api-docs",
            "/swagger-ui",
            "/swagger-resources",
            "/openapi.json",
            "/openapi.yaml",
            "/openapi.yml",
            "/openapi");

    public CoverageReport(
            int totalRequests,
            int coveredRequests,
            int requestsWithAssertions,
            int requestsWithCaptures,
            int uncoveredRequests,
            int manifestEndpointsTotal,
            int manifestEndpointsUncovered,
            List<ItemCoverage> items,
            List<UncoveredEndpoint> missingManifestEndpoints) {
        this(totalRequests, coveredRequests, requestsWithAssertions, requestsWithCaptures, uncoveredRequests,
                manifestEndpointsTotal, manifestEndpointsUncovered, manifestEndpointsTotal > 0, 0, 0,
                items, missingManifestEndpoints);
    }

    public record ItemCoverage(
            String requestId,
            String name,
            String method,
            String url,
            String manifestEndpointId,
            int scenarioCount,
            int assertionCount,
            int captureCount) {
        public boolean covered() {
            return scenarioCount > 0;
        }
    }

    public record UncoveredEndpoint(String endpointId, String method, String path, String group) {
    }

    public static CoverageReport analyze(Project project, ManifestDocument manifestDocument) {
        return analyze(project, manifestDocument, false, List.of());
    }

    public static CoverageReport analyze(Project project, ManifestDocument manifestDocument,
                                         boolean excludeDocRoutes, List<String> excludePatterns) {
        List<RequestItem> requests = new ArrayList<>();
        List<ScenarioItem> scenarios = new ArrayList<>();
        collect(project.items(), requests, scenarios);

        List<String> normalizedPatterns = normalizePatterns(excludePatterns);

        Map<String, Set<String>> scenarioRefs = new HashMap<>();
        Map<String, Integer> assertionCounts = new HashMap<>();
        Map<String, Integer> captureCounts = new HashMap<>();

        for (ScenarioItem scenario : scenarios) {
            for (Step step : scenario.steps()) {
                String reqId = step.requestId();
                if (reqId == null || reqId.isBlank()) {
                    continue;
                }
                scenarioRefs.computeIfAbsent(reqId, k -> new HashSet<>()).add(scenario.id());
                assertionCounts.merge(reqId, step.assertions().size(), Integer::sum);
                captureCounts.merge(reqId, step.extractors().size(), Integer::sum);
            }
        }

        List<ItemCoverage> items = new ArrayList<>();
        Set<String> linkedEndpointIds = new HashSet<>();
        int included = 0;
        int excluded = 0;
        int covered = 0;
        int withAssertions = 0;
        int withCaptures = 0;
        for (RequestItem req : requests) {
            if (shouldExclude(req.url(), excludeDocRoutes, normalizedPatterns)) {
                excluded++;
                continue;
            }
            included++;
            if (req.manifestEndpointId() != null && !req.manifestEndpointId().isBlank()) {
                linkedEndpointIds.add(req.manifestEndpointId());
            }
            int sCount = scenarioRefs.getOrDefault(req.id(), Set.of()).size();
            int aCount = assertionCounts.getOrDefault(req.id(), 0);
            int cCount = captureCounts.getOrDefault(req.id(), 0) + req.captures().size();
            if (sCount > 0) {
                covered++;
            }
            if (aCount > 0) {
                withAssertions++;
            }
            if (cCount > 0) {
                withCaptures++;
            }
            items.add(new ItemCoverage(
                    req.id(), req.name(), req.method().name(), req.url(),
                    req.manifestEndpointId() == null ? "" : req.manifestEndpointId(),
                    sCount, aCount, cCount));
        }

        boolean manifestLoaded = manifestDocument != null && manifestDocument.manifest() != null;
        List<UncoveredEndpoint> missingEndpoints = new ArrayList<>();
        int manifestTotal = 0;
        if (manifestLoaded) {
            for (Endpoint ep : manifestDocument.manifest().getEndpoints()) {
                String epPath = ep.getPath() == null ? "" : ep.getPath();
                if (shouldExclude(epPath, excludeDocRoutes, normalizedPatterns)) {
                    continue;
                }
                manifestTotal++;
                String epId = ep.getId() == null ? "" : ep.getId();
                if (!epId.isBlank() && !linkedEndpointIds.contains(epId)) {
                    missingEndpoints.add(new UncoveredEndpoint(
                            epId,
                            ep.getMethod() == null ? "" : ep.getMethod(),
                            epPath,
                            ep.getGroup() == null ? "" : ep.getGroup()));
                }
            }
        }

        return new CoverageReport(
                included,
                covered,
                withAssertions,
                withCaptures,
                included - covered,
                manifestTotal,
                missingEndpoints.size(),
                manifestLoaded,
                linkedEndpointIds.size(),
                excluded,
                List.copyOf(items),
                List.copyOf(missingEndpoints));
    }

    public static boolean isDocRoute(String urlOrPath) {
        if (urlOrPath == null || urlOrPath.isBlank()) {
            return false;
        }
        String lower = extractPath(urlOrPath).toLowerCase(Locale.ROOT);
        for (String marker : DOC_ROUTE_MARKERS) {
            int idx = lower.indexOf(marker);
            if (idx >= 0) {
                int end = idx + marker.length();
                if (end == lower.length() || lower.charAt(end) == '/' || lower.charAt(end) == '?') {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean shouldExclude(String urlOrPath, boolean excludeDocRoutes, List<String> patterns) {
        if (excludeDocRoutes && isDocRoute(urlOrPath)) {
            return true;
        }
        if (patterns.isEmpty() || urlOrPath == null || urlOrPath.isBlank()) {
            return false;
        }
        String lowerPath = extractPath(urlOrPath).toLowerCase(Locale.ROOT);
        String lowerRaw = urlOrPath.toLowerCase(Locale.ROOT);
        for (String pattern : patterns) {
            if (lowerPath.contains(pattern) || lowerRaw.contains(pattern)) {
                return true;
            }
        }
        return false;
    }

    private static String extractPath(String urlOrPath) {
        String text = urlOrPath.trim();
        int q = text.indexOf('?');
        if (q >= 0) {
            text = text.substring(0, q);
        }
        int hash = text.indexOf('#');
        if (hash >= 0) {
            text = text.substring(0, hash);
        }
        int scheme = text.indexOf("://");
        if (scheme >= 0) {
            int slash = text.indexOf('/', scheme + 3);
            return slash < 0 ? "/" : text.substring(slash);
        }
        if (text.startsWith("${")) {
            int close = text.indexOf('}');
            if (close > 0) {
                text = text.substring(close + 1);
            }
        }
        return text.startsWith("/") ? text : "/" + text;
    }

    private static List<String> normalizePatterns(List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String pattern : patterns) {
            if (pattern != null) {
                String trimmed = pattern.trim().toLowerCase(Locale.ROOT);
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                }
            }
        }
        return List.copyOf(out);
    }

    private static void collect(List<ProjectItem> items, List<RequestItem> requests, List<ScenarioItem> scenarios) {
        for (ProjectItem item : items) {
            if (item instanceof RequestItem req) {
                requests.add(req);
            } else if (item instanceof ScenarioItem scenario) {
                scenarios.add(scenario);
            } else if (item instanceof Folder folder) {
                collect(folder.items(), requests, scenarios);
            }
        }
    }
}
