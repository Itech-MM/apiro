package io.github.itech_mm.apiro.service.format;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class XmlPrettyTest {

    @Test
    void formatsCompactXmlWithoutAddingDeclaration() {
        Optional<String> formatted = XmlPretty.format("<root><user id=\"1\"><name>Alice</name></user></root>");
        assertTrue(formatted.isPresent());
        String xml = formatted.get();
        assertFalse(xml.startsWith("<?xml"));
        assertTrue(xml.contains("\n"));
        assertTrue(xml.contains("  <user id=\"1\">"));
        assertTrue(xml.contains("    <name>Alice</name>"));
    }

    @Test
    void preservesDeclarationAndTemplateVariables() {
        String input = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><req id=\"${reqId}\"><token>${apiToken}</token></req>";
        Optional<String> formatted = XmlPretty.format(input);
        assertTrue(formatted.isPresent());
        String xml = formatted.get();
        assertTrue(xml.startsWith("<?xml"));
        assertTrue(xml.contains("id=\"${reqId}\""));
        assertTrue(xml.contains("<token>${apiToken}</token>"));
    }

    @Test
    void returnsEmptyForBlankOrInvalidXml() {
        assertEquals(Optional.empty(), XmlPretty.format(null));
        assertEquals(Optional.empty(), XmlPretty.format("   "));
        assertEquals(Optional.empty(), XmlPretty.format("<root><user></root>"));
    }

    @Test
    void detectsXmlWithoutMatchingHtmlOrJson() {
        assertTrue(XmlPretty.looksLikeXml("  <root><a/></root>"));
        assertTrue(XmlPretty.looksLikeXml("<?xml version=\"1.0\"?><a/>"));
        assertFalse(XmlPretty.looksLikeXml("{\"a\": 1}"));
        assertFalse(XmlPretty.looksLikeXml("<!DOCTYPE html><html><body>hi</body></html>"));
        assertFalse(XmlPretty.looksLikeXml("<html><body>hi</body></html>"));
        assertFalse(XmlPretty.looksLikeXml("plain text"));
    }
}
