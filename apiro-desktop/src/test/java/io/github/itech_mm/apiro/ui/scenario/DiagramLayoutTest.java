package io.github.itech_mm.apiro.ui.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.BranchRule;
import io.github.itech_mm.apiro.model.Edge;
import io.github.itech_mm.apiro.model.EdgeCondition;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import java.util.List;
import org.junit.jupiter.api.Test;

class DiagramLayoutTest {

    private static final double W = 230;
    private static final double H = 100;
    private static final double G = 80;
    private static final double V = 70;

    @Test
    void columnsFollowTheViewportAndStayInRange() {
        assertEquals(2, DiagramLayout.columns(200, 0.8, 40, W, G, 2, 8));
        assertEquals(3, DiagramLayout.columns(900, 0.8, 40, W, G, 2, 8));
        assertEquals(8, DiagramLayout.columns(9000, 0.8, 40, W, G, 2, 8));
    }

    @Test
    void rowsSnakeBackAndForth() {
        assertEquals(0, DiagramLayout.column(0, 3));
        assertEquals(2, DiagramLayout.column(2, 3));
        assertEquals(2, DiagramLayout.column(3, 3));
        assertEquals(0, DiagramLayout.column(5, 3));
        assertEquals(0, DiagramLayout.column(6, 3));
        assertEquals(-1, DiagramLayout.direction(3, 3));
        assertEquals(1, DiagramLayout.direction(6, 3));
    }

    @Test
    void edgeTurnsOnlyAtTheEndOfARow() {
        assertTrue(DiagramLayout.turns(2, 3));
        assertTrue(DiagramLayout.turns(5, 3));
        assertFalse(DiagramLayout.turns(0, 3));
        assertFalse(DiagramLayout.turns(3, 3));
    }

    @Test
    void positionsFollowTheGrid() {
        assertEquals(0, DiagramLayout.nodeX(0, 3, W, G));
        assertEquals(2 * (W + G), DiagramLayout.nodeX(3, 3, W, G));
        assertEquals(H + V, DiagramLayout.nodeY(3, 3, H, V));
    }

    @Test
    void contentSizeCoversAllRows() {
        assertEquals(3 * W + 2 * G, DiagramLayout.contentWidth(7, 3, W, G));
        assertEquals(2 * W + G, DiagramLayout.contentWidth(2, 3, W, G));
        assertEquals(3 * H + 2 * V, DiagramLayout.contentHeight(7, 3, H, V));
        assertEquals(H, DiagramLayout.contentHeight(0, 3, H, V));
    }

    @Test
    void pointNearAnAnchorPicksThatGap() {
        for (int gap = 0; gap <= 5; gap++) {
            DiagramLayout.Point anchor = DiagramLayout.gapAnchor(gap, 5, 3, W, H, G, V);
            assertEquals(gap, DiagramLayout.nearestGap(anchor.x(), anchor.y(), 5, 3, W, H, G, V));
        }
    }

    @Test
    void emptyChainAlwaysDropsAtZero() {
        assertEquals(0, DiagramLayout.nearestGap(500, 500, 0, 3, W, H, G, V));
    }

    @Test
    void movingForwardShiftsTheTargetByOne() {
        assertEquals(2, DiagramLayout.targetAfterRemoval(0, 3));
        assertEquals(0, DiagramLayout.targetAfterRemoval(2, 0));
        assertEquals(1, DiagramLayout.targetAfterRemoval(1, 1));
    }

