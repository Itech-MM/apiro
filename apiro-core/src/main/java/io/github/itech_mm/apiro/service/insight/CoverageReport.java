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
import java.util.Map;
import java.util.Set;

/**
 * Summarises which requests and manifest endpoints are covered by scenarios, assertions, or captures.
 */
public record CoverageReport(
        int totalRequests,
        int coveredRequests,
        int requestsWithAssertions,
        int requestsWithCaptures,
        int uncoveredRequests,
        int manifestEndpointsTotal,
        int manifestEndpointsUncovered,
        List<ItemCoverage> items,
        List<UncoveredEndpoint> missingManifestEndpoints) {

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
        List<RequestItem> requests = new ArrayList<>();
        List<ScenarioItem> scenarios = new ArrayList<>();
        collect(project.items(), requests, scenarios);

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
        int covered = 0;
        int withAssertions = 0;
        int withCaptures = 0;
        for (RequestItem req : requests) {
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

        List<UncoveredEndpoint> missingEndpoints = new ArrayList<>();
        int manifestTotal = 0;
        if (manifestDocument != null && manifestDocument.manifest() != null) {
            for (Endpoint ep : manifestDocument.manifest().getEndpoints()) {
                manifestTotal++;
                String epId = ep.getId() == null ? "" : ep.getId();
                if (!epId.isBlank() && !linkedEndpointIds.contains(epId)) {
                    missingEndpoints.add(new UncoveredEndpoint(
                            epId,
                            ep.getMethod() == null ? "" : ep.getMethod(),
                            ep.getPath() == null ? "" : ep.getPath(),
                            ep.getGroup() == null ? "" : ep.getGroup()));
                }
            }
        }

        return new CoverageReport(
                requests.size(),
                covered,
                withAssertions,
                withCaptures,
                requests.size() - covered,
                manifestTotal,
                missingEndpoints.size(),
                List.copyOf(items),
                List.copyOf(missingEndpoints));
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
