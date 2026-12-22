package io.github.itech_mm.apiro.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.itech_framework.code_editor.language.LanguageRegistry;
import org.junit.jupiter.api.Test;

class MarkupLanguagesTest {

    @Test
    void registersXmlAndHtmlTemplates() {
        XmlLanguage.ensureRegistered();
        HtmlLanguage.ensureRegistered();

        LanguageRegistry registry = LanguageRegistry.getDefault();
        assertTrue(registry.find(XmlLanguage.ID).isPresent());
        assertTrue(registry.find(HtmlLanguage.ID).isPresent());
        assertEquals("xml", registry.find(XmlLanguage.ID).orElseThrow().getId());
        assertEquals("html", registry.find(HtmlLanguage.ID).orElseThrow().getId());
    }
}
