package dev.jdktrustmanager.intellij;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/** Safe XML parsing and deterministic writing for IntelliJ settings files. */
final class Xml {

    private Xml() {
    }

    static Document parse(String text) throws IOException {
        String s = text.startsWith("\uFEFF") ? text.substring(1) : text;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {
                @Override
                public void fatalError(org.xml.sax.SAXParseException e) throws SAXException {
                    throw e;
                }
            });
            return b.parse(new InputSource(new StringReader(s)));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Not valid XML: " + e.getMessage(), e);
        }
    }

    static String write(Document doc) {
        stripBlankText(doc.getDocumentElement());
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            t.setOutputProperty(OutputKeys.INDENT, "yes");
            t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(doc.getDocumentElement()), new StreamResult(w));
            String body = w.toString().replace("\r\n", "\n").stripTrailing();
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + body + "\n";
        } catch (TransformerException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Removes indentation: blank text next to child elements or comments. Text in a leaf element is kept. */
    private static void stripBlankText(Node n) {
        boolean indented = false;
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            indented |= c.getNodeType() == Node.ELEMENT_NODE || c.getNodeType() == Node.COMMENT_NODE;
        }
        Node c = n.getFirstChild();
        while (c != null) {
            Node next = c.getNextSibling();
            if (indented && c.getNodeType() == Node.TEXT_NODE && c.getNodeValue().isBlank()) {
                n.removeChild(c);
            } else {
                stripBlankText(c);
            }
            c = next;
        }
    }

    /** First child element with this tag (and attribute value, if attr is given); created if missing. */
    static Element child(Element parent, String tag, String attr, String value) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)
                    && (attr == null || value.equals(e.getAttribute(attr)))) {
                return e;
            }
        }
        Element e = parent.getOwnerDocument().createElement(tag);
        if (attr != null) {
            e.setAttribute(attr, value);
        }
        parent.appendChild(e);
        return e;
    }

    static Element option(Element parent, String name) {
        return child(parent, "option", "name", name);
    }
}
