package io.github.itech_mm.apiro.service.format;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

public final class XmlPretty {

    private static final String TOKEN_PREFIX = "__APIRO_XML_VAR_";

    private XmlPretty() {
    }

    public static boolean looksLikeXml(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String trimmed = text.stripLeading();
        if (!trimmed.startsWith("<")) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return !lower.startsWith("<!doctype html") && !lower.startsWith("<html");
    }

    public static Optional<String> format(String text) {
        return format(text, 2, true);
    }

    public static Optional<String> format(String text, int tabSize, boolean insertSpaces) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        List<String[]> variables = new ArrayList<>();
        String masked = maskVariables(text, variables);
        boolean hasDeclaration = text.stripLeading().startsWith("<?xml");
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            Document document = builder.parse(new InputSource(new StringReader(masked)));
            stripWhitespaceTextNodes(document.getDocumentElement());

            TransformerFactory transformerFactory = TransformerFactory.newInstance();
            transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            try {
                transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            } catch (IllegalArgumentException ignored) {
            }
            Transformer transformer = transformerFactory.newTransformer();
            transformer.setOutputProperty(OutputKeys.METHOD, "xml");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, hasDeclaration ? "no" : "yes");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            try {
                int indent = Math.max(1, Math.min(16, insertSpaces ? tabSize : 2));
                transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", Integer.toString(indent));
            } catch (IllegalArgumentException ignored) {
            }

            StringWriter writer = new StringWriter(text.length() + text.length() / 4);
            transformer.transform(new DOMSource(document), new StreamResult(writer));
            String result = restoreVariables(writer.toString(), variables)
                    .replace("\r\n", "\n")
                    .replace('\r', '\n');
            if (result.endsWith("\n")) {
                result = result.substring(0, result.length() - 1);
            }
            if (!insertSpaces) {
                result = convertLeadingSpacesToTabs(result, 2);
            }
            return result.isBlank() ? Optional.empty() : Optional.of(result);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private static String convertLeadingSpacesToTabs(String text, int spacesPerTab) {
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            int spaces = 0;
            while (spaces < line.length() && line.charAt(spaces) == ' ') {
                spaces++;
            }
            int tabs = spaces / spacesPerTab;
            int rem = spaces % spacesPerTab;
            for (int t = 0; t < tabs; t++) {
                out.append('\t');
            }
            for (int r = 0; r < rem; r++) {
                out.append(' ');
            }
            out.append(line, spaces, line.length());
        }
        return out.toString();
    }

    private static void stripWhitespaceTextNodes(Node node) {
        if (node == null) {
            return;
        }
        NodeList children = node.getChildNodes();
        boolean hasElementChild = false;
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i).getNodeType() == Node.ELEMENT_NODE) {
                hasElementChild = true;
                break;
            }
        }
        if (hasElementChild) {
            for (int i = children.getLength() - 1; i >= 0; i--) {
                Node child = children.item(i);
                if (child.getNodeType() == Node.TEXT_NODE && child.getNodeValue().isBlank()) {
                    node.removeChild(child);
                } else {
                    stripWhitespaceTextNodes(child);
                }
            }
        }
    }

    private static String maskVariables(String text, List<String[]> variables) {
        if (text.indexOf("${") < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int len = text.length();
        while (i < len) {
            if (text.charAt(i) == '$' && i + 1 < len && text.charAt(i + 1) == '{') {
                int close = text.indexOf('}', i + 2);
                if (close > i + 2) {
                    String token = nextToken(text, variables.size());
                    variables.add(new String[] { token, text.substring(i, close + 1) });
                    out.append(token);
                    i = close + 1;
                    continue;
                }
            }
            out.append(text.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static String nextToken(String source, int index) {
        String candidate = TOKEN_PREFIX + index + "__";
        while (source.contains(candidate)) {
            candidate = candidate + "X";
        }
        return candidate;
    }

    private static String restoreVariables(String text, List<String[]> variables) {
        String result = text;
        for (int i = variables.size() - 1; i >= 0; i--) {
            String[] pair = variables.get(i);
            result = result.replace(pair[0], pair[1]);
        }
        return result;
    }
}
