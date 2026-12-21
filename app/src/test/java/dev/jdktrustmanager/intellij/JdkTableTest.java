package dev.jdktrustmanager.intellij;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class JdkTableTest {

    private static final JdkRoots.JdkInfo JDK = new JdkRoots.JdkInfo("temurin-17", Path.of("C:\\Java\\temurin-17"), 17,
            "java version \"17.0.13\"", List.of("jrt://C:/Java/temurin-17!/java.base"),
            List.of("jar://C:/Java/temurin-17/lib/src.zip!/java.base"));

    private static final String OTHERS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <application>
              <component name="ProjectJdkTable">
                <jdk version="2">
                  <name value="corretto-11" />
                  <type value="JavaSDK" />
                  <homePath value="D:/jdk/11" />
                  <roots>
                    <classPath><root type="composite"><root url="jrt://D:/jdk/11!/java.base" type="simple" /></root></classPath>
                  </roots>
                  <additional foo="bar" />
                </jdk>
                <jdk version="2">
                  <name value="Python 3.12" />
                  <type value="Python SDK" />
                  <homePath value="C:/py/python.exe" />
                  <unknown a="b"><x/></unknown>
                </jdk>
              </component>
            </application>
            """;

    private static String withJdk(String name, String home, String extraClassRoot) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <application>
                  <component name="ProjectJdkTable">
                    <jdk version="2">
                      <name value="%s" />
                      <type value="JavaSDK" />
                      <homePath value="%s" />
                      <roots>
                        <classPath><root type="composite">%s</root></classPath>
                      </roots>
                    </jdk>
                  </component>
                </application>
                """.formatted(name, home, extraClassRoot);
    }

    private static List<Element> jdks(Document d) {
        NodeList l = d.getElementsByTagName("jdk");
        List<Element> out = new java.util.ArrayList<>();
        for (int i = 0; i < l.getLength(); i++) {
            out.add((Element) l.item(i));
        }
        return out;
    }

    private static Element named(Document d, String name) {
        for (Element j : jdks(d)) {
            if (name.equals(Xml.child(j, "name", null, null).getAttribute("value"))) {
                return j;
            }
        }
        return null;
    }

    private static String val(Element jdk, String tag) {
        return Xml.child(jdk, tag, null, null).getAttribute("value");
    }

    private static List<String> urls(Element jdk, String path) {
        Element composite = Xml.child(Xml.child(jdk, "roots", null, null), path, null, null);
        Element root = Xml.child(composite, "root", "type", "composite");
        List<String> out = new java.util.ArrayList<>();
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && "root".equals(e.getTagName())) {
                assertEquals("simple", e.getAttribute("type"));
                out.add(e.getAttribute("url"));
            }
        }
        return out;
    }

    @Test
    void createsTableWhenFileIsMissing() throws IOException {
        Document d = Xml.parse(JdkTable.update(null, JDK));
        Element app = d.getDocumentElement();
        assertEquals("application", app.getTagName());
        Element comp = Xml.child(app, "component", "name", "ProjectJdkTable");
        Element jdk = Xml.child(comp, "jdk", "version", "2");
        assertEquals(1, jdks(d).size());
        assertEquals("temurin-17", val(jdk, "name"));
        assertEquals("JavaSDK", val(jdk, "type"));
        assertEquals("java version \"17.0.13\"", val(jdk, "version"));
        assertEquals("C:/Java/temurin-17", val(jdk, "homePath"));
        assertEquals(List.of("jrt://C:/Java/temurin-17!/java.base"), urls(jdk, "classPath"));
        assertEquals(List.of("jar://C:/Java/temurin-17/lib/src.zip!/java.base"), urls(jdk, "sourcePath"));
        assertEquals(List.of(), urls(jdk, "annotationsPath"));
        assertEquals(List.of(), urls(jdk, "javadocPath"));
        assertNotNull(Xml.child(jdk, "additional", null, null));
        List<String> order = new java.util.ArrayList<>();
        for (Node n = jdk.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) {
                order.add(e.getTagName());
            }
        }
        assertEquals(List.of("name", "type", "version", "homePath", "roots", "additional"), order);
        order.clear();
        for (Node n = Xml.child(jdk, "roots", null, null).getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) {
                order.add(e.getTagName());
            }
        }
        assertEquals(List.of("annotationsPath", "classPath", "javadocPath", "sourcePath"), order);
    }

    @Test
    void keepsOtherEntries() throws IOException {
        Document before = Xml.parse(OTHERS);
        Document after = Xml.parse(JdkTable.update(OTHERS, JDK));
        assertEquals(3, jdks(after).size());
        for (String n : List.of("corretto-11", "Python 3.12")) {
            assertEquals(Xml.write(wrap(named(before, n))), Xml.write(wrap(named(after, n))));
        }
        assertNotNull(named(after, "temurin-17"));
    }

    private static Document wrap(Element e) throws IOException {
        Document d = Xml.parse("<r/>");
        d.getDocumentElement().appendChild(d.importNode(e, true));
        return d;
    }

    @Test
    void replacesSameNameSameHome() throws IOException {
        String in = withJdk("temurin-17", "c:\\java\\temurin-17\\",
                "<root url=\"jrt://C:/Java/temurin-17!/java.old\" type=\"simple\" />");
        Document d = Xml.parse(JdkTable.update(in, JDK));
        assertEquals(1, jdks(d).size());
        assertEquals(List.of("jrt://C:/Java/temurin-17!/java.base"), urls(named(d, "temurin-17"), "classPath"));
    }

    @Test
    void replacingIsIdempotent() throws IOException {
        String once = JdkTable.update(null, JDK);
        assertEquals(once, JdkTable.update(once, JDK));
        String withOthers = JdkTable.update(OTHERS, JDK);
        assertEquals(withOthers, JdkTable.update(withOthers, JDK));
    }

    @Test
    void sameNameOtherHomeIsRefused() {
        String in = withJdk("temurin-17", "D:/jdks/17", "");
        SdkNameTakenException ex = assertThrows(SdkNameTakenException.class, () -> JdkTable.update(in, JDK));
        assertEquals("IntelliJ already has a JDK called temurin-17 that points to D:\\jdks\\17. "
                + "Rename it in IntelliJ, then apply again.", ex.getMessage());
    }

    @Test
    void otherNameSameHomeIsKeptAndOursAdded() throws IOException {
        String in = withJdk("17", "C:/Java/temurin-17", "");
        Document d = Xml.parse(JdkTable.update(in, JDK));
        assertEquals(2, jdks(d).size());
        assertEquals(List.of(), urls(named(d, "17"), "classPath"));
        assertNotNull(named(d, "temurin-17"));
    }

    @Test
    void parsesBomAndCrlf() throws IOException {
        String in = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n<application>\r\n"
                + "  <component name=\"ProjectJdkTable\">\r\n  </component>\r\n</application>\r\n";
        Document d = Xml.parse(JdkTable.update(in, JDK));
        assertEquals(1, jdks(d).size());
    }

    @Test
    void refusesDoctype() {
        String text = "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///c:/x\">]><application/>";
        assertThrows(IOException.class, () -> JdkTable.update(text, JDK));
    }

    @Test
    void userHomeMacroMatchesExpandedPath() throws IOException {
        JdkRoots.JdkInfo underHome = new JdkRoots.JdkInfo("temurin-17",
                Path.of(System.getProperty("user.home"), "jdks", "temurin-17"), 17, "java version \"17.0.13\"",
                List.of("jrt://x!/java.base"), List.of());
        String in = withJdk("temurin-17", "$USER_HOME$/jdks/temurin-17", "");
        Document d = Xml.parse(JdkTable.update(in, underHome));
        assertEquals(1, jdks(d).size());
        assertEquals(List.of("jrt://x!/java.base"), urls(named(d, "temurin-17"), "classPath"));
    }

    @Test
    void sameHomeKeyIgnoresCaseSlashesAndTrailingSlash() {
        assertEquals(JdkTable.sameHomeKey("C:\\Java\\temurin-17\\"), JdkTable.sameHomeKey("c:/java/temurin-17"));
    }


    private static String twoEntries(String firstHome, String secondHome) {
        String one = "<jdk version=\"2\"><name value=\"temurin-17\"/><type value=\"JavaSDK\"/><homePath value=\"%s\"/></jdk>";
        return "<application><component name=\"ProjectJdkTable\">" + one.formatted(firstHome)
                + one.formatted(secondHome) + "</component></application>";
    }

    @Test
    void laterSameNameEntryElsewhereIsAClash() {
        assertThrows(SdkNameTakenException.class,
                () -> JdkTable.update(twoEntries("C:/Java/temurin-17", "D:/other/17"), JDK));
    }

    @Test
    void duplicateSameHomeEntriesCollapseToOne() throws IOException {
        Document d = Xml.parse(JdkTable.update(twoEntries("C:/Java/temurin-17", "C:/Java/temurin-17/"), JDK));
        assertEquals(1, jdks(d).size());
    }

    @Test
    void clashWithoutHomePathSaysSo() {
        String text = "<application><component name=\"ProjectJdkTable\"><jdk version=\"2\">"
                + "<name value=\"temurin-17\"/></jdk></component></application>";
        SdkNameTakenException e = assertThrows(SdkNameTakenException.class, () -> JdkTable.update(text, JDK));
        assertEquals("IntelliJ already has a JDK called temurin-17 with no folder set."
                + " Rename it in IntelliJ, then apply again.", e.getMessage());
        assertEquals("IntelliJ already has a JDK called temurin-17 with no folder set in IdeaIC2025.2."
                + " Rename it in IntelliJ, then apply again.", e.in("IdeaIC2025.2").getMessage());
    }

    @Test
    void userHomeWithTrailingSlashStillMatches() throws IOException {
        String old = System.getProperty("user.home");
        System.setProperty("user.home", "C:\\Users\\dev\\");
        try {
            JdkRoots.JdkInfo jdk = new JdkRoots.JdkInfo("temurin-17", Path.of("C:\\Users\\dev\\jdks\\temurin-17"), 17,
                    "java version \"17\"", List.of(), List.of());
            assertNotNull(JdkTable.update(withJdk("temurin-17", "$USER_HOME$/jdks/temurin-17", ""), jdk));
        } finally {
            System.setProperty("user.home", old);
        }
    }
}
