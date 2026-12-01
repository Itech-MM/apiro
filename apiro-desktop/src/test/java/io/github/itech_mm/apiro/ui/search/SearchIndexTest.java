package io.github.itech_mm.apiro.ui.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Environment;
import io.github.itech_mm.apiro.model.Folder;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ScenarioItem;
import io.github.itech_mm.apiro.model.Step;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Category;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Entry;
import io.github.itech_mm.apiro.ui.search.SearchIndex.Match;
import io.github.itech_mm.apiro.ui.search.SearchIndex.ProjectSource;
import io.github.itech_mm.apiro.ui.search.SearchIndex.ScopeKind;
import java.util.List;
import org.junit.jupiter.api.Test;

class SearchIndexTest {

    private static List<ProjectSource> sampleProjects() {
        RequestItem login = new RequestItem("r-login", "Login", HttpMethod.POST, "${baseUrl}/auth/login",
                List.of(), List.of(), null, null, null);
        RequestItem listUsers = new RequestItem("r-users", "List users", HttpMethod.GET, "${baseUrl}/users",
                List.of(), List.of(), null, null, null);
        Folder authFolder = new Folder("f-auth", "Auth", null, List.of(),
                List.of(Variable.of("tenantId", "acme")), null, List.of(login));
        ScenarioItem checkout = new ScenarioItem("s-flow", "Checkout Flow",
                List.of(Variable.of("cartId", "c-1")),
                List.of(Step.of("r-login", "Sign in")),
                List.of(), null);
        Environment prod = new Environment("e-prod", "Production",
                List.of(Variable.of("baseUrl", "https://api.shop.example"),
                        Variable.secret("apiSecret")));
        Project shop = new Project(null, 0, "p-shop", "Shop API", "Commerce endpoints", null, null,
                List.of(), List.of(Variable.of("globalTag", "v1")), List.of(prod),
                List.of(authFolder, listUsers, checkout));

        RequestItem billingHealth = new RequestItem("r-health", "Billing Health", HttpMethod.GET,
                "https://billing.example/health", List.of(), List.of(), null, null, null);
        Folder invoices = new Folder("f-inv", "Invoices", null, List.of(), List.of(), null, List.of(billingHealth));
        Project billing = new Project(null, 0, "p-billing", "Billing API", "", null, null,
                List.of(), List.of(), List.of(), List.of(invoices));

        return List.of(new ProjectSource(shop, "e-prod"), new ProjectSource(billing, ""));
    }

    @Test
    void searchesAcrossAllOpenProjects() {
        List<Entry> index = SearchIndex.index(sampleProjects());
        List<Match> matches = SearchIndex.search(index, Category.ALL, "Billing", "p-shop", 50);

        assertTrue(matches.stream().anyMatch(m -> m.entry().projectId().equals("p-billing")
                && m.entry().category() == Category.PROJECT));
        assertTrue(matches.stream().anyMatch(m -> m.entry().projectId().equals("p-billing")
                && m.entry().category() == Category.REQUEST && m.entry().title().equals("Billing Health")));
    }

    @Test
    void indexesFoldersScenariosEnvironmentsAndMasksSecrets() {
        List<Entry> index = SearchIndex.index(sampleProjects());

        List<Match> folderHits = SearchIndex.search(index, Category.FOLDER, "Auth", "p-shop", 20);
        assertEquals(1, folderHits.size());
        assertEquals("f-auth", folderHits.get(0).entry().itemId());

        List<Match> scenarioHits = SearchIndex.search(index, Category.SCENARIO, "Sign in", "p-shop", 20);
        assertEquals(1, scenarioHits.size());
        assertEquals("s-flow", scenarioHits.get(0).entry().itemId());

        List<Match> envHits = SearchIndex.search(index, Category.ENVIRONMENT, "Prod", "p-shop", 20);
        assertEquals(1, envHits.size());
        assertEquals("e-prod", envHits.get(0).entry().environmentId());

        List<Match> secretHits = SearchIndex.search(index, Category.VARIABLE, "apiSecret", "p-shop", 20);
        assertEquals(1, secretHits.size());
        assertEquals(ScopeKind.ENVIRONMENT, secretHits.get(0).entry().scopeKind());
        assertFalse(secretHits.get(0).entry().detail().isBlank());
        assertTrue(secretHits.get(0).entry().detail().contains("•"));
    }

    @Test
    void ranksExactAndInitialsMatchesWithTitleHighlightRanges() {
        List<Entry> index = SearchIndex.index(sampleProjects());

        List<Match> initials = SearchIndex.search(index, Category.REQUEST, "lu", "p-shop", 20);
        assertFalse(initials.isEmpty());
        assertEquals("List users", initials.get(0).entry().title());
        assertFalse(initials.get(0).titleRanges().isEmpty());

        List<Match> multiTerm = SearchIndex.search(index, Category.REQUEST, "post auth", "p-shop", 20);
        assertFalse(multiTerm.isEmpty());
        assertEquals("Login", multiTerm.get(0).entry().title());
    }
}
