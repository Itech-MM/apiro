package io.github.itech_mm.apiro.ui.scenario;

import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.service.scenario.ScenarioGraph;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class DiagramLayout {

    enum FlowMode {
        WRAP, HORIZONTAL, VERTICAL
    }

    record Point(double x, double y) {
    }

    record GraphLayout(Map<String, Point> positions, double width, double height) {
    }

    private DiagramLayout() {
    }

    static int columns(double width, double targetZoom, double margin, double nodeWidth, double gap, int min,
            int max) {
        double usable = (width - 2 * margin) / targetZoom;
        int fit = (int) Math.floor((usable + gap) / (nodeWidth + gap));
        return Math.max(min, Math.min(max, fit));
    }

    static int row(int index, int cols) {
        return index / cols;
    }

    static int direction(int index, int cols) {
        return row(index, cols) % 2 == 0 ? 1 : -1;
    }

    static int column(int index, int cols) {
        int offset = index % cols;
        return direction(index, cols) > 0 ? offset : cols - 1 - offset;
    }

    static double nodeX(int index, int cols, double nodeWidth, double gap) {
        return column(index, cols) * (nodeWidth + gap);
    }

    static double nodeY(int index, int cols, double nodeHeight, double rowGap) {
        return row(index, cols) * (nodeHeight + rowGap);
    }

    static boolean turns(int from, int cols) {
        return (from + 1) % cols == 0;
    }

    static double contentWidth(int count, int cols, double nodeWidth, double gap) {
        int used = Math.max(1, Math.min(count, cols));
        return used * nodeWidth + (used - 1) * gap;
    }

    static double contentHeight(int count, int cols, double nodeHeight, double rowGap) {
        int rows = Math.max(1, (count + cols - 1) / cols);
        return rows * nodeHeight + (rows - 1) * rowGap;
    }

    static Point gapAnchor(int gap, int count, int cols, double nodeWidth, double nodeHeight, double gapWidth,
            double rowGap) {
        if (count == 0) {
            return new Point(-gapWidth / 2, nodeHeight / 2);
        }
        boolean after = gap >= count;
        int node = after ? count - 1 : gap;
        int direction = direction(node, cols);
        double x = nodeX(node, cols, nodeWidth, gapWidth);
        double y = nodeY(node, cols, nodeHeight, rowGap) + nodeHeight / 2;
        boolean rightSide = after ? direction > 0 : direction < 0;
        return new Point(rightSide ? x + nodeWidth + gapWidth / 2 : x - gapWidth / 2, y);
    }

    static int nearestGap(double worldX, double worldY, int count, int cols, double nodeWidth, double nodeHeight,
            double gapWidth, double rowGap) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int gap = 0; gap <= count; gap++) {
            Point anchor = gapAnchor(gap, count, cols, nodeWidth, nodeHeight, gapWidth, rowGap);
            double dx = anchor.x() - worldX;
            double dy = anchor.y() - worldY;
            double distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = gap;
            }
        }
        return best;
    }

    static int targetAfterRemoval(int from, int gap) {
        return gap > from ? gap - 1 : gap;
    }

    static Map<String, String> attachedGroundParents(ScenarioItem scenario) {
        if (scenario == null || scenario.edges().isEmpty()) {
            return Map.of();
        }
        Map<String, Step> byId = new HashMap<>();
        for (Step step : scenario.steps()) {
            byId.put(step.id(), step);
        }
        Map<String, Set<String>> parentsByEnd = new LinkedHashMap<>();
        for (Edge edge : scenario.edges()) {
            Step target = byId.get(edge.to());
            Step source = byId.get(edge.from());
            if (target != null && target.isEnd() && source != null && !source.isEnd()) {
                parentsByEnd.computeIfAbsent(edge.to(), k -> new HashSet<>()).add(edge.from());
            }
        }
        Map<String, String> attached = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : parentsByEnd.entrySet()) {
            if (entry.getValue().size() == 1) {
                attached.put(entry.getKey(), entry.getValue().iterator().next());
            }
        }
        return attached;
    }

    static GraphLayout graphLayout(ScenarioItem scenario, double nodeWidth, double nodeHeight, double gapX,
                                   double gapY) {
        return graphLayout(scenario, nodeWidth, nodeHeight, gapX, gapY, FlowMode.HORIZONTAL, 0);
    }

    static GraphLayout graphLayout(ScenarioItem scenario, double nodeWidth, double nodeHeight, double gapX,
                                   double gapY, FlowMode mode, int maxBandColumns) {
        if (scenario == null || scenario.steps().isEmpty()) {
            return new GraphLayout(Map.of(), nodeWidth, nodeHeight);
        }
        FlowMode resolvedMode = mode == null ? FlowMode.HORIZONTAL : mode;
        Map<String, String> attachedGrounds = attachedGroundParents(scenario);
        List<Step> steps = attachedGrounds.isEmpty()
                ? scenario.steps()
                : scenario.steps().stream().filter(s -> !attachedGrounds.containsKey(s.id())).toList();
        if (steps.isEmpty()) {
            return new GraphLayout(Map.of(), nodeWidth, nodeHeight);
        }
        Map<String, Integer> stepOrder = new HashMap<>();
        Set<String> stepIds = new HashSet<>();
        for (int i = 0; i < steps.size(); i++) {
            stepOrder.put(steps.get(i).id(), i);
            stepIds.add(steps.get(i).id());
        }
        List<Edge> rawEdges = scenario.edges().isEmpty() ? linearEdges(steps) : scenario.edges();
        ScenarioGraph.Plan plan = ScenarioGraph.plan(scenario);
        List<Edge> forwardEdges = plan.valid() && !scenario.edges().isEmpty()
                ? validForwardEdges(plan)
                : acyclicForwardEdges(steps, stepIds, rawEdges);

        Map<String, List<Edge>> outgoing = new HashMap<>();
        Map<String, List<Edge>> incoming = new HashMap<>();
        for (Edge edge : forwardEdges) {
            if (stepIds.contains(edge.from()) && stepIds.contains(edge.to()) && !edge.from().equals(edge.to())) {
                outgoing.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
                incoming.computeIfAbsent(edge.to(), k -> new ArrayList<>()).add(edge);
            }
        }

        List<List<String>> components = connectedComponents(steps, outgoing, incoming, stepOrder);
        Map<String, Point> positions = new LinkedHashMap<>();
        double maxWidth = nodeWidth;
        double nextY = 0;
        double componentGap = Math.max(gapY * 1.35, 96.0);

        for (List<String> component : components) {
            GraphLayout part;
            if (resolvedMode == FlowMode.VERTICAL) {
                GraphLayout transposed = layoutComponent(component, outgoing, stepOrder,
                        nodeHeight, nodeWidth, gapY, gapX, 0);
                Map<String, Point> swapped = new LinkedHashMap<>();
                for (Map.Entry<String, Point> entry : transposed.positions().entrySet()) {
                    Point p = entry.getValue();
                    swapped.put(entry.getKey(), new Point(p.y(), p.x()));
                }
                part = new GraphLayout(swapped, transposed.height(), transposed.width());
            } else {
                int bandCols = resolvedMode == FlowMode.WRAP ? maxBandColumns : 0;
                part = layoutComponent(component, outgoing, stepOrder,
                        nodeWidth, nodeHeight, gapX, gapY, bandCols);
            }
            for (Map.Entry<String, Point> entry : part.positions().entrySet()) {
                Point p = entry.getValue();
                positions.put(entry.getKey(), new Point(p.x(), p.y() + nextY));
            }
            maxWidth = Math.max(maxWidth, part.width());
            nextY += part.height() + componentGap;
        }
        double totalHeight = Math.max(nodeHeight, nextY - componentGap);
        return new GraphLayout(Map.copyOf(positions), maxWidth, totalHeight);
    }

    private static List<Edge> linearEdges(List<Step> steps) {
        List<Edge> list = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            list.add(new Edge(steps.get(i - 1).id(), steps.get(i).id()));
        }
        return list;
    }

    private static List<Edge> validForwardEdges(ScenarioGraph.Plan plan) {
        List<Edge> result = new ArrayList<>();
        for (Step step : plan.steps()) {
            for (Edge edge : plan.outgoingOf(step.id())) {
                if (!plan.isLoopEdge(edge)) {
                    result.add(edge);
                }
            }
        }
        return result;
    }

    private static List<Edge> acyclicForwardEdges(List<Step> steps, Set<String> stepIds, List<Edge> edges) {
        Map<String, List<Edge>> adj = new HashMap<>();
        Map<String, Integer> inDegree = new HashMap<>();
        for (Step step : steps) {
            inDegree.put(step.id(), 0);
        }
        for (Edge edge : edges) {
            if (!stepIds.contains(edge.from()) || !stepIds.contains(edge.to())) {
                continue;
            }
            if (edge.from().equals(edge.to()) || edge.isLoopConfigured()) {
                continue;
            }
            adj.computeIfAbsent(edge.from(), k -> new ArrayList<>()).add(edge);
            inDegree.merge(edge.to(), 1, Integer::sum);
        }
        Map<String, Integer> color = new HashMap<>();
        Set<Edge> backEdges = new HashSet<>();
        for (Step step : steps) {
            if (inDegree.get(step.id()) == 0 && color.getOrDefault(step.id(), 0) == 0) {
                markBackEdges(step.id(), adj, color, backEdges);
            }
        }
        for (Step step : steps) {
            if (color.getOrDefault(step.id(), 0) == 0) {
                markBackEdges(step.id(), adj, color, backEdges);
            }
        }
        List<Edge> result = new ArrayList<>();
        for (Edge edge : edges) {
            if (!stepIds.contains(edge.from()) || !stepIds.contains(edge.to())) {
                continue;
            }
            if (edge.from().equals(edge.to()) || edge.isLoopConfigured() || backEdges.contains(edge)) {
                continue;
            }
            result.add(edge);
        }
        return result;
    }

    private static void markBackEdges(String u, Map<String, List<Edge>> adj, Map<String, Integer> color,
                                      Set<Edge> backEdges) {
        color.put(u, 1);
        for (Edge edge : adj.getOrDefault(u, List.of())) {
            int state = color.getOrDefault(edge.to(), 0);
            if (state == 1) {
                backEdges.add(edge);
            } else if (state == 0) {
                markBackEdges(edge.to(), adj, color, backEdges);
            }
        }
        color.put(u, 2);
    }

    private static List<List<String>> connectedComponents(List<Step> steps, Map<String, List<Edge>> outgoing,
                                                          Map<String, List<Edge>> incoming,
                                                          Map<String, Integer> stepOrder) {
        Set<String> visited = new HashSet<>();
        List<List<String>> components = new ArrayList<>();
        for (Step step : steps) {
            if (!visited.add(step.id())) {
                continue;
            }
            List<String> comp = new ArrayList<>();
            ArrayDeque<String> queue = new ArrayDeque<>();
            queue.add(step.id());
            while (!queue.isEmpty()) {
                String u = queue.poll();
                comp.add(u);
                for (Edge e : outgoing.getOrDefault(u, List.of())) {
                    if (visited.add(e.to())) {
                        queue.add(e.to());
                    }
                }
                for (Edge e : incoming.getOrDefault(u, List.of())) {
                    if (visited.add(e.from())) {
                        queue.add(e.from());
                    }
                }
            }
            comp.sort(Comparator.comparingInt(id -> stepOrder.getOrDefault(id, 0)));
            components.add(comp);
        }
        components.sort(Comparator
                .comparingInt((List<String> c) -> -c.size())
                .thenComparingInt(c -> stepOrder.getOrDefault(c.get(0), 0)));
        return components;
    }

    private static GraphLayout layoutComponent(List<String> component, Map<String, List<Edge>> outgoing,
                                               Map<String, Integer> stepOrder,
                                               double nodeWidth, double nodeHeight, double gapX, double gapY,
                                               int maxBandColumns) {
        Set<String> compSet = new HashSet<>(component);
        Set<String> verticalPairs = findBypassVerticalEdges(component, compSet, outgoing);
        Map<String, List<Edge>> rankOut = new HashMap<>();
        for (String id : component) {
            List<Edge> filtered = new ArrayList<>();
            for (Edge edge : outgoing.getOrDefault(id, List.of())) {
                if (compSet.contains(edge.to()) && !verticalPairs.contains(id + "->" + edge.to())) {
                    filtered.add(edge);
                }
            }
            if (!filtered.isEmpty()) {
                rankOut.put(id, filtered);
            }
        }
        Map<String, Integer> rank = longestPathRanks(component, compSet, rankOut);
        verticalPairs.removeIf(pair -> {
            int arrow = pair.indexOf("->");
            String from = pair.substring(0, arrow);
            String to = pair.substring(arrow + 2);
            return !rank.getOrDefault(from, 0).equals(rank.getOrDefault(to, 0));
        });
        int maxCol = 0;
        Map<Integer, List<String>> columns = new LinkedHashMap<>();
        for (String id : component) {
            int col = rank.getOrDefault(id, 0);
            maxCol = Math.max(maxCol, col);
            columns.computeIfAbsent(col, k -> new ArrayList<>()).add(id);
        }

        Map<String, List<String>> vOut = new HashMap<>();
        Map<String, List<String>> vIn = new HashMap<>();
        Set<String> dummies = new HashSet<>();
        Map<String, Integer> priorityMap = new HashMap<>();
        for (String id : component) {
            List<Edge> out = outgoing.getOrDefault(id, List.of());
            for (int i = 0; i < out.size(); i++) {
                String to = out.get(i).to();
                if (compSet.contains(to)) {
                    priorityMap.merge(id + "->" + to, i, Math::min);
                }
            }
        }
        int dummySeq = 0;
        Set<String> seenPairs = new HashSet<>();
        for (String from : component) {
            int fromCol = rank.getOrDefault(from, 0);
            for (Edge edge : outgoing.getOrDefault(from, List.of())) {
                String to = edge.to();
                if (!compSet.contains(to) || verticalPairs.contains(from + "->" + to)) {
                    continue;
                }
                int toCol = rank.getOrDefault(to, 0);
                if (toCol <= fromCol || !seenPairs.add(from + "->" + to)) {
                    continue;
                }
                int prio = priorityMap.getOrDefault(from + "->" + to, Integer.MAX_VALUE);
                if (toCol == fromCol + 1) {
                    vOut.computeIfAbsent(from, k -> new ArrayList<>()).add(to);
                    vIn.computeIfAbsent(to, k -> new ArrayList<>()).add(from);
                } else {
                    String prev = from;
                    for (int c = fromCol + 1; c < toCol; c++) {
                        String dummy = "\u0000d" + (dummySeq++);
                        dummies.add(dummy);
                        columns.computeIfAbsent(c, k -> new ArrayList<>()).add(dummy);
                        priorityMap.put(prev + "->" + dummy, prio);
                        priorityMap.put(dummy + "->" + to, prio);
                        vOut.computeIfAbsent(prev, k -> new ArrayList<>()).add(dummy);
                        vIn.computeIfAbsent(dummy, k -> new ArrayList<>()).add(prev);
                        prev = dummy;
                    }
                    vOut.computeIfAbsent(prev, k -> new ArrayList<>()).add(to);
                    vIn.computeIfAbsent(to, k -> new ArrayList<>()).add(prev);
                }
            }
        }

        Map<String, Double> slot = new HashMap<>();
        for (int col = 0; col <= maxCol; col++) {
            List<String> ids = columns.getOrDefault(col, List.of());
            for (int r = 0; r < ids.size(); r++) {
                slot.put(ids.get(r), (double) r);
            }
        }
        for (int pass = 0; pass < 4; pass++) {
            if (pass % 2 == 0) {
                for (int col = 1; col <= maxCol; col++) {
                    List<String> ids = columns.getOrDefault(col, List.of());
                    if (ids.size() > 1) {
                        sortLayer(ids, vIn, slot, priorityMap, stepOrder, true);
                    }
                    updateSlots(ids, slot);
                }
            } else {
                for (int col = maxCol - 1; col >= 0; col--) {
                    List<String> ids = columns.getOrDefault(col, List.of());
                    if (ids.size() > 1) {
                        sortLayer(ids, vOut, slot, priorityMap, stepOrder, false);
                    }
                    updateSlots(ids, slot);
                }
            }
        }

        double dummyHeight = Math.max(28.0, Math.min(48.0, gapY * 0.45));
        Map<String, Double> centerY = new HashMap<>();
        for (int col = 0; col <= maxCol; col++) {
            List<String> ids = columns.getOrDefault(col, List.of());
            if (ids.isEmpty()) {
                continue;
            }
            double[] heights = layerHeights(ids, dummies, nodeHeight, dummyHeight);
            double[] seps = layerSeparations(ids, dummies, heights, gapY);
            double span = 0;
            for (double sep : seps) {
                span += sep;
            }
            double cur = -span / 2.0;
            centerY.put(ids.get(0), cur);
            for (int i = 1; i < ids.size(); i++) {
                cur += seps[i - 1];
                centerY.put(ids.get(i), cur);
            }
        }

        for (int sweep = 0; sweep < 4; sweep++) {
            if (sweep % 2 == 0) {
                for (int col = 1; col <= maxCol; col++) {
                    alignLayer(columns.getOrDefault(col, List.of()), vIn, centerY, dummies, nodeHeight,
                            dummyHeight, gapY);
                }
            } else {
                for (int col = maxCol - 1; col >= 0; col--) {
                    alignLayer(columns.getOrDefault(col, List.of()), vOut, centerY, dummies, nodeHeight,
                            dummyHeight, gapY);
                }
            }
        }

        if (maxBandColumns > 0 && maxCol + 1 > maxBandColumns) {
            List<int[]> bands = splitBands(maxCol, columns, outgoing, compSet, rank, dummies, maxBandColumns);
            Map<String, Point> positions = new LinkedHashMap<>();
            double maxWidth = nodeWidth;
            double nextBandY = 0;
            double bandGap = Math.max(gapY * 1.35, 144.0);
            for (int[] band : bands) {
                int startCol = band[0];
                int endCol = band[1];
                double bandMinY = Double.POSITIVE_INFINITY;
                double bandMaxY = Double.NEGATIVE_INFINITY;
                for (int col = startCol; col <= endCol; col++) {
                    for (String id : columns.getOrDefault(col, List.of())) {
                        if (!dummies.contains(id)) {
                            double y = centerY.getOrDefault(id, 0.0) - nodeHeight / 2.0;
                            bandMinY = Math.min(bandMinY, y);
                            bandMaxY = Math.max(bandMaxY, y + nodeHeight);
                        }
                    }
                }
                if (bandMinY == Double.POSITIVE_INFINITY) {
                    continue;
                }
                for (int col = startCol; col <= endCol; col++) {
                    double x = (col - startCol) * (nodeWidth + gapX);
                    for (String id : columns.getOrDefault(col, List.of())) {
                        if (!dummies.contains(id)) {
                            double y = centerY.getOrDefault(id, 0.0) - nodeHeight / 2.0 - bandMinY + nextBandY;
                            positions.put(id, new Point(x, y));
                        }
                    }
                }
                double bandWidth = (endCol - startCol + 1) * nodeWidth + (endCol - startCol) * gapX;
                maxWidth = Math.max(maxWidth, bandWidth);
                nextBandY += (bandMaxY - bandMinY) + bandGap;
            }
            double totalHeight = Math.max(nodeHeight, nextBandY - bandGap);
            return new GraphLayout(positions, maxWidth, totalHeight);
        }

        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (String id : component) {
            double y = centerY.getOrDefault(id, 0.0) - nodeHeight / 2.0;
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y + nodeHeight);
        }
        if (minY == Double.POSITIVE_INFINITY) {
            minY = 0;
            maxY = nodeHeight;
        }
        Map<String, Point> positions = new LinkedHashMap<>();
        for (int col = 0; col <= maxCol; col++) {
            double x = col * (nodeWidth + gapX);
            for (String id : columns.getOrDefault(col, List.of())) {
                if (!dummies.contains(id)) {
                    double y = centerY.getOrDefault(id, 0.0) - nodeHeight / 2.0 - minY;
                    positions.put(id, new Point(x, y));
                }
            }
        }
        double totalWidth = Math.max(nodeWidth, (maxCol + 1) * nodeWidth + maxCol * gapX);
        double totalHeight = Math.max(nodeHeight, maxY - minY);
        return new GraphLayout(positions, totalWidth, totalHeight);
    }

    private static List<int[]> splitBands(int maxCol, Map<Integer, List<String>> columns,
                                          Map<String, List<Edge>> outgoing, Set<String> compSet,
                                          Map<String, Integer> rank, Set<String> dummies, int maxBandColumns) {
        List<int[]> bands = new ArrayList<>();
        int start = 0;
        while (start <= maxCol) {
            if (maxCol - start + 1 <= maxBandColumns) {
                bands.add(new int[] {start, maxCol});
                break;
            }
            int hardEnd = start + maxBandColumns - 1;
            int minCut = Math.max(start + 1, hardEnd - 2);
            int bestCut = hardEnd;
            int bestScore = Integer.MAX_VALUE;
            for (int cut = hardEnd; cut >= minCut; cut--) {
                int realInCut = realCount(columns.getOrDefault(cut, List.of()), dummies);
                int realInNext = realCount(columns.getOrDefault(cut + 1, List.of()), dummies);
                int crossings = 0;
                for (Map.Entry<String, List<Edge>> entry : outgoing.entrySet()) {
                    String from = entry.getKey();
                    int fromCol = rank.getOrDefault(from, 0);
                    if (fromCol > cut || !compSet.contains(from)) {
                        continue;
                    }
                    for (Edge edge : entry.getValue()) {
                        String to = edge.to();
                        if (compSet.contains(to) && rank.getOrDefault(to, 0) > cut) {
                            crossings++;
                        }
                    }
                }
                int score = crossings * 10
                        + (realInCut > 1 ? 4 : 0)
                        + (realInNext > 1 ? 4 : 0)
                        + (hardEnd - cut);
                if (score < bestScore) {
                    bestScore = score;
                    bestCut = cut;
                }
            }
            bands.add(new int[] {start, bestCut});
            start = bestCut + 1;
        }
        return bands;
    }

    private static int realCount(List<String> ids, Set<String> dummies) {
        int count = 0;
        for (String id : ids) {
            if (!dummies.contains(id)) {
                count++;
            }
        }
        return count;
    }

    private static Set<String> findBypassVerticalEdges(List<String> component, Set<String> compSet,
                                                       Map<String, List<Edge>> outgoing) {
        Map<String, Set<String>> distinctIn = new HashMap<>();
        Map<String, Set<String>> distinctOut = new HashMap<>();
        Set<String> directPairs = new HashSet<>();
        for (String from : component) {
            for (Edge edge : outgoing.getOrDefault(from, List.of())) {
                String to = edge.to();
                if (!compSet.contains(to) || from.equals(to)) {
                    continue;
                }
                directPairs.add(from + "->" + to);
                distinctOut.computeIfAbsent(from, k -> new HashSet<>()).add(to);
                distinctIn.computeIfAbsent(to, k -> new HashSet<>()).add(from);
            }
        }
        Map<String, List<String>> candidates = new HashMap<>();
        for (String mid : component) {
            Set<String> in = distinctIn.getOrDefault(mid, Set.of());
            Set<String> out = distinctOut.getOrDefault(mid, Set.of());
            if (in.size() != 1 || out.size() != 1) {
                continue;
            }
            String parent = in.iterator().next();
            String child = out.iterator().next();
            if (!parent.equals(child) && directPairs.contains(parent + "->" + child)) {
                candidates.computeIfAbsent(parent + "->" + child, k -> new ArrayList<>()).add(mid + "->" + child);
            }
        }
        Set<String> vertical = new HashSet<>();
        for (List<String> list : candidates.values()) {
            if (list.size() == 1) {
                vertical.add(list.get(0));
            }
        }
        return vertical;
    }

    private static Map<String, Integer> longestPathRanks(List<String> component, Set<String> compSet,
                                                         Map<String, List<Edge>> outgoing) {
        Map<String, Integer> inDegree = new HashMap<>();
        for (String id : component) {
            inDegree.put(id, 0);
        }
        for (String from : component) {
            for (Edge edge : outgoing.getOrDefault(from, List.of())) {
                if (compSet.contains(edge.to())) {
                    inDegree.merge(edge.to(), 1, Integer::sum);
                }
            }
        }
        ArrayDeque<String> ready = new ArrayDeque<>();
        Map<String, Integer> rank = new HashMap<>();
        for (String id : component) {
            if (inDegree.get(id) == 0) {
                ready.add(id);
                rank.put(id, 0);
            }
        }
        while (!ready.isEmpty()) {
            String u = ready.poll();
            int nextRank = rank.getOrDefault(u, 0) + 1;
            for (Edge edge : outgoing.getOrDefault(u, List.of())) {
                String v = edge.to();
                if (!compSet.contains(v)) {
                    continue;
                }
                rank.put(v, Math.max(rank.getOrDefault(v, 0), nextRank));
                if (inDegree.merge(v, -1, Integer::sum) == 0) {
                    ready.add(v);
                }
            }
        }
        for (String id : component) {
            rank.putIfAbsent(id, 0);
        }
        return rank;
    }

    private static void sortLayer(List<String> ids, Map<String, List<String>> neighbors, Map<String, Double> slot,
                                  Map<String, Integer> priorityMap, Map<String, Integer> stepOrder,
                                  boolean useIncomingPriority) {
        Map<String, Double> bary = new HashMap<>();
        Map<String, Integer> prio = new HashMap<>();
        for (String id : ids) {
            bary.put(id, barycenter(id, neighbors, slot));
            int best = Integer.MAX_VALUE;
            if (useIncomingPriority) {
                for (String n : neighbors.getOrDefault(id, List.of())) {
                    best = Math.min(best, priorityMap.getOrDefault(n + "->" + id, Integer.MAX_VALUE));
                }
            }
            prio.put(id, best);
        }
        ids.sort(Comparator
                .comparingDouble((String id) -> bary.getOrDefault(id, 0.0))
                .thenComparingInt(id -> prio.getOrDefault(id, Integer.MAX_VALUE))
                .thenComparingDouble(id -> slot.getOrDefault(id, 0.0))
                .thenComparingInt(id -> stepOrder.getOrDefault(id, Integer.MAX_VALUE)));
    }

    private static void updateSlots(List<String> ids, Map<String, Double> slot) {
        for (int r = 0; r < ids.size(); r++) {
            slot.put(ids.get(r), (double) r);
        }
    }

    private static double barycenter(String id, Map<String, List<String>> neighbors, Map<String, Double> values) {
        List<String> list = neighbors.getOrDefault(id, List.of());
        double sum = 0;
        int count = 0;
        for (String n : list) {
            Double v = values.get(n);
            if (v != null) {
                sum += v;
                count++;
            }
        }
        return count == 0 ? values.getOrDefault(id, 0.0) : sum / count;
    }

    private static double[] layerHeights(List<String> ids, Set<String> dummies, double nodeHeight, double dummyHeight) {
        double[] heights = new double[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            heights[i] = dummies.contains(ids.get(i)) ? dummyHeight : nodeHeight;
        }
        return heights;
    }

    private static double[] layerSeparations(List<String> ids, Set<String> dummies, double[] heights, double gapY) {
        double[] seps = new double[Math.max(0, ids.size() - 1)];
        for (int i = 0; i < seps.length; i++) {
            boolean anyDummy = dummies.contains(ids.get(i)) || dummies.contains(ids.get(i + 1));
            double gap = anyDummy ? Math.max(36.0, gapY * 0.55) : gapY;
            seps[i] = (heights[i] + heights[i + 1]) / 2.0 + gap;
        }
        return seps;
    }

    private static void alignLayer(List<String> ids, Map<String, List<String>> neighbors,
                                   Map<String, Double> centerY, Set<String> dummies,
                                   double nodeHeight, double dummyHeight, double gapY) {
        int n = ids.size();
        if (n == 0) {
            return;
        }
        double[] desired = new double[n];
        for (int i = 0; i < n; i++) {
            desired[i] = barycenter(ids.get(i), neighbors, centerY);
        }
        double[] heights = layerHeights(ids, dummies, nodeHeight, dummyHeight);
        double[] seps = layerSeparations(ids, dummies, heights, gapY);
        double[] offsets = new double[n];
        for (int i = 1; i < n; i++) {
            offsets[i] = offsets[i - 1] + seps[i - 1];
        }
        double[] blockSum = new double[n];
        int[] blockCount = new int[n];
        int top = -1;
        for (int i = 0; i < n; i++) {
            top++;
            blockSum[top] = desired[i] - offsets[i];
            blockCount[top] = 1;
            while (top > 0 && blockSum[top - 1] / blockCount[top - 1] > blockSum[top] / blockCount[top]) {
                blockSum[top - 1] += blockSum[top];
                blockCount[top - 1] += blockCount[top];
                top--;
            }
        }
        int idx = 0;
        for (int b = 0; b <= top; b++) {
            double val = blockSum[b] / blockCount[b];
            for (int k = 0; k < blockCount[b]; k++) {
                centerY.put(ids.get(idx), val + offsets[idx]);
                idx++;
            }
        }
    }

    static Optional<Point> panIntoView(double nodeX, double nodeY, double nodeWidth, double nodeHeight,
            double panX, double panY, double zoom, double viewportWidth, double viewportHeight, double rightInset) {
        if (viewportWidth <= 0 || viewportHeight <= 0 || zoom <= 0) {
            return Optional.empty();
        }
        double usableWidth = viewportWidth - rightInset > 160 ? viewportWidth - rightInset : viewportWidth;
        double left = panX + nodeX * zoom;
        double right = panX + (nodeX + nodeWidth) * zoom;
        double top = panY + nodeY * zoom;
        double bottom = panY + (nodeY + nodeHeight) * zoom;
        double padX = Math.min(48, usableWidth * 0.15);
        double padTop = Math.min(56, viewportHeight * 0.2);
        double padBottom = Math.min(48, viewportHeight * 0.15);
        if (left >= padX && right <= usableWidth - padX && top >= padTop && bottom <= viewportHeight - padBottom) {
            return Optional.empty();
        }
        double targetPanX = usableWidth / 2.0 - (nodeX + nodeWidth / 2.0) * zoom;
        double targetPanY = viewportHeight / 2.0 - (nodeY + nodeHeight / 2.0) * zoom;
        if (Math.abs(targetPanX - panX) < 1 && Math.abs(targetPanY - panY) < 1) {
            return Optional.empty();
        }
        return Optional.of(new Point(targetPanX, targetPanY));
    }

    record ScrollAction(boolean zoom, double dx, double dy, double zoomFactor) {
    }

    static ScrollAction resolveScroll(double deltaX, double deltaY, boolean zoomModifier, boolean shiftDown) {
        if (zoomModifier) {
            double delta = deltaY != 0 ? deltaY : deltaX;
            if (delta == 0) {
                return new ScrollAction(true, 0, 0, 1.0);
            }
            double clamped = Math.max(-240.0, Math.min(240.0, delta));
            return new ScrollAction(true, 0, 0, Math.pow(1.0025, clamped));
        }
        double dx = deltaX;
        double dy = deltaY;
        if (shiftDown && dx == 0 && dy != 0) {
            dx = dy;
            dy = 0;
        }
        return new ScrollAction(false, dx, dy, 1.0);
    }
}
