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
}
