package io.github.itech_mm.apiro.service.scenario;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_mm.apiro.model.Variable;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CsvDataTest {

    @Test
    void parsesQuotedCommasBomAndCrlf() {
        String csv = "\uFEFFname,note,expected\r\n"
                + "alice,\"hello, \"\"world\"\"\",200\r\n"
                + "bob,plain,404\r\n";

        CsvData.Table table = CsvData.parse(csv, ",", true);

        assertEquals(List.of("name", "note", "expected"), table.columns());
        assertEquals(2, table.rows().size());
        assertEquals("alice", table.rows().get(0).get("name"));
        assertEquals("hello, \"world\"", table.rows().get(0).get("note"));
        assertEquals("404", table.rows().get(1).get("expected"));
    }

    @Test
    void supportsHeaderlessAndSemicolonDelimitedTables() {
        String csv = "u1;p1\nu2;p2\nu3;p3";

        CsvData.Table full = CsvData.parse(csv, ";", false);
        CsvData.Table sliced = CsvData.slice(full, 2, 3);

        assertEquals(List.of("col1", "col2"), full.columns());
        assertEquals(2, sliced.rows().size());
        assertEquals("u2", sliced.rows().get(0).get("col1"));
        assertEquals("u3", sliced.rows().get(1).get("col1"));
    }

    @Test
    void buildsRowVariablesIncludingMetadata() {
        List<Variable> vars = CsvData.rowVariables(1, 5, Map.of("user", "bob"));

        assertTrue(vars.contains(Variable.of("user", "bob")));
        assertTrue(vars.contains(Variable.of("_row", "2")));
        assertTrue(vars.contains(Variable.of("_index", "1")));
        assertTrue(vars.contains(Variable.of("_total", "5")));
    }
}
