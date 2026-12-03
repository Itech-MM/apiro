package io.github.itech_mm.apiro.service.compute;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.ComputedVariable;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.Project;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.Variable;
import io.github.itech_mm.apiro.repository.ProjectJson;
import io.github.itech_mm.apiro.service.http.RequestPreparer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ComputedVariablesTest {

    private static Project project(String body, List<KeyValue> headers, ComputedVariable... rows) {
        RequestItem request = new RequestItem("r", "r", HttpMethod.POST, "http://api.test/v1/pay?a=1", null, headers,
                null, RequestBody.of(BodyType.JSON, body), null, null, null, List.of(rows));
        return new Project(null, 0, null, "p", null, null, null, null, List.of(Variable.of("secret", "key")), null,
                List.of(request));
    }

    private static ComputedVariable row(String name, String function, Map<String, String> inputs) {
        return ComputedVariable.of(name, function, inputs);
    }

    private static String header(RequestPreparer.PreparedRequest prepared, String name) {
        return prepared.headers().stream().filter(h -> h.key().equals(name)).findFirst().orElseThrow().value();
    }

    @Test
    void sharesOneGeneratedValueBetweenHeaderAndBody() {
        Project project = project("{\"id\":\"${id}\"}", List.of(KeyValue.of("X-Id", "${id}")),
                row("id", "uuid", Map.of()));
        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, "", "r");
        assertEquals("{\"id\":\"" + header(prepared, "X-Id") + "\"}", prepared.body().text());
        assertTrue(prepared.unresolved().isEmpty());
    }

    @Test
    void signsTheResolvedBodyRegardlessOfRowOrder() {
        Project project = project("{\"n\":\"${nonce}\"}", List.of(KeyValue.of("X-Sig", "${sig}")),
                row("sig", "hmac", Map.of("value", "${payload}", "key", "${secret}")),
                row("payload", "template", Map.of("value", "${request.method} ${request.path} ${request.body}")),
                row("nonce", "template", Map.of("value", "abc")));
        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, "", "r");
        Map<String, String> values = RequestPreparer.computedValues(project, "", "r");
        assertEquals("POST /v1/pay {\"n\":\"abc\"}", values.get("payload"));
        assertEquals(values.get("sig"), header(prepared, "X-Sig"));
        assertEquals(64, values.get("sig").length());
    }

    @Test
    void matchesAKnownHmac() {
        Project project = project("{}", null, row("sig", "hmac",
                Map.of("value", "The quick brown fox jumps over the lazy dog", "key", "${secret}")));
        assertEquals("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8",
                RequestPreparer.computedValues(project, "", "r").get("sig"));
    }

    @Test
    void reportsCircularReferences() {
        Project project = project("{\"s\":\"${sig}\"}", null,
                row("sig", "hash", Map.of("value", "${request.body}")));
        ComputationException error = assertThrows(ComputationException.class,
                () -> RequestPreparer.prepare(project, "", "r"));
        assertTrue(error.getMessage().contains("circular"));
    }

    @Test
    void reportsMissingInputsAsUnresolved() {
        Project project = project("{}", null, row("sig", "hash", Map.of("value", "${nothing}")));
        assertEquals(List.of("nothing"), RequestPreparer.prepare(project, "", "r").unresolved());
    }

    @Test
    void suppliedLiteralValuesWinOverRows() {
        Project project = project("${id}", null, row("id", "uuid", Map.of()));
        RequestPreparer.PreparedRequest prepared = RequestPreparer.prepare(project, "", "r", List.of(),
                List.of(Variable.of("id", "fixed")));
        assertEquals("fixed", prepared.body().text());
    }

    @Test
    void doesNotExpandGeneratedText() {
        Project project = project("${a}", null,
                row("a", "base64Decode", Map.of("value", "JHtzZWNyZXR9")));
        assertEquals("${secret}", RequestPreparer.prepare(project, "", "r").body().text());
    }

    @Test
    void buildsDataValues() {
        Project project = project("{}", null,
                row("sorted", "jsonSort", Map.of("json", "{\"b\":1,\"a\":null}")),
                row("params", "sortedParams", Map.of("source", "b=2&a=1&c=", "empty", "skip")));
        Map<String, String> values = RequestPreparer.computedValues(project, "", "r");
        assertEquals("{\"a\":null,\"b\":1}", values.get("sorted"));
        assertEquals("a=1&b=2", values.get("params"));
    }

    @Test
    void everyFunctionIsDescribed() {
        FunctionRegistry.builtIn().descriptors().forEach(d -> assertNotNull(d.label()));
    }

    @Test
    void keepsRowsAcrossSaveAndLoad() {
        Project project = project("{}", null, row("id", "uuid", Map.of("format", "plain")));
        Project loaded = ProjectJson.fromJson(ProjectJson.toJson(project));
        RequestItem request = (RequestItem) loaded.items().get(0);
        assertEquals(List.of(row("id", "uuid", Map.of("format", "plain"))), request.computed());
        assertEquals(Project.COMPUTED_VERSION, loaded.version());
    }
}
