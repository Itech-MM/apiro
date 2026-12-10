package io.github.itech_mm.apiro.ui.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.ProjectItem;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.ui.component.TreeFilter.Criteria;
import io.github.itech_mm.apiro.ui.component.TreeFilter.ItemType;
import io.github.itech_mm.apiro.ui.component.TreeFilter.SortMode;
import java.util.List;
import org.junit.jupiter.api.Test;

class TreeFilterTest {

    private static Project sampleProject() {
        RequestItem login = RequestItem.of("Login", HttpMethod.POST, "/api/auth/login");
        RequestItem me = RequestItem.of("CurrentUser", HttpMethod.GET, "/api/users/me");
        RequestItem createOrder = RequestItem.of("CreateOrder", HttpMethod.POST, "/api/orders");
        RequestItem deleteOrder = RequestItem.of("DeleteOrder", HttpMethod.DELETE, "/api/orders/1");
        ScenarioItem checkoutFlow = ScenarioItem.of("CheckoutFlow");
        Folder auth = Folder.of("AuthApiController", List.of(login, me));
        Folder orders = Folder.of("OrderController", List.of(createOrder, deleteOrder, checkoutFlow));
        return Project.create("SampleAPI").withItems(List.of(orders, auth));
    }

    @Test
    void filtersByTextAcrossNameUrlMethodAndRetainsAncestors() {
        Project project = sampleProject();
        List<ProjectItem> urlMatched = TreeFilter.projectItems(
                project, new Criteria("/orders/1", ItemType.ALL, null, SortMode.DEFAULT));
        assertEquals(1, urlMatched.size());
        Folder orders = (Folder) urlMatched.get(0);
        assertEquals("OrderController", orders.name());
        assertEquals(1, orders.items().size());
        assertEquals("DeleteOrder", orders.items().get(0).name());
    }

    @Test
    void matchingFolderShowsAllItsChildrenWhenTypeAndMethodAreUnrestricted() {
        Project project = sampleProject();
        List<ProjectItem> matched = TreeFilter.projectItems(
                project, new Criteria("auth", ItemType.ALL, null, SortMode.DEFAULT));
        assertEquals(1, matched.size());
        Folder auth = (Folder) matched.get(0);
        assertEquals(2, auth.items().size());
    }

    @Test
    void filtersByMethodAndItemTypeCleanly() {
        Project project = sampleProject();
        List<ProjectItem> posts = TreeFilter.projectItems(
                project, new Criteria("", ItemType.REQUESTS, HttpMethod.POST, SortMode.DEFAULT));
        assertEquals(2, posts.size());
        Folder orders = (Folder) posts.get(0);
        assertEquals(List.of("CreateOrder"), orders.items().stream().map(ProjectItem::name).toList());

        List<ProjectItem> scenarios = TreeFilter.projectItems(
                project, new Criteria("", ItemType.SCENARIOS, null, SortMode.DEFAULT));
        assertEquals(1, scenarios.size());
        Folder orderScn = (Folder) scenarios.get(0);
        assertEquals(List.of("CheckoutFlow"), orderScn.items().stream().map(ProjectItem::name).toList());
        assertTrue(TreeFilter.matchesProject(project, new Criteria("sample", ItemType.ALL, null, SortMode.DEFAULT)));
        assertFalse(TreeFilter.matchesProject(project, new Criteria("missing", ItemType.ALL, null, SortMode.DEFAULT)));
    }

    @Test
    void sortsFoldersFirstThenItemsByNameOrMethod() {
        RequestItem zGet = RequestItem.of("Zebra", HttpMethod.GET, "");
        RequestItem aPost = RequestItem.of("Alpha", HttpMethod.POST, "");
        Folder bFolder = Folder.of("Beta", List.of());
        Folder aFolder = Folder.of("AlphaFolder", List.of());
        ScenarioItem scn = ScenarioItem.of("Smoke");
        List<ProjectItem> raw = List.of(zGet, bFolder, scn, aPost, aFolder);

        List<String> byName = TreeFilter.sortItems(raw, SortMode.NAME_ASC)
                .stream().map(ProjectItem::name).toList();
        assertEquals(List.of("AlphaFolder", "Beta", "Alpha", "Smoke", "Zebra"), byName);

        List<String> byMethod = TreeFilter.sortItems(raw, SortMode.METHOD)
                .stream().map(ProjectItem::name).toList();
        assertEquals(List.of("AlphaFolder", "Beta", "Zebra", "Alpha", "Smoke"), byMethod);
    }
}