    @Test
    void graphLayoutPlacesBranchesInPriorityOrderAndCentersMerges() {
        Step a = new Step("a", "r1", "A", null, null, 0, null, 0, 0);
        Step b = new Step("b", "r2", "B", null, null, 0, null, 0, 0);
        Step c = new Step("c", "r3", "C", null, null, 0, null, 0, 0);
        Step d = new Step("d", "r4", "D", null, null, 0, null, 0, 0);
        ScenarioItem diamond = new ScenarioItem("sc", "Diamond", null, List.of(a, c, b, d),
                List.of(
                        Edge.of("a", "b", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok"),
                        Edge.of("a", "c", EdgeCondition.ELSE, "else"),
                        Edge.of("b", "d"),
                        Edge.of("c", "d")),
                null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(diamond, W, H, G, V);

        DiagramLayout.Point pa = layout.positions().get("a");
        DiagramLayout.Point pb = layout.positions().get("b");
        DiagramLayout.Point pc = layout.positions().get("c");
        DiagramLayout.Point pd = layout.positions().get("d");

        assertEquals(0, pa.x());
        assertEquals(W + G, pb.x());
        assertEquals(W + G, pc.x());
        assertEquals(2 * (W + G), pd.x());
        assertTrue(pb.y() < pc.y());
        assertEquals(pa.y(), pd.y());
    }

    @Test
    void graphLayoutHandlesDisconnectedAndCyclicGraphsSafely() {
        Step a = new Step("a", "r1", "A", null, null, 0, null, 0, 0);
        Step b = new Step("b", "r2", "B", null, null, 0, null, 0, 0);
        Step c = new Step("c", "r3", "C", null, null, 0, null, 0, 0);
        ScenarioItem cyclic = new ScenarioItem("sc", "Cyclic", null, List.of(a, b, c),
                List.of(Edge.of("a", "b"), Edge.of("b", "a")), null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(cyclic, W, H, G, V);

        assertEquals(3, layout.positions().size());
        assertFalse(layout.positions().get("a").equals(layout.positions().get("b")));
        assertFalse(layout.positions().get("a").equals(layout.positions().get("c")));
    }

    @Test
    void panIntoViewSkipsWhenNodeIsAlreadyVisible() {
        assertTrue(DiagramLayout.panIntoView(100, 100, W, H, 40, 40, 1.0, 1000, 700, 0).isEmpty());
    }

    @Test
    void panIntoViewCentersOffscreenNodeAndRespectsRightInset() {
        DiagramLayout.Point target = DiagramLayout.panIntoView(1200, -110, W, H, 40, 40, 1.0, 1200, 700, 440)
                .orElseThrow();
        double usableWidth = 1200 - 440;
        assertEquals(usableWidth / 2.0 - (1200 + W / 2.0), target.x(), 0.01);
        assertEquals(700 / 2.0 - (-110 + H / 2.0), target.y(), 0.01);
        assertTrue(DiagramLayout.panIntoView(0, 0, W, H, 0, 0, 1.0, 0, 700, 0).isEmpty());
    }

    @Test
    void graphLayoutStacksOptionalBypassBranchAboveTargetInSameColumn() {
        Step login = new Step("login", "r1", "login", null, null, 0, null, 0, 0);
        Step search = new Step("search", "r2", "search", null, null, 0, null, 0, 0);
        Step startShift = new Step("startShift", "r3", "startShift", null, null, 0, null, 0, 0);
        Step getSub = new Step("getSub", "r4", "getSubscription", null, null, 0, null, 0, 0);
        Step activePlans = new Step("activePlans", "r5", "activePlans", null, null, 0, null, 0, 0);
        Step transactions = new Step("transactions", "r6", "transactions", null, null, 0, null, 0, 0);
        Step validate = new Step("validate", "r7", "validateSupervisor", null, null, 0, null, 0, 0);
        Step subscribe = new Step("subscribe", "r8", "subscribe", null, null, 0, null, 0, 0);
        ScenarioItem flow = new ScenarioItem("sc", "Bypass", null,
                List.of(login, search, startShift, getSub, activePlans, transactions, validate, subscribe),
                List.of(
                        Edge.of("login", "startShift",
                                EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "start"),
                        Edge.of("login", "search", EdgeCondition.ELSE, "else"),
                        Edge.of("startShift", "search"),
                        Edge.of("search", "getSub"),
                        Edge.of("getSub", "activePlans",
                                EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "expired"),
                        Edge.of("getSub", "transactions", EdgeCondition.ELSE, "else"),
                        Edge.of("activePlans", "validate"),
                        Edge.of("validate", "subscribe")),
                null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(flow, W, H, G, V);

        DiagramLayout.Point pLogin = layout.positions().get("login");
        DiagramLayout.Point pShift = layout.positions().get("startShift");
        DiagramLayout.Point pSearch = layout.positions().get("search");
        DiagramLayout.Point pSub = layout.positions().get("getSub");
        DiagramLayout.Point pPlans = layout.positions().get("activePlans");
        DiagramLayout.Point pTx = layout.positions().get("transactions");
        DiagramLayout.Point pVal = layout.positions().get("validate");
        DiagramLayout.Point pScribe = layout.positions().get("subscribe");
        assertEquals(0, pLogin.x());
        assertEquals(W + G, pShift.x());
        assertEquals(W + G, pSearch.x());
        assertTrue(pShift.y() < pSearch.y());
        assertEquals(2 * (W + G), pSub.x());
        assertEquals(pSearch.y(), pSub.y(), 0.01);
        assertEquals(3 * (W + G), pPlans.x());
        assertEquals(3 * (W + G), pTx.x());
        assertTrue(pPlans.y() < pTx.y());
        assertEquals(pPlans.y(), pVal.y(), 0.01);
        assertEquals(pVal.y(), pScribe.y(), 0.01);
    }

    @Test
    void graphLayoutAlignsParallelBranchesAndStacksOrphansBelow() {
        Step a = new Step("a", "r1", "A", null, null, 0, null, 0, 0);
        Step b = new Step("b", "r2", "B", null, null, 0, null, 0, 0);
        Step c = new Step("c", "r3", "C", null, null, 0, null, 0, 0);
        Step d = new Step("d", "r4", "D", null, null, 0, null, 0, 0);
        Step e = new Step("e", "r5", "E", null, null, 0, null, 0, 0);
        Step orphan = new Step("o", "r6", "Orphan", null, null, 0, null, 0, 0);
        ScenarioItem flow = new ScenarioItem("sc", "Parallel", null, List.of(a, b, c, d, e, orphan),
                List.of(
                        Edge.of("a", "b", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok"),
                        Edge.of("a", "c", EdgeCondition.ELSE, "fail"),
                        Edge.of("b", "d"),
                        Edge.of("c", "e")),
                null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(flow, W, H, G, V);

        assertEquals(layout.positions().get("b").y(), layout.positions().get("d").y(), 0.01);
        assertEquals(layout.positions().get("c").y(), layout.positions().get("e").y(), 0.01);
        assertEquals(0, layout.positions().get("o").x());
        assertTrue(layout.positions().get("o").y() > layout.positions().get("e").y() + H);
    }

    @Test
    void graphLayoutVerticalFlowsTopToBottomAndCentersMerges() {
        Step a = new Step("a", "r1", "A", null, null, 0, null, 0, 0);
        Step b = new Step("b", "r2", "B", null, null, 0, null, 0, 0);
        Step c = new Step("c", "r3", "C", null, null, 0, null, 0, 0);
        Step d = new Step("d", "r4", "D", null, null, 0, null, 0, 0);
        ScenarioItem diamond = new ScenarioItem("sc", "Diamond", null, List.of(a, c, b, d),
                List.of(
                        Edge.of("a", "b", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok"),
                        Edge.of("a", "c", EdgeCondition.ELSE, "else"),
                        Edge.of("b", "d"),
                        Edge.of("c", "d")),
                null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(diamond, W, H, G, V,
                DiagramLayout.FlowMode.VERTICAL, 0);

        DiagramLayout.Point pa = layout.positions().get("a");
        DiagramLayout.Point pb = layout.positions().get("b");
        DiagramLayout.Point pc = layout.positions().get("c");
        DiagramLayout.Point pd = layout.positions().get("d");

        assertEquals(0, pa.y());
        assertEquals(H + V, pb.y());
        assertEquals(H + V, pc.y());
        assertEquals(2 * (H + V), pd.y());
        assertTrue(pb.x() < pc.x());
        assertEquals(pa.x(), pd.x(), 0.01);
    }

    @Test
    void graphLayoutWrapSplitsLongChainIntoBandsAtCleanCuts() {
        Step a = new Step("a", "r1", "A", null, null, 0, null, 0, 0);
        Step b = new Step("b", "r2", "B", null, null, 0, null, 0, 0);
        Step c = new Step("c", "r3", "C", null, null, 0, null, 0, 0);
        Step d = new Step("d", "r4", "D", null, null, 0, null, 0, 0);
        Step e = new Step("e", "r5", "E", null, null, 0, null, 0, 0);
        Step f = new Step("f", "r6", "F", null, null, 0, null, 0, 0);
        ScenarioItem flow = new ScenarioItem("sc", "LongDiamond", null, List.of(a, b, c, d, e, f),
                List.of(
                        Edge.of("a", "b", EdgeCondition.all(BranchRule.status(BranchRule.Operator.EQUALS, "200")), "ok"),
                        Edge.of("a", "c", EdgeCondition.ELSE, "else"),
                        Edge.of("b", "d"),
                        Edge.of("c", "d"),
                        Edge.of("d", "e"),
                        Edge.of("e", "f")),
                null);

        DiagramLayout.GraphLayout layout = DiagramLayout.graphLayout(flow, W, H, G, V,
                DiagramLayout.FlowMode.WRAP, 3);

        DiagramLayout.Point pa = layout.positions().get("a");
        DiagramLayout.Point pd = layout.positions().get("d");
        DiagramLayout.Point pe = layout.positions().get("e");
        DiagramLayout.Point pf = layout.positions().get("f");

        assertEquals(0, pa.x());
        assertEquals(2 * (W + G), pd.x());
        assertEquals(0, pe.x());
        assertEquals(W + G, pf.x());
        assertTrue(pe.y() > pd.y() + H);
        assertEquals(pe.y(), pf.y(), 0.01);
        assertTrue(layout.width() <= 3 * W + 2 * G + 0.01);
    }

    @Test
    void resolveScrollPansHorizontallyAndVerticallyByDefault() {
        DiagramLayout.ScrollAction vertical = DiagramLayout.resolveScroll(0, -40, false, false);
        assertFalse(vertical.zoom());
        assertEquals(0, vertical.dx(), 1e-9);
        assertEquals(-40, vertical.dy(), 1e-9);

        DiagramLayout.ScrollAction diagonal = DiagramLayout.resolveScroll(-18, -24, false, false);
        assertFalse(diagonal.zoom());
        assertEquals(-18, diagonal.dx(), 1e-9);
        assertEquals(-24, diagonal.dy(), 1e-9);
    }

    @Test
    void resolveScrollMapsShiftWheelToHorizontalAndPreservesExistingHorizontalDelta() {
        DiagramLayout.ScrollAction swapped = DiagramLayout.resolveScroll(0, -40, false, true);
        assertFalse(swapped.zoom());
        assertEquals(-40, swapped.dx(), 1e-9);
        assertEquals(0, swapped.dy(), 1e-9);

        DiagramLayout.ScrollAction nativeHorizontal = DiagramLayout.resolveScroll(-30, 0, false, true);
        assertFalse(nativeHorizontal.zoom());
        assertEquals(-30, nativeHorizontal.dx(), 1e-9);
        assertEquals(0, nativeHorizontal.dy(), 1e-9);
    }

    @Test
    void resolveScrollZoomsSmoothlyWithModifierAndClampsExtremeDeltas() {
        DiagramLayout.ScrollAction in = DiagramLayout.resolveScroll(0, 40, true, false);
        DiagramLayout.ScrollAction out = DiagramLayout.resolveScroll(0, -40, true, false);
        DiagramLayout.ScrollAction clamped = DiagramLayout.resolveScroll(0, 1000, true, false);
        DiagramLayout.ScrollAction horizontalZoom = DiagramLayout.resolveScroll(40, 0, true, false);
        DiagramLayout.ScrollAction zero = DiagramLayout.resolveScroll(0, 0, true, false);

        assertTrue(in.zoom());
        assertTrue(in.zoomFactor() > 1.0);
        assertTrue(out.zoomFactor() < 1.0);
        assertEquals(1.0, in.zoomFactor() * out.zoomFactor(), 1e-9);
        assertEquals(Math.pow(1.0025, 240.0), clamped.zoomFactor(), 1e-9);
        assertEquals(in.zoomFactor(), horizontalZoom.zoomFactor(), 1e-9);
        assertEquals(1.0, zero.zoomFactor(), 1e-9);
    }
}
