package dev.jdktrustmanager.intellij;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Rewrites the text of an IntelliJ project's misc.xml, workspace.xml and gradle.xml. */
public final class ProjectFiles {

    private ProjectFiles() {
    }

    /** JDK_1_&lt;n&gt; up to 8, JDK_&lt;n&gt; above. */
    public static String languageLevel(int major) {
        return major <= 8 ? "JDK_1_" + major : "JDK_" + major;
    }

    public static String misc(String textOrNull, String sdkName, int major) throws IOException {
        Document doc = open(textOrNull, "misc.xml");
        Element project = doc.getDocumentElement();
        boolean fresh = !hasComponent(project, "ProjectRootManager");
        Element c = Xml.child(project, "component", "name", "ProjectRootManager");
        if (fresh) {
            c.setAttribute("version", "2");
        }
        c.setAttribute("languageLevel", languageLevel(major));
        c.setAttribute("project-jdk-name", sdkName);
        c.setAttribute("project-jdk-type", "JavaSDK");
        return Xml.write(doc);
    }

    public static String workspace(String textOrNull, Path mavenHome, String sdkName) throws IOException {
        Document doc = open(textOrNull, "workspace.xml");
        String home = slashes(mavenHome);
        Element prefs = Xml.child(doc.getDocumentElement(), "component", "name", "MavenImportPreferences");
        Element general = Xml.child(Xml.option(prefs, "generalSettings"), "MavenGeneralSettings", null, null);
        set(general, "mavenHomeTypeForPersistence", "CUSTOM");
        set(general, "customMavenHome", home);
        set(general, "mavenHome", home);
        Element importing = Xml.child(Xml.option(prefs, "importingSettings"), "MavenImportingSettings", null, null);
        set(importing, "jdkForImporter", sdkName);
        return Xml.write(doc);
    }

    /** Empty when the file is missing or links no Gradle project. */
    public static Optional<String> gradle(String textOrNull, Path gradleHome, String sdkName) throws IOException {
        if (textOrNull == null || textOrNull.isBlank()) {
            return Optional.empty();
        }
        Document doc = open(textOrNull, "gradle.xml");
        List<Element> linked = linkedGradleProjects(doc);
        if (linked.isEmpty()) {
            return Optional.empty();
        }
        String home = slashes(gradleHome);
        for (Element p : linked) {
            set(p, "distributionType", "LOCAL");
            set(p, "gradleHome", home);
            set(p, "gradleJvm", sdkName);
        }
        return Optional.of(Xml.write(doc));
    }

    /** True when a linked Gradle project runs through its wrapper, which is also IntelliJ's default. */
    static boolean usesGradleWrapper(String text) throws IOException {
        for (Element project : linkedGradleProjects(open(text, "gradle.xml"))) {
            String type = "DEFAULT_WRAPPED";
            for (Element o : children(project, "option")) {
                if ("distributionType".equals(o.getAttribute("name"))) {
                    type = o.getAttribute("value");
                    break;
                }
            }
            if (type.equals("DEFAULT_WRAPPED") || type.equals("WRAPPED")) {
                return true;
            }
        }
        return false;
    }

    private static List<Element> linkedGradleProjects(Document doc) {
        List<Element> linked = new ArrayList<>();
        for (Element c : children(doc.getDocumentElement(), "component")) {
            if (!"GradleSettings".equals(c.getAttribute("name"))) {
                continue;
            }
            for (Element o : children(c, "option")) {
                if ("linkedExternalProjectsSettings".equals(o.getAttribute("name"))) {
                    linked.addAll(children(o, "GradleProjectSettings"));
                }
            }
        }
        return linked;
    }

    private static Document open(String textOrNull, String fileName) throws IOException {
        Document doc = Xml.parse(textOrNull == null || textOrNull.isBlank() ? "<project version=\"4\"/>" : textOrNull);
        if (!"project".equals(doc.getDocumentElement().getTagName())) {
            throw new IOException(fileName + " has no project element.");
        }
        return doc;
    }

    private static boolean hasComponent(Element project, String name) {
        NodeList l = project.getChildNodes();
        for (int i = 0; i < l.getLength(); i++) {
            if (l.item(i) instanceof Element e && e.getTagName().equals("component")
                    && name.equals(e.getAttribute("name"))) {
                return true;
            }
        }
        return false;
    }

    /** Sets one option's value and removes any later option with the same name. */
    private static void set(Element parent, String name, String value) {
        Element first = Xml.option(parent, name);
        first.setAttribute("value", value);
        for (Element o : children(parent, "option")) {
            if (o != first && name.equals(o.getAttribute("name"))) {
                parent.removeChild(o);
            }
        }
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        for (org.w3c.dom.Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String slashes(Path p) {
        return p.toString().replace('\\', '/');
    }
}
