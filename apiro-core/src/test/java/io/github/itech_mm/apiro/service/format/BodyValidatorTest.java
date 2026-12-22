package io.github.itech_mm.apiro.service.format;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BodyValidatorTest {

    @Test
    void acceptsValidJsonIncludingTemplateVariables() {
        assertTrue(BodyValidator.validate("json", "").isEmpty());
        assertTrue(BodyValidator.validate("json", "   ").isEmpty());
        assertTrue(BodyValidator.validate("json", "{\"name\":\"alice\",\"count\":42,\"ok\":true,\"n\":null}").isEmpty());
        assertTrue(BodyValidator.validate("json", "{\"token\":\"${apiToken}\",\"id\":${userId}}").isEmpty());
        assertTrue(BodyValidator.validate("json", "[1, -2.5e+10, \"hi\\n\", {}, []]").isEmpty());
    }

    @Test
    void reportsCommonJsonSyntaxErrors() {
        assertFalse(BodyValidator.validate("json", "{\"a\": 1,}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 1 \"b\": 2}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{a: 1}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 'x'}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 1").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": \"unterminated}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 01}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 1.} ").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": 1} extra").isEmpty());
        assertFalse(BodyValidator.validate("json", "[1, 2,]").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": \"\\q\"}").isEmpty());
        assertFalse(BodyValidator.validate("json", "{\"a\": tru}").isEmpty());
    }

    @Test
    void reportsValidBoundsForJsonErrors() {
        String bad = "{\"a\": 1,}";
        List<BodyValidator.Issue> issues = BodyValidator.validate("json", bad);
        assertEquals(1, issues.size());
        BodyValidator.Issue issue = issues.get(0);
        assertTrue(issue.start() >= 0 && issue.start() < bad.length());
        assertTrue(issue.end() > issue.start() && issue.end() <= bad.length());
        assertTrue(issue.message().toLowerCase().contains("trailing comma"));
    }

    @Test
    void validatesXmlAndIgnoresVariables() {
        assertTrue(BodyValidator.validate("xml", "<root><user id=\"${id}\">${name}</user></root>").isEmpty());
        assertFalse(BodyValidator.validate("xml", "<root><user></root>").isEmpty());
        assertTrue(BodyValidator.validate("plaintext", "not {json} or <xml").isEmpty());
        assertTrue(BodyValidator.validate("html", "<br><img src=\"x\">").isEmpty());
    }

    @Test
    void computesLineAndColumnAndFormatsIssues() {
        String json = "{\n  \"a\": 1,\n}";
        List<BodyValidator.Issue> issues = BodyValidator.validate("json", json);
        assertEquals(1, issues.size());
        BodyValidator.LineColumn pos = BodyValidator.offsetToLineColumn(json, issues.get(0).start());
        assertEquals(3, pos.line());
        assertEquals(1, pos.column());
        assertEquals("Invalid JSON body at line 3, column 1: Trailing comma in object",
                BodyValidator.formatIssue("json", json, issues.get(0)));

        String crlf = "a\r\nb\r\nc";
        assertEquals(new BodyValidator.LineColumn(1, 1), BodyValidator.offsetToLineColumn(crlf, 0));
        assertEquals(new BodyValidator.LineColumn(2, 1), BodyValidator.offsetToLineColumn(crlf, 3));
        assertEquals(new BodyValidator.LineColumn(3, 1), BodyValidator.offsetToLineColumn(crlf, 6));
        assertEquals(new BodyValidator.LineColumn(3, 2), BodyValidator.offsetToLineColumn(crlf, 99));

        String xml = "<root>\n  <user></root>";
        List<BodyValidator.Issue> xmlIssues = BodyValidator.validate("xml", xml);
        assertFalse(xmlIssues.isEmpty());
        String formatted = BodyValidator.formatIssue("xml", xml, xmlIssues.get(0));
        assertTrue(formatted.startsWith("Invalid XML body at line 2, column "));
    }

    @Test
    void reportsMalformedVariableReferencesInXml() {
        assertTrue(BodyValidator.validate("xml", "<root><note>Cost is $5</note></root>").isEmpty());
        assertFalse(BodyValidator.validate("xml", "<root>${}</root>").isEmpty());
        assertFalse(BodyValidator.validate("xml", "<root>${unclosed</root>").isEmpty());
        assertFalse(BodyValidator.validate("xml", "<root>${bad name}</root>").isEmpty());
        assertFalse(BodyValidator.validate("xml", "<root>${a${b}}</root>").isEmpty());
    }
}
