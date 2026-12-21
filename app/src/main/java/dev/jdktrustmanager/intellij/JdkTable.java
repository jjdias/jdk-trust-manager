package dev.jdktrustmanager.intellij;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Adds or refreshes a JDK entry in IntelliJ's global jdk.table.xml text. */
public final class JdkTable {

    private JdkTable() {
    }

    public static String update(String textOrNull, JdkRoots.JdkInfo jdk) throws IOException {
        Document doc;
        if (textOrNull == null || textOrNull.isBlank()) {
            doc = Xml.parse("<application/>");
        } else {
            doc = Xml.parse(textOrNull);
        }
        Element app = doc.getDocumentElement();
        if (!"application".equals(app.getTagName())) {
            throw new IOException("jdk.table.xml has no application element.");
        }
        Element comp = Xml.child(app, "component", "name", "ProjectJdkTable");
        String homeValue = jdk.home().toString().replace('\\', '/');
        Element entry = build(doc, jdk, homeValue);

        List<Element> sameName = new ArrayList<>();
        for (Node n = comp.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals("jdk")
                    && jdk.name().equals(valueOf(e, "name"))) {
                sameName.add(e);
            }
        }
        for (Element e : sameName) {
            String otherHome = expandUserHome(valueOf(e, "homePath"));
            if (otherHome == null || otherHome.isBlank()) {
                throw new SdkNameTakenException(jdk.name(), null, null);
            }
            if (!sameHomeKey(otherHome).equals(sameHomeKey(homeValue))) {
                throw new SdkNameTakenException(jdk.name(), otherHome.replace('/', '\\'), null);
            }
        }
        if (sameName.isEmpty()) {
            comp.appendChild(entry);
        } else {
            comp.replaceChild(entry, sameName.get(0));
            for (Element duplicate : sameName.subList(1, sameName.size())) {
                comp.removeChild(duplicate);
            }
        }
        return Xml.write(doc);
    }

    /** The "same home" key: slashes forward, one trailing slash removed, lower case. */
    public static String sameHomeKey(String path) {
        String p = expandUserHome(path).replace('\\', '/');
        if (p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p.toLowerCase(java.util.Locale.ROOT);
    }

    /** IntelliJ saves paths under the user profile as $USER_HOME$/...; expand that macro. */
    private static String expandUserHome(String path) {
        if (path != null && path.startsWith("$USER_HOME$")) {
            String home = System.getProperty("user.home").replaceAll("[\\\\/]+$", "");
            return home + path.substring("$USER_HOME$".length());
        }
        return path;
    }

    /** The value attribute of the first child with this tag, or null. */
    private static String valueOf(Element jdk, String tag) {
        for (Node n = jdk.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                return e.getAttribute("value");
            }
        }
        return null;
    }

    private static Element build(Document doc, JdkRoots.JdkInfo jdk, String home) {
        Element e = doc.createElement("jdk");
        e.setAttribute("version", "2");
        e.appendChild(valued(doc, "name", jdk.name()));
        e.appendChild(valued(doc, "type", "JavaSDK"));
        e.appendChild(valued(doc, "version", jdk.version()));
        e.appendChild(valued(doc, "homePath", home));
        Element roots = doc.createElement("roots");
        roots.appendChild(composite(doc, "annotationsPath", List.of()));
        roots.appendChild(composite(doc, "classPath", jdk.classRoots()));
        roots.appendChild(composite(doc, "javadocPath", List.of()));
        roots.appendChild(composite(doc, "sourcePath", jdk.sourceRoots()));
        e.appendChild(roots);
        e.appendChild(doc.createElement("additional"));
        return e;
    }

    private static Element valued(Document doc, String tag, String value) {
        Element e = doc.createElement(tag);
        e.setAttribute("value", value);
        return e;
    }

    private static Element composite(Document doc, String tag, List<String> urls) {
        Element outer = doc.createElement(tag);
        Element comp = doc.createElement("root");
        comp.setAttribute("type", "composite");
        for (String url : urls) {
            Element r = doc.createElement("root");
            r.setAttribute("url", url);
            r.setAttribute("type", "simple");
            comp.appendChild(r);
        }
        outer.appendChild(comp);
        return outer;
    }
}
